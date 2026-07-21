package com.harrykeen.tide

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SimpleLightScreen
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface TideMode {
    data object Loading : TideMode
    data class Ready(
        val tides: StoredTides,
        val window: DayWindow,
        val nowEpoch: Long,
    ) : TideMode
    data class Error(val message: String) : TideMode
}

data class TideUiState(
    val mode: TideMode = TideMode.Loading,
    val unit: HeightUnit = HeightUnit.Meters,
)

private const val NETWORK_ERROR =
    "Couldn't load tides. Check your connection (data sim or wi-fi) and try again."

class TideViewModel(
    private val dataStore: DataStore<Preferences>,
) : LightViewModel<Unit>() {

    private val api = TideApi()
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(TideUiState())
    val state: StateFlow<TideUiState> = _state.asStateFlow()

    private val errorHandler = CoroutineExceptionHandler { _, _ ->
        _state.update { it.copy(mode = TideMode.Error(NETWORK_ERROR)) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            loadUnit()
            loadOrFetch()
        }
    }

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            loadOrFetch()
        }
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            _state.update { it.copy(mode = TideMode.Loading) }
            loadOrFetch(force = true)
        }
    }

    fun toggleUnit() {
        val next = _state.value.unit.toggle()
        _state.update { it.copy(unit = next) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                dataStore.edit { it[TidePreferences.HEIGHT_UNIT] = next.storageValue() }
            }
        }
    }

    private suspend fun loadUnit() {
        val prefs = dataStore.data.first()
        val unit = heightUnitFromStorage(prefs[TidePreferences.HEIGHT_UNIT])
        _state.update { it.copy(unit = unit) }
    }

    /**
     * Serve from cache when we already hold today's window (tide predictions
     * don't change intraday, so this keeps us to roughly one request per day).
     * Otherwise fetch, falling back to any cached data if the network fails.
     */
    private suspend fun loadOrFetch(force: Boolean = false) {
        val window = TideTime.todayWindow()
        val now = TideTime.nowEpoch()
        val cached = readCached()

        val cacheIsToday = cached != null &&
            !cached.isEmpty &&
            cached.windowStartEpoch == window.startEpoch
        if (cached != null && cacheIsToday && !force) {
            setReady(cached, window, now)
            return
        }

        if (_state.value.mode !is TideMode.Ready) {
            _state.update { it.copy(mode = TideMode.Loading) }
        }

        val result = api.fetchTides(
            stationName = TideStation.NAME,
            latitude = TideStation.LATITUDE,
            longitude = TideStation.LONGITUDE,
            windowStartEpoch = window.startEpoch,
            windowLengthSeconds = window.lengthSeconds,
        )
        result.fold(
            onSuccess = { tides ->
                writeCached(tides)
                setReady(tides, window, now)
            },
            onFailure = {
                if (cached != null && !cached.isEmpty) {
                    setReady(cached, window, now)
                } else {
                    _state.update { it.copy(mode = TideMode.Error(NETWORK_ERROR)) }
                }
            },
        )
    }

    private fun setReady(tides: StoredTides, window: DayWindow, now: Long) {
        _state.update { it.copy(mode = TideMode.Ready(tides, window, now)) }
    }

    private suspend fun readCached(): StoredTides? {
        val jsonStr = dataStore.data.first()[TidePreferences.TIDES_JSON] ?: return null
        return runCatching { json.decodeFromString<StoredTides>(jsonStr) }.getOrNull()
    }

    private suspend fun writeCached(tides: StoredTides) {
        runCatching {
            dataStore.edit { it[TidePreferences.TIDES_JSON] = json.encodeToString(tides) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        api.close()
    }
}
