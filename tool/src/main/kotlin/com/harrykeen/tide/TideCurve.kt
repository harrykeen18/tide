package com.harrykeen.tide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens

// Chart insets. Top/bottom leave room for peak labels and the hour axis; the
// axis labels sit just under the baseline, at the foot of the screen.
private val PAD_H = 6.dp
private val PAD_TOP = 52.dp
private val PAD_BOTTOM = 26.dp
private val AXIS_LABEL_GAP = 4.dp

/**
 * The tide curve: a smooth daytime line with labelled highs/lows, an hour axis
 * (with tick marks), and a "Now" marker. Pure Compose Canvas — no charting
 * library. Monochrome by design: uses only content / contentSecondary.
 */
@Composable
fun TideCurve(
    tides: StoredTides,
    window: DayWindow,
    /** Marks "now" on today's curve; null for another day, which has no "now". */
    nowEpoch: Long?,
    unit: HeightUnit,
    modifier: Modifier = Modifier,
) {
    if (tides.points.size < 2 && tides.extremes.isEmpty()) return
    val content = LightThemeTokens.colors.content
    val secondary = LightThemeTokens.colors.contentSecondary

    // Fixed vertical scale (datum -> high-water mark) rather than auto-fitting
    // each day, so the wave's amplitude reflects the spring/neap cycle: small at
    // neaps, large at springs, changing continuously day to day.
    val lo = 0.0 // LAT
    val hi = tides.chartMaxM

    fun xFrac(epoch: Long): Float = window.fractionOf(epoch)
    fun yFrac(height: Double): Float = TideMath.normalize(height, lo, hi)

    BoxWithConstraints(modifier) {
        val plotW: Dp = maxWidth - PAD_H * 2
        val plotH: Dp = maxHeight - PAD_TOP - PAD_BOTTOM
        fun xDp(epoch: Long): Dp = PAD_H + plotW * xFrac(epoch)
        fun yDp(height: Double): Dp = PAD_TOP + plotH * (1f - yFrac(height))

        Canvas(Modifier.fillMaxSize()) {
            val left = PAD_H.toPx()
            val top = PAD_TOP.toPx()
            val bottom = size.height - PAD_BOTTOM.toPx()
            val plotPxW = size.width - left * 2
            val plotPxH = bottom - top

            fun px(epoch: Long) = left + plotPxW * xFrac(epoch)
            fun py(height: Double) = bottom - plotPxH * yFrac(height)

            val offsets = tides.points.map { Offset(px(it.epochSeconds), py(it.heightM)) }

            if (offsets.size >= 2) {
                val fill = TideMath.smoothPath(offsets)
                fill.lineTo(offsets.last().x, bottom)
                fill.lineTo(offsets.first().x, bottom)
                fill.close()
                drawPath(fill, color = secondary.copy(alpha = 0.14f))

                drawPath(
                    TideMath.smoothPath(offsets),
                    color = content,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // Baseline.
            drawLine(
                secondary.copy(alpha = 0.4f),
                Offset(left, bottom),
                Offset(size.width - left, bottom),
                1.dp.toPx(),
            )

            // Hour tick marks rising from the baseline.
            window.hourTicks().forEach { (_, frac) ->
                val tx = left + plotPxW * frac
                drawLine(secondary, Offset(tx, bottom), Offset(tx, bottom - 8.dp.toPx()), 1.dp.toPx())
            }

            // Drop line at each extreme.
            tides.extremes.forEach { e ->
                val x = px(e.epochSeconds)
                drawLine(secondary, Offset(x, py(e.heightM)), Offset(x, bottom), 1.dp.toPx())
            }

            // "Now" marker (dashed vertical).
            if (nowEpoch != null && window.contains(nowEpoch)) {
                val x = px(nowEpoch)
                drawLine(
                    content,
                    Offset(x, top),
                    Offset(x, bottom),
                    1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                )
            }
        }

        // ---- Text overlays (pixel-centered on their x via anchorTopCenter) ----

        // Extreme labels sit just above the wave at each peak/trough.
        tides.extremes.forEach { e ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.anchorTopCenter(xDp(e.epochSeconds), yDp(e.heightM) - 44.dp),
            ) {
                LightText(formatClock(e.epochSeconds), LightTextVariant.Superfine, align = TextAlign.Center)
                LightText(formatHeight(e.heightM, unit), LightTextVariant.Superfine, lighten = true, align = TextAlign.Center)
            }
        }

        // Hour axis labels below the baseline.
        window.hourTicks().forEach { (hour, frac) ->
            LightText(
                text = formatHourTick(hour),
                variant = LightTextVariant.Superfine,
                lighten = true,
                align = TextAlign.Center,
                modifier = Modifier.anchorTopCenter(PAD_H + plotW * frac, maxHeight - PAD_BOTTOM + AXIS_LABEL_GAP),
            )
        }

        // "Now" + current-height chip, stacked and centered on the dashed line.
        if (nowEpoch == null) {
            // Another day: nothing is "now".
        } else if (window.contains(nowEpoch)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.anchorTopCenter(xDp(nowEpoch), 0.dp),
            ) {
                LightText("Now", LightTextVariant.Superfine)
                Spacer(Modifier.height(4.dp))
                tides.heightAt(nowEpoch)?.let { current ->
                    HeightChip(current, unit, content)
                }
            }
        } else {
            tides.heightAt(nowEpoch)?.let { current ->
                Box(Modifier.padding(top = 2.dp)) { HeightChip(current, unit, content) }
            }
        }
    }
}

@Composable
private fun HeightChip(heightM: Double, unit: HeightUnit, borderColor: Color) {
    Box(
        modifier = Modifier
            .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        LightText(formatHeight(heightM, unit), LightTextVariant.Superfine)
    }
}

/**
 * Places the composable so its horizontal center sits at [centerX] and its top
 * at [top], clamped to stay on-screen. Gives pixel-accurate centering that a
 * fixed-width offset can't (labels/chips size to their text).
 */
private fun Modifier.anchorTopCenter(centerX: Dp, top: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    val centerXPx = centerX.roundToPx()
    val topPx = top.roundToPx()
    layout(constraints.maxWidth, constraints.maxHeight) {
        val x = (centerXPx - placeable.width / 2)
            .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
        placeable.place(x, topPx)
    }
}
