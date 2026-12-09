package com.harrykeen.tide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.callRemoteServiceMethod
import com.thelightphone.sdk.checkPermission
import com.thelightphone.sdk.rememberPermissionRequestLauncher
import com.thelightphone.sdk.shared.LightServiceMethod
import com.thelightphone.sdk.shared.asKotlinResult
import com.thelightphone.sdk.shared.getOrNull
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

@InitialScreen
class TideHomeScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, TideViewModel>(sealedActivity) {

    override val viewModelClass: Class<TideViewModel>
        get() = TideViewModel::class.java

    override fun createViewModel(): TideViewModel = TideViewModel(
        dataStore = lightContext.dataStore,
        loadGauges = { TideStations.parse(lightContext.readAsset(TideStations.ASSET).decodeToString()) },
    )

    /** Bumped on every show, so the location is re-read on resume too. */
    private var showCount by mutableIntStateOf(0)

    override fun willShow() {
        showCount++
    }

    @Composable
    override fun Content() {
        val ui by viewModel.state.collectAsState()
        // Follow the system light/dark setting.
        val themeColors by LightThemeController.colors.collectAsState()
        val permissionLauncher = rememberPermissionRequestLauncher(LOCATION_PERMISSION)

        // Pick the gauge nearest the phone. Without permission or a fix it
        // keeps the last gauge (Cascais to start), so tides always show.
        LaunchedEffect(showCount) {
            val granted = checkPermission(LOCATION_PERMISSION).asKotlinResult
                .map { it.permissionResult == LightServiceMethod.GetPermission.Result.Granted }
                .getOrDefault(false)
            if (!granted) {
                if (showCount <= 1) permissionLauncher?.launch()
                return@LaunchedEffect
            }
            lightOsLocation()?.let { (lat, lon) -> viewModel.onLocation(lat, lon) }
        }

        LightTheme(colors = themeColors) {
            // One screen, no scrolling: the curve takes whatever height is left,
            // down to the foot of the LP3's short display, so its hour axis is always visible.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeDays(viewModel::showDay)
                    .padding(start = 1f.gridUnitsAsDp(), end = 1f.gridUnitsAsDp(), top = 0.5f.gridUnitsAsDp()),
            ) {
                Header(unit = ui.unit, place = ui.place)
                Spacer(Modifier.height(1f.gridUnitsAsDp()))

                when (val mode = ui.mode) {
                    is TideMode.Loading -> LightText(
                        text = "Loading tides…",
                        variant = LightTextVariant.Copy,
                        lighten = true,
                    )

                    is TideMode.Error -> Column {
                        LightText(mode.message, LightTextVariant.Copy)
                        Spacer(Modifier.height(12.dp))
                        LightText(
                            text = "Tap to retry",
                            variant = LightTextVariant.Detail,
                            underline = true,
                            modifier = Modifier.lightClickable { viewModel.refresh() },
                        )
                    }

                    is TideMode.Ready -> ReadyContent(mode, ui.unit)
                }
            }
        }
    }

    @Composable
    private fun Header(unit: HeightUnit, place: TidePlace?) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                LightText("Tide", LightTextVariant.Subheading)
                place?.let {
                    Spacer(Modifier.height(LINE_GAP))
                    // Tap to choose another gauge (or go back to the nearest).
                    LightText(
                        placeLabel(it),
                        LightTextVariant.Detail,
                        lighten = true,
                        underline = true,
                        modifier = Modifier.lightClickable { openGaugePicker() },
                    )
                }
            }
            LightText(
                text = if (unit == HeightUnit.Meters) "m" else "ft",
                variant = LightTextVariant.Copy,
                modifier = Modifier.lightClickable { viewModel.toggleUnit() },
            )
        }
    }

    private fun openGaugePicker() {
        navigateTo(
            screenFactory = {
                GaugePickerScreen(
                    it, viewModel.nearbyGauges(), viewModel.currentGaugeId, viewModel.isPinned,
                    openMap = { screen ->
                        val (lat, lon) = viewModel.mapStart
                        MapScreen(screen, viewModel.mapPoints(), lat, lon, viewModel.currentGaugeId)
                    },
                )
            },
            resultCallback = { choice -> choice?.let(viewModel::choose) },
        )
    }

    @Composable
    private fun ColumnScope.ReadyContent(mode: TideMode.Ready, unit: HeightUnit) {
        val tides = mode.tides
        val now = mode.nowEpoch
        val today = mode.dayOffset == 0
        // Another day: describe its middle, not this moment.
        val moment = if (today) now else (mode.window.startEpoch + mode.window.endEpoch) / 2

        // Swipe left for the next day; tap to come back to today.
        LightText(
            text = TideTime.dayLabel(mode.dayOffset) + if (today) "" else "  ·  back to today",
            variant = LightTextVariant.Detail,
            lighten = !today,
            underline = !today,
            maxLines = 1,
            modifier = if (today) Modifier else Modifier.lightClickable { viewModel.showToday() },
        )
        Spacer(Modifier.height(LINE_GAP))

        val current = if (today) tides.heightAt(now) else null
        val summary = if (!today) "" else buildString {
            append(risingLabel(tides.isRising(now)))
            if (current != null) {
                if (isNotEmpty()) append(" · ")
                append(formatHeight(current, unit))
                append(" now")
            }
        }
        // Every day keeps the same lines, one each, so the curve below is the
        // same height whichever day is shown (the summary is blank off today).
        LightText(summary.ifBlank { " " }, LightTextVariant.Copy, maxLines = 1)
        Spacer(Modifier.height(LINE_GAP))
        val rangeM = tides.heightRange()?.let { it.endInclusive - it.start }
        LightText(
            text = MoonPhase.springNeapLabel(moment) +
                (rangeM?.let { " · ${MoonPhase.rangeWord(moment)} range (${formatHeight(it, unit)})" } ?: ""),
            variant = LightTextVariant.Detail,
            lighten = true,
            maxLines = 1,
        )

        Spacer(Modifier.height(0.5f.gridUnitsAsDp()))
        // The curve labels each high and low with its time and height, so no list below it.
        TideCurve(
            tides = tides,
            window = mode.window,
            nowEpoch = if (today) now else null,
            unit = unit,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }
}

private const val LOCATION_PERMISSION = Manifest.permission.ACCESS_COARSE_LOCATION

/** Breathing room between the lines of text above the curve. */
private val LINE_GAP = 6.dp

/** A horizontal swipe of at least this many px changes the day. */
private const val SWIPE_PX = 80f

/** Swipe left for the next day, right for the day before (as pages move under a finger). */
private fun Modifier.swipeDays(onDays: (Int) -> Unit): Modifier = pointerInput(Unit) {
    var dx = 0f
    detectHorizontalDragGestures(
        onDragStart = { dx = 0f },
        onDragEnd = { if (dx <= -SWIPE_PX) onDays(1) else if (dx >= SWIPE_PX) onDays(-1) },
        onHorizontalDrag = { change, amount ->
            dx += amount
            change.consume()
        },
    )
}

/** "Cascais · 3.2 km away", plus "pinned" when chosen by hand; just the gauge before a location is known. */
internal fun placeLabel(place: TidePlace): String {
    val parts = mutableListOf(place.gaugeName)
    place.distanceKm?.let { parts += "${formatKm(it)} away" }
    if (place.pinned) parts += "pinned"
    return parts.joinToString(" · ")
}

/** "3.2 km" under 10 km, whole kilometres beyond. */
internal fun formatKm(km: Double): String = if (km < 10) "%.1f km".format(km) else "${km.roundToInt()} km"

/**
 * The phone's position from LightOS: a current fix if one arrives within a few
 * seconds, else the default location set on the Light dashboard. Holds a
 * location-updates lease only while waiting, and always gives it back.
 */
private suspend fun lightOsLocation(): Pair<Double, Double>? {
    try {
        callRemoteServiceMethod(LightServiceMethod.RequestLocationUpdates, Unit)
        repeat(LOCATION_WAIT_SECONDS) {
            val fix = callRemoteServiceMethod(LightServiceMethod.GetCurrentLocation, Unit).getOrNull()
            val lat = fix?.latitude
            val lon = fix?.longitude
            if (lat != null && lon != null) return lat to lon
            delay(1.seconds)
        }
    } finally {
        withContext(NonCancellable) {
            callRemoteServiceMethod(LightServiceMethod.ReleaseLocationUpdates, Unit)
        }
    }
    val home = callRemoteServiceMethod(LightServiceMethod.GetDefaultLocation, Unit).getOrNull()
    val lat = home?.latitude ?: return null
    val lon = home.longitude ?: return null
    return lat to lon
}

private const val LOCATION_WAIT_SECONDS = 10
