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

/** Which gauge the tides come from, and how far it is from where the phone is. */
data class TidePlace(
    val gaugeName: String,
    /** Null until the phone has reported a location. */
    val distanceKm: Double?,
)

data class TideUiState(
    val mode: TideMode = TideMode.Loading,
    val unit: HeightUnit = HeightUnit.Meters,
    val place: TidePlace? = null,
)

private const val PREDICTION_ERROR = "Couldn't work out today's tides. Tap to try again."

class TideViewModel internal constructor(
    private val dataStore: DataStore<Preferences>,
    /** Reads and parses the bundled gauge catalogue (see [TideStations]). */
    private val loadGauges: () -> List<TideGauge>,
) : LightViewModel<Unit>() {

    private var gauges: List<TideGauge> = emptyList()

    private val _state = MutableStateFlow(TideUiState())
    val state: StateFlow<TideUiState> = _state.asStateFlow()

    /** The gauge being shown; the last one chosen until a location arrives. */
    private var gauge: TideGauge? = null
    private var distanceKm: Double? = null

    private val errorHandler = CoroutineExceptionHandler { _, _ ->
        _state.update { it.copy(mode = TideMode.Error(PREDICTION_ERROR)) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            val prefs = dataStore.data.first()
            _state.update { it.copy(unit = heightUnitFromStorage(prefs[TidePreferences.HEIGHT_UNIT])) }
            gauges = loadGauges()
            gauge = prefs[TidePreferences.GAUGE_ID]?.let { TideStations.byId(gauges, it) } ?: TideStations.default(gauges)
            predictToday()
        }
    }

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        // Recompute on every show: it's cheap, and picks up a new day.
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            if (gauge != null) predictToday()
        }
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            _state.update { it.copy(mode = TideMode.Loading) }
            predictToday()
        }
    }

    /** The phone's position (current fix or dashboard default): switch to the nearest gauge. */
    fun onLocation(latitude: Double, longitude: Double) {
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            if (gauges.isEmpty()) return@launch
            val (nearest, km) = TideStations.nearest(gauges, latitude, longitude)
            val changed = nearest.id != gauge?.id
            gauge = nearest
            distanceKm = km
            if (changed) {
                dataStore.edit { it[TidePreferences.GAUGE_ID] = nearest.id }
                predictToday()
            } else {
                _state.update { it.copy(place = TidePlace(nearest.name, km)) }
            }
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

    /** Tides are computed on the device from the gauge's harmonic constants (see [TidePredictor]). */
    private fun predictToday() {
        val current = gauge ?: return
        val window = TideTime.todayWindow()
        val tides = TidePredictor.predict(window.startEpoch, window.endEpoch, current)
        _state.update {
            it.copy(
                mode = TideMode.Ready(tides, window, TideTime.nowEpoch()),
                place = TidePlace(current.name, distanceKm),
            )
        }
    }
}
