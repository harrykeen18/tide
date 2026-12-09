package com.harrykeen.tide

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Choose a gauge anywhere in the world: pan and pinch a coastline map under a
 * fixed crosshair, and tap the strip below to take the point nearest it.
 * Hands back the chosen gauge's id, or null if the user backs out.
 */
internal class MapScreen(
    sealedActivity: SealedLightActivity,
    private val points: List<MapPoint>,
    private val startLatitude: Double,
    private val startLongitude: Double,
    private val currentId: String?,
) : SimpleLightScreen<String?>(sealedActivity) {

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val coast by produceState(loadedCoastline) {
            value = withContext(Dispatchers.Default) {
                loadedCoastline ?: Coastline.parse(lightContext.readAsset(Coastline.ASSET)).also { loadedCoastline = it }
            }
        }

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
                    center = LightTopBarCenter.Text("Map"),
                )
                val view = remember { MapView(startLatitude, startLongitude) }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    view.resize(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    MapCanvas(view, coast)
                    Column(
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 0.5f.gridUnitsAsDp()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ZoomButton("+") { view.zoomBy(2f) }
                        ZoomButton("−") { view.zoomBy(0.5f) }
                    }
                }
                NearestStrip(view)
            }
        }
    }

    @Composable
    private fun ZoomButton(label: String, onClick: () -> Unit) {
        LightText(
            text = label,
            variant = LightTextVariant.Subheading,
            modifier = Modifier
                .lightClickable(onClick = onClick)
                .padding(horizontal = 0.75f.gridUnitsAsDp(), vertical = 0.25f.gridUnitsAsDp()),
        )
    }

    @Composable
    private fun MapCanvas(view: MapView, coast: Coastline?) {
        val content = LightThemeTokens.colors.content
        val secondary = LightThemeTokens.colors.contentSecondary
        val linePaint = remember { Paint().apply { isAntiAlias = true; style = Paint.Style.STROKE } }
        val buffer = remember { SegmentBuffer() }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(view) {
                    detectTransformGestures { centroid, pan, zoom, _ -> view.transform(centroid, pan, zoom) }
                }
                .pointerInput(view) {
                    detectTapGestures(onDoubleTap = { view.zoomBy(2f, it) })
                },
        ) {
            // Reading the view's state here redraws on every pan and zoom.
            val span = view.spanDegrees
            coast?.let {
                linePaint.color = secondary.toArgb()
                linePaint.strokeWidth = 1.5.dp.toPx()
                drawCoast(it.levels[levelFor(span, it.levels.size)], view, buffer, linePaint)
            }
            if (span < SHOW_POINTS_SPAN_DEG) {
                drawPoints(view, content, nearestTo(view)?.first?.id)
            }
            drawCrosshair(content)
        }
    }

    private fun DrawScope.drawCoast(lines: List<CoastPath>, view: MapView, buffer: SegmentBuffer, paint: Paint) {
        buffer.size = 0
        for (k in -1..1) {
            for (line in lines) {
                if (!view.boxVisible(line.minX + k, line.minY, line.maxX + k, line.maxY)) continue
                val xy = line.xy
                var px = view.screenX(xy[0] + k)
                var py = view.screenY(xy[1])
                var i = 2
                while (i < xy.size) {
                    val x = view.screenX(xy[i] + k)
                    val y = view.screenY(xy[i + 1])
                    buffer.add(px, py, x, y)
                    px = x
                    py = y
                    i += 2
                }
            }
        }
        drawIntoCanvas { it.nativeCanvas.drawLines(buffer.data, 0, buffer.size, paint) }
    }

    private fun DrawScope.drawPoints(view: MapView, color: Color, nearestId: String?) {
        val r = 3.dp.toPx()
        val ring = Stroke(width = 1.5.dp.toPx())
        for (p in points) {
            for (k in -1..1) {
                val x = view.screenX(p.x + k)
                val y = view.screenY(p.y)
                if (x < -r || x > size.width + r || y < -r || y > size.height + r) continue
                val at = Offset(x, y)
                // Real gauges solid, model points hollow.
                if (p.model) drawCircle(color, r, at, style = ring) else drawCircle(color, r, at)
                if (p.id == nearestId) drawCircle(color, r * 3, at, style = ring)
                if (p.id == currentId) drawCircle(color, r * 2, at, style = ring)
            }
        }
    }

    private fun DrawScope.drawCrosshair(color: Color) {
        val c = center
        val gap = 5.dp.toPx()
        val arm = 14.dp.toPx()
        val w = 1.5.dp.toPx()
        drawLine(color, Offset(c.x - gap - arm, c.y), Offset(c.x - gap, c.y), w)
        drawLine(color, Offset(c.x + gap, c.y), Offset(c.x + gap + arm, c.y), w)
        drawLine(color, Offset(c.x, c.y - gap - arm), Offset(c.x, c.y - gap), w)
        drawLine(color, Offset(c.x, c.y + gap), Offset(c.x, c.y + gap + arm), w)
    }

    private fun nearestTo(view: MapView): Pair<MapPoint, Double>? =
        MapPoints.nearest(points, Mercator.lat(view.centerY.toDouble()), Mercator.lon(view.centerX.toDouble()))

    /** The point under the crosshair, which a tap takes; or a hint to zoom in. */
    @Composable
    private fun NearestStrip(view: MapView) {
        val nearest = if (view.spanDegrees < SHOW_POINTS_SPAN_DEG) nearestTo(view) else null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .let { m -> nearest?.let { (p, _) -> m.lightClickable { goBack(p.id) } } ?: m }
                .padding(horizontal = 1f.gridUnitsAsDp(), vertical = 0.5f.gridUnitsAsDp()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (nearest == null) {
                    LightText("Zoom in to a coast", LightTextVariant.Copy, maxLines = 1)
                    LightText("Then move the cross onto a point", LightTextVariant.Detail, lighten = true, maxLines = 1)
                } else {
                    val (p, km) = nearest
                    LightText(p.name, LightTextVariant.Copy, maxLines = 1)
                    LightText(
                        "${formatKm(km)} from the cross · ±${(p.checkRmsM * 100).roundToInt()} cm",
                        LightTextVariant.Detail,
                        lighten = true,
                        maxLines = 1,
                    )
                }
            }
            if (nearest != null) LightText("Choose", LightTextVariant.Copy, underline = true)
        }
    }

    private companion object {
        /** Parsed once per process, so reopening the map is instant. */
        var loadedCoastline: Coastline? = null
    }
}

/** Gauge dots are drawn (and chosen) only when the view spans less than this many degrees of longitude. */
private const val SHOW_POINTS_SPAN_DEG = 30f

/** The view starts this wide, around the current gauge. */
private const val START_SPAN_DEG = 6f

/** The closest zoom: about 55 km across. */
private const val MIN_SPAN_DEG = 0.5f

/** Coarsest coastline for a wide view, finest close in. */
private fun levelFor(spanDegrees: Float, levels: Int): Int = when {
    spanDegrees > 60f -> 0
    spanDegrees > 8f -> 1
    else -> 2
}.coerceAtMost(levels - 1)

/**
 * The map's viewport: the world point under the crosshair ([centerX], [centerY]
 * in world units) and [zoom] in px per world width. Compose state, so the map
 * and the strip below follow every gesture.
 */
private class MapView(startLat: Double, startLon: Double) {
    var width = 1f
        private set
    var height = 1f
        private set
    var centerX by mutableFloatStateOf(Mercator.x(startLon).toFloat())
        private set
    var centerY by mutableFloatStateOf(Mercator.y(startLat).toFloat())
        private set
    var zoom by mutableFloatStateOf(0f)
        private set

    val spanDegrees: Float get() = 360f * width / zoom

    fun resize(w: Float, h: Float) {
        if (w == width && h == height && zoom > 0f) return
        width = w
        height = h
        zoom = if (zoom > 0f) zoom.coerceIn(minZoom, maxZoom) else w * 360f / START_SPAN_DEG
        clampY()
    }

    private val minZoom get() = width
    private val maxZoom get() = width * 360f / MIN_SPAN_DEG

    fun screenX(x: Float): Float = (x - centerX) * zoom + width / 2
    fun screenY(y: Float): Float = (y - centerY) * zoom + height / 2

    fun boxVisible(minX: Float, minY: Float, maxX: Float, maxY: Float): Boolean =
        screenX(maxX) >= 0 && screenX(minX) <= width && screenY(maxY) >= 0 && screenY(minY) <= height

    /** A pinch or drag: the world point under the fingers stays under them. */
    fun transform(centroid: Offset, pan: Offset, factor: Float) {
        val z = (zoom * factor).coerceIn(minZoom, maxZoom)
        val dx = centroid.x - width / 2
        val dy = centroid.y - height / 2
        centerX = wrap(centerX + dx / zoom - (dx + pan.x) / z)
        centerY += dy / zoom - (dy + pan.y) / z
        zoom = z
        clampY()
    }

    /** Zoom about [focus] (the crosshair if null), as the buttons and a double tap do. */
    fun zoomBy(factor: Float, focus: Offset? = null) {
        transform(focus ?: Offset(width / 2, height / 2), Offset.Zero, factor)
    }

    private fun clampY() {
        val half = height / 2 / zoom
        centerY = if (half >= 0.5f) 0.5f else centerY.coerceIn(half, 1f - half)
    }

    private fun wrap(x: Float): Float = x - floor(x)
}

/** Reused line-segment coordinates for Canvas.drawLines, grown as needed. */
private class SegmentBuffer {
    var data = FloatArray(16_384)
    var size = 0

    fun add(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (size + 4 > data.size) data = data.copyOf(data.size * 2)
        data[size] = x0
        data[size + 1] = y0
        data[size + 2] = x1
        data[size + 3] = y1
        size += 4
    }
}
