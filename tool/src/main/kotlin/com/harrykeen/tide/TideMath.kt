package com.harrykeen.tide

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path

/**
 * Pure geometry for the tide curve, kept out of the composable so it can be
 * reasoned about (and tested) on its own.
 */
object TideMath {

    /**
     * A smooth path through [pts] using a Catmull-Rom spline converted to
     * cubic Béziers (tension 1/6). This gives the rounded peaks of the
     * reference chart without needing a charting library.
     */
    fun smoothPath(pts: List<Offset>): Path {
        val path = Path()
        if (pts.isEmpty()) return path
        path.moveTo(pts[0].x, pts[0].y)
        if (pts.size == 1) return path

        for (i in 0 until pts.size - 1) {
            val p0 = pts[(i - 1).coerceAtLeast(0)]
            val p1 = pts[i]
            val p2 = pts[i + 1]
            val p3 = pts[(i + 2).coerceAtMost(pts.lastIndex)]

            val c1 = Offset(p1.x + (p2.x - p0.x) / 6f, p1.y + (p2.y - p0.y) / 6f)
            val c2 = Offset(p2.x - (p3.x - p1.x) / 6f, p2.y - (p3.y - p1.y) / 6f)
            path.cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
        }
        return path
    }

    /** Fraction 0f..1f of a value within [lo, hi], clamped. */
    fun normalize(value: Double, lo: Double, hi: Double): Float {
        if (hi <= lo) return 0.5f
        return ((value - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
    }
}
