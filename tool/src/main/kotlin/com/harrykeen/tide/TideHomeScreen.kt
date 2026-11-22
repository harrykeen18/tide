package com.harrykeen.tide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Header(unit = ui.unit, place = ui.place)
                Spacer(Modifier.height(16.dp))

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
                LightText("Tides", LightTextVariant.Subheading)
                place?.let {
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
                GaugePickerScreen(it, viewModel.nearbyGauges(), viewModel.currentGaugeId, viewModel.isPinned)
            },
            resultCallback = { choice -> choice?.let(viewModel::choose) },
        )
    }

    @Composable
    private fun ReadyContent(mode: TideMode.Ready, unit: HeightUnit) {
        val tides = mode.tides
        val now = mode.nowEpoch

        val current = tides.heightAt(now)
        val summary = buildString {
            append(risingLabel(tides.isRising(now)))
            if (current != null) {
                if (isNotEmpty()) append(" · ")
                append(formatHeight(current, unit))
                append(" now")
            }
        }
        if (summary.isNotBlank()) {
            LightText(summary, LightTextVariant.Copy)
        }
        val rangeM = tides.heightRange()?.let { it.endInclusive - it.start }
        LightText(
            text = MoonPhase.springNeapLabel(now) +
                (rangeM?.let { " · ${MoonPhase.rangeWord(now)} range (${formatHeight(it, unit)})" } ?: ""),
            variant = LightTextVariant.Detail,
            lighten = true,
        )

        Spacer(Modifier.height(16.dp))
        TideCurve(
            tides = tides,
            window = mode.window,
            nowEpoch = now,
            unit = unit,
            modifier = Modifier
                .fillMaxWidth()
                .height(330.dp),
        )
        Spacer(Modifier.height(20.dp))

        tides.extremes.forEach { e ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LightText(
                    text = "${e.type.label()}  ${formatClock(e.epochSeconds)}",
                    variant = LightTextVariant.Paragraph,
                    maxLines = 1,
                )
                LightText(
                    text = formatHeight(e.heightM, unit),
                    variant = LightTextVariant.Paragraph,
                    lighten = true,
                    maxLines = 1,
                )
            }
        }
    }
}

private const val LOCATION_PERMISSION = Manifest.permission.ACCESS_COARSE_LOCATION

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
