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
        /** 0 for today, 1 for tomorrow, ... */
        val dayOffset: Int = 0,
    ) : TideMode
    data class Error(val message: String) : TideMode
}

/** Which gauge the tides come from, and how far it is from where the phone is. */
data class TidePlace(
    val gaugeName: String,
    /** Null until the phone has reported a location. */
    val distanceKm: Double?,
    /** Chosen in the picker rather than the nearest to the phone. */
    val pinned: Boolean = false,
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

    /** Set when the user picked a gauge; location then no longer switches it. */
    private var pinned = false

    /** The phone's last reported position, kept so the picker can list what's near it. */
    private var lastLocation: Pair<Double, Double>? = null

    private val errorHandler = CoroutineExceptionHandler { _, _ ->
        _state.update { it.copy(mode = TideMode.Error(PREDICTION_ERROR)) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO + errorHandler) {
            val prefs = dataStore.data.first()
            _state.update { it.copy(unit = heightUnitFromStorage(prefs[TidePreferences.HEIGHT_UNIT])) }
            gauges = loadGauges()
            val pinnedGauge = prefs[TidePreferences.PINNED_GAUGE_ID]?.let { TideStations.byId(gauges, it) }
            pinned = pinnedGauge != null
            gauge = pinnedGauge
                ?: prefs[TidePreferences.GAUGE_ID]?.let { TideStations.byId(gauges, it) }
                ?: TideStations.default(gauges)
            val lat = prefs[TidePreferences.LAST_LATITUDE]
            val lon = prefs[TidePreferences.LAST_LONGITUDE]
            if (lat != null && lon != null) lastLocation = lat to lon
            predictDay()
        }
    }

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        // Recompute on every show: it's cheap, and picks up a new day.
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            if (gauge != null) predictDay()
        }
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            _state.update { it.copy(mode = TideMode.Loading) }
            predictDay()
        }
    }

    /**
     * The phone's position (current fix or dashboard default): switch to the
     * nearest gauge, unless one is pinned, in which case only its distance changes.
     */
    fun onLocation(latitude: Double, longitude: Double) {
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            if (gauges.isEmpty()) return@launch
            lastLocation = latitude to longitude
            dataStore.edit {
                it[TidePreferences.LAST_LATITUDE] = latitude
                it[TidePreferences.LAST_LONGITUDE] = longitude
            }
            val current = gauge
            if (pinned && current != null) {
                distanceKm = TideStations.distanceKm(latitude, longitude, current.latitude, current.longitude)
                _state.update { it.copy(place = TidePlace(current.name, distanceKm, pinned = true)) }
                return@launch
            }
            val (nearest, km) = TideStations.nearest(gauges, latitude, longitude)
            val changed = nearest.id != gauge?.id
            gauge = nearest
            distanceKm = km
            if (changed) {
                dataStore.edit { it[TidePreferences.GAUGE_ID] = nearest.id }
                predictDay()
            } else {
                _state.update { it.copy(place = TidePlace(nearest.name, km)) }
            }
        }
    }

    /**
     * Gauges for the picker, closest first: from the phone's last position, or
     * from the gauge on screen if the phone hasn't reported one yet.
     */
    fun nearbyGauges(limit: Int = NEARBY_LIMIT): List<NearbyGauge> {
        val (lat, lon) = lastLocation ?: gauge?.let { it.latitude to it.longitude } ?: return emptyList()
        return TideStations.nearby(gauges, lat, lon, limit)
    }

    /** Every gauge, for the map; made on first use and kept. */
    internal fun mapPoints(): List<MapPoint> = mapPoints ?: gauges.map(MapPoint::of).also { mapPoints = it }

    private var mapPoints: List<MapPoint>? = null

    /** Where the map opens: the gauge on screen, else Cascais's. */
    val mapStart: Pair<Double, Double>
        get() = (gauge ?: TideStations.default(gauges)).let { it.latitude to it.longitude }

    val currentGaugeId: String? get() = gauge?.id
    val isPinned: Boolean get() = pinned

    /** Apply the picker's choice: pin a gauge, or go back to following the phone. */
    fun choose(choice: GaugeChoice) {
        viewModelScope.launch(Dispatchers.Default + errorHandler) {
            when (choice) {
                is GaugeChoice.Pin -> {
                    val picked = TideStations.byId(gauges, choice.id) ?: return@launch
                    pinned = true
                    gauge = picked
                    distanceKm = lastLocation?.let { (lat, lon) ->
                        TideStations.distanceKm(lat, lon, picked.latitude, picked.longitude)
                    }
                    dataStore.edit { it[TidePreferences.PINNED_GAUGE_ID] = picked.id }
                }
                GaugeChoice.Nearest -> {
                    pinned = false
                    dataStore.edit { it.remove(TidePreferences.PINNED_GAUGE_ID) }
                    lastLocation?.let { (lat, lon) ->
                        val (nearest, km) = TideStations.nearest(gauges, lat, lon)
                        gauge = nearest
                        distanceKm = km
                        dataStore.edit { it[TidePreferences.GAUGE_ID] = nearest.id }
                    }
                }
            }
            predictDay()
        }
    }

    /** Days ahead of today being shown; swiped through, up to [MAX_DAYS_AHEAD]. */
    private var dayOffset = 0

    /** Move [days] days forward (or back towards today). */
    fun showDay(days: Int) {
        val next = (dayOffset + days).coerceIn(0, MAX_DAYS_AHEAD)
        if (next == dayOffset) return
        dayOffset = next
        viewModelScope.launch(Dispatchers.Default + errorHandler) { predictDay() }
    }

    fun showToday() = showDay(-dayOffset)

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
    private fun predictDay() {
        val current = gauge ?: return
        val offset = dayOffset
        val window = TideTime.dayWindow(offset)
        val tides = TidePredictor.predict(window.startEpoch, window.endEpoch, current)
        _state.update {
            it.copy(
                mode = TideMode.Ready(tides, window, TideTime.nowEpoch(), offset),
                place = TidePlace(current.name, distanceKm, pinned),
            )
        }
    }
}

private const val NEARBY_LIMIT = 25
private const val MAX_DAYS_AHEAD = 30
