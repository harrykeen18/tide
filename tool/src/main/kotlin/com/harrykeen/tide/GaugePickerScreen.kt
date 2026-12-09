package com.harrykeen.tide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlin.math.roundToInt

private const val SOURCES =
    "Sources: tide gauges from UHSLC, NOAA and EMODnet Physics (CC-BY-SA 4.0); model points from " +
        "EOT20, DGFI-TUM (CC-BY 4.0); place names from GeoNames (CC-BY 4.0); coastlines from Natural Earth."

/** A gauge near the phone, as listed in the picker. */
data class NearbyGauge(
    val id: String,
    val name: String,
    /** From the phone's last known position, or from the current gauge before one is known. */
    val distanceKm: Double,
    val checkRmsM: Double,
)

/** What the picker hands back; null (back pressed) means "leave it as it was". */
sealed interface GaugeChoice {
    /** Follow the phone: always the closest gauge. */
    data object Nearest : GaugeChoice

    /** Stay on this gauge wherever the phone goes. */
    data class Pin(val id: String) : GaugeChoice
}

/**
 * Choose which gauge the tides come from: the nearest (automatic), or one of
 * the gauges close by, which is then pinned until "Use nearest" is chosen.
 */
class GaugePickerScreen(
    sealedActivity: SealedLightActivity,
    private val gauges: List<NearbyGauge>,
    private val currentId: String?,
    private val pinned: Boolean,
    /** Makes the map screen, which hands back a gauge id to pin. */
    private val openMap: (SealedLightActivity) -> SimpleLightScreen<String?>,
) : SimpleLightScreen<GaugeChoice?>(sealedActivity) {

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()

        LightTheme(colors = themeColors) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(
                        icon = LightIcons.BACK,
                        onClick = { goBack(null) },
                        contentDescription = "Back",
                    ),
                    center = LightTopBarCenter.Text("Tide gauge"),
                    modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                )
                LightScrollView(modifier = Modifier.weight(1f)) {
                    GaugeRow(
                        title = "Use nearest",
                        detail = "Follows your location",
                        selected = !pinned,
                        onClick = { goBack(GaugeChoice.Nearest) },
                    )
                    GaugeRow(
                        title = "Choose on map",
                        detail = "Any gauge in the world",
                        selected = false,
                        onClick = {
                            navigateTo(screenFactory = openMap) { id -> id?.let { goBack(GaugeChoice.Pin(it)) } }
                        },
                    )
                    for (gauge in gauges) {
                        GaugeRow(
                            title = gauge.name,
                            detail = "${formatKm(gauge.distanceKm)} · ±${(gauge.checkRmsM * 100).roundToInt()} cm",
                            selected = pinned && gauge.id == currentId,
                            onClick = { goBack(GaugeChoice.Pin(gauge.id)) },
                        )
                    }
                    // The data's licences ask for attribution where it's shown.
                    LightText(
                        text = SOURCES,
                        variant = LightTextVariant.Detail,
                        lighten = true,
                        modifier = Modifier.padding(horizontal = 1f.gridUnitsAsDp(), vertical = 1f.gridUnitsAsDp()),
                    )
                }
            }
        }
    }

    @Composable
    private fun GaugeRow(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .lightClickable(onClick = onClick)
                .padding(horizontal = 1f.gridUnitsAsDp(), vertical = 0.6f.gridUnitsAsDp()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                LightText(title, LightTextVariant.Copy, maxLines = 1)
                LightText(detail, LightTextVariant.Detail, lighten = true, maxLines = 1)
            }
            if (selected) LightText("✓", LightTextVariant.Copy)
        }
    }
}
