package com.harrykeen.tide

/**
 * Builds a day's tide curve and high/low waters on the device from the
 * harmonic constants — no network, no API key, no credits to run out.
 * Produces the same [StoredTides] shape the UI has always drawn.
 */
internal object TidePredictor {

    /** Curve sample spacing; [StoredTides.heightAt] interpolates between samples. */
    private const val STEP_SECONDS = 600L

    /** Coarse scan spacing for turning points; tides turn at most every ~5 h. */
    private const val SCAN_SECONDS = 360L

    fun predict(
        windowStartEpoch: Long,
        windowEndEpoch: Long,
        gauge: TideGauge,
        height: (Long) -> Double = { TideHarmonics.heightAboveLat(it, gauge) },
    ): StoredTides {
        val points = (windowStartEpoch..windowEndEpoch step STEP_SECONDS)
            .map { TidePoint(it, height(it)) }
            .let { if (it.last().epochSeconds < windowEndEpoch) it + TidePoint(windowEndEpoch, height(windowEndEpoch)) else it }

        return StoredTides(
            stationName = gauge.name,
            latitude = gauge.latitude,
            longitude = gauge.longitude,
            fetchedAtEpoch = TideTime.nowEpoch(),
            windowStartEpoch = windowStartEpoch,
            windowEndEpoch = windowEndEpoch,
            extremes = extremes(windowStartEpoch, windowEndEpoch, height),
            points = points,
            chartMaxM = chartCeiling(gauge.hatAboveLatM),
        )
    }

    /**
     * The chart's fixed top: just above the gauge's highest astronomical tide,
     * so springs fill it and neaps visibly don't.
     */
    fun chartCeiling(hatM: Double): Double = (hatM * 1.05).coerceAtLeast(0.3)

    /**
     * High and low waters inside the window: find where the coarse series
     * turns, then refine each turn to the minute.
     */
    fun extremes(startEpoch: Long, endEpoch: Long, height: (Long) -> Double): List<TideExtreme> {
        // Scan one step beyond each edge so a turn right at the edge is caught.
        val times = (startEpoch - SCAN_SECONDS..endEpoch + SCAN_SECONDS step SCAN_SECONDS).toList()
        val heights = times.map(height)
        val out = mutableListOf<TideExtreme>()
        for (i in 1 until times.size - 1) {
            val isHigh = heights[i] >= heights[i - 1] && heights[i] > heights[i + 1]
            val isLow = heights[i] <= heights[i - 1] && heights[i] < heights[i + 1]
            if (!isHigh && !isLow) continue
            val best = (times[i - 1]..times[i + 1] step 60L)
                .let { minutes -> if (isHigh) minutes.maxBy(height) else minutes.minBy(height) }
            if (best in startEpoch..endEpoch) {
                out += TideExtreme(best, height(best), if (isHigh) TideType.High else TideType.Low)
            }
        }
        return out
    }
}
