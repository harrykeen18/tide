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

private const val PREDICTION_ERROR = "Couldn't work out today's tides. Tap to try again."

class TideViewModel(
    private val dataStore: DataStore<Preferences>,
) : LightViewModel<Unit>() {

    private val _state = MutableStateFlow(TideUiState())
    val state: StateFlow<TideUiState> = _state.asStateFlow()

    private val errorHandler = CoroutineExceptionHandler { _, _ ->
        _state.update { it.copy(mode = TideMode.Error(PREDICTION_ERROR)) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            loadUnit()
            predictToday()
        }
    }

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        // Recompute on every show: it's cheap, and picks up a new day.
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            predictToday()
        }
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            _state.update { it.copy(mode = TideMode.Loading) }
            predictToday()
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

    /** Tides are computed on the device from harmonic constants (see [TidePredictor]). */
    private fun predictToday() {
        val window = TideTime.todayWindow()
        val tides = TidePredictor.predict(window.startEpoch, window.endEpoch)
        setReady(tides, window, TideTime.nowEpoch())
    }

    private fun setReady(tides: StoredTides, window: DayWindow, now: Long) {
        _state.update { it.copy(mode = TideMode.Ready(tides, window, now)) }
    }
}
