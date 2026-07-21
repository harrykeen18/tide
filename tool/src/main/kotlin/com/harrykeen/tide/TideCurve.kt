package com.harrykeen.tide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens

// Chart insets. Top/bottom leave room for peak labels and the hour axis.
private val PAD_H = 6.dp
private val PAD_TOP = 40.dp
private val PAD_BOTTOM = 34.dp

/**
 * The tide curve: a smooth midnight-to-midnight line with labelled highs/lows,
 * an hour axis, and a "Now" marker. Pure Compose Canvas — no charting library.
 * Monochrome by design: uses only the theme's content / contentSecondary.
 */
@Composable
fun TideCurve(
    tides: StoredTides,
    window: DayWindow,
    nowEpoch: Long,
    unit: HeightUnit,
    modifier: Modifier = Modifier,
) {
    val range = tides.heightRange() ?: return
    val content = LightThemeTokens.colors.content
    val secondary = LightThemeTokens.colors.contentSecondary

    // Pad the height range so peaks and labels aren't clipped.
    val span = (range.endInclusive - range.start).coerceAtLeast(0.5)
    val lo = range.start - span * 0.18
    val hi = range.endInclusive + span * 0.18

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
                // Soft fill under the curve.
                val fill = TideMath.smoothPath(offsets)
                fill.lineTo(offsets.last().x, bottom)
                fill.lineTo(offsets.first().x, bottom)
                fill.close()
                drawPath(fill, color = secondary.copy(alpha = 0.14f))

                // The curve itself.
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

            // Drop line at each extreme.
            tides.extremes.forEach { e ->
                val x = px(e.epochSeconds)
                drawLine(secondary, Offset(x, py(e.heightM)), Offset(x, bottom), 1.dp.toPx())
            }

            // "Now" marker (dashed vertical).
            if (window.contains(nowEpoch)) {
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

        // ---- Text overlays (LightText for consistent typography) ----

        // Extreme labels: highs above their peak, lows below their trough.
        tides.extremes.forEach { e ->
            val above = e.type == TideType.High
            val labelY = (yDp(e.heightM) + if (above) (-34).dp else 6.dp)
                .coerceIn(0.dp, maxHeight - 30.dp)
            val labelX = (xDp(e.epochSeconds) - 26.dp).coerceIn(0.dp, maxWidth - 52.dp)
            Column(modifier = Modifier.offset(x = labelX, y = labelY).width(52.dp)) {
                LightText(
                    formatClock(e.epochSeconds),
                    LightTextVariant.Micro,
                    align = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                LightText(
                    formatHeight(e.heightM, unit),
                    LightTextVariant.Micro,
                    align = TextAlign.Center,
                    lighten = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Hour axis labels along the bottom.
        listOf(3, 6, 9, 12, 15, 18, 21).forEach { hour ->
            val x = (PAD_H + plotW * (hour / 24f) - 16.dp).coerceIn(0.dp, maxWidth - 32.dp)
            LightText(
                text = formatHourTick(hour),
                variant = LightTextVariant.Micro,
                lighten = true,
                align = TextAlign.Center,
                modifier = Modifier
                    .offset(x = x, y = maxHeight - PAD_BOTTOM + 4.dp)
                    .width(32.dp),
            )
        }

        // "Now" label above its line.
        if (window.contains(nowEpoch)) {
            val x = (xDp(nowEpoch) - 16.dp).coerceIn(0.dp, maxWidth - 32.dp)
            LightText(
                text = "Now",
                variant = LightTextVariant.Micro,
                align = TextAlign.Center,
                modifier = Modifier.offset(x = x, y = 2.dp).width(32.dp),
            )
        }

        // Current-height pill, top-left.
        tides.heightAt(nowEpoch)?.let { current ->
            Column(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .border(BorderStroke(1.dp, content), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                LightText(formatHeight(current, unit), LightTextVariant.Superfine)
            }
        }
    }
}
