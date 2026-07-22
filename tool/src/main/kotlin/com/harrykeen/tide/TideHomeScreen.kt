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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.lightClickable

@InitialScreen
class TideHomeScreen(sealedActivity: SealedLightActivity) :
    LightScreen<Unit, TideViewModel>(sealedActivity) {

    override val viewModelClass: Class<TideViewModel>
        get() = TideViewModel::class.java

    override fun createViewModel(): TideViewModel = TideViewModel(lightContext.dataStore)

    @Composable
    override fun Content() {
        val ui by viewModel.state.collectAsState()
        val themeColors by LightThemeController.colors.collectAsState()

        LightTheme(colors = themeColors) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Header(unit = ui.unit)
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
    private fun Header(unit: HeightUnit) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                LightText("Tides", LightTextVariant.Subheading)
                LightText(TideStation.NAME, LightTextVariant.Detail, lighten = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LightText(
                    text = if (unit == HeightUnit.Meters) "m" else "ft",
                    variant = LightTextVariant.Copy,
                    modifier = Modifier
                        .padding(end = 16.dp)
                        .lightClickable { viewModel.toggleUnit() },
                )
                LightIcon(
                    icon = LightIcons.SETTINGS,
                    modifier = Modifier.lightClickable { LightThemeController.toggle() },
                )
            }
        }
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
        tides.nextExtreme(now)?.let { next ->
            LightText(
                text = "Next ${next.type.label().lowercase()}: " +
                    "${formatClock(next.epochSeconds)} (${formatHeight(next.heightM, unit)})" +
                    " · ${MoonPhase.springNeapLabel(now)}",
                variant = LightTextVariant.Detail,
                lighten = true,
            )
        }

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
