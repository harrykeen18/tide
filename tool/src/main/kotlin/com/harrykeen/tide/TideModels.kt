package com.harrykeen.tide

import kotlinx.serialization.Serializable

enum class TideType { High, Low }

/** A predicted high or low water, used for the labelled peaks on the curve. */
@Serializable
data class TideExtreme(
    val epochSeconds: Long,
    val heightM: Double,
    val type: TideType,
)

/** A single sampled point on the tide curve (dense series that draws the line). */
@Serializable
data class TidePoint(
    val epochSeconds: Long,
    val heightM: Double,
)

/**
 * Everything the UI needs for one midnight-to-midnight window, cached as JSON
 * in DataStore. [points] drives the curve; [extremes] drives the labels.
 */
@Serializable
data class StoredTides(
    val stationName: String,
    val latitude: Double,
    val longitude: Double,
    val fetchedAtEpoch: Long,
    val windowStartEpoch: Long,
    val windowEndEpoch: Long,
    val extremes: List<TideExtreme> = emptyList(),
    val points: List<TidePoint> = emptyList(),
    /** Top of the chart's fixed vertical scale, from the gauge's HAT. */
    val chartMaxM: Double = 3.8,
) {
    val isEmpty: Boolean get() = points.isEmpty() && extremes.isEmpty()

    /** True while [nowEpoch] falls inside the cached window. */
    fun covers(nowEpoch: Long): Boolean =
        nowEpoch in windowStartEpoch until windowEndEpoch

    /**
     * Linearly interpolate the water height at [nowEpoch] from the sampled
     * series. Returns null if there are no points. Clamps to the ends of the
     * series rather than extrapolating.
     */
    fun heightAt(nowEpoch: Long): Double? {
        if (points.isEmpty()) return null
        val sorted = points.sortedBy { it.epochSeconds }
        if (nowEpoch <= sorted.first().epochSeconds) return sorted.first().heightM
        if (nowEpoch >= sorted.last().epochSeconds) return sorted.last().heightM
        val next = sorted.indexOfFirst { it.epochSeconds >= nowEpoch }
        val a = sorted[next - 1]
        val b = sorted[next]
        val span = (b.epochSeconds - a.epochSeconds).toDouble()
        if (span <= 0.0) return a.heightM
        val t = (nowEpoch - a.epochSeconds) / span
        return a.heightM + t * (b.heightM - a.heightM)
    }

    /** The next predicted extreme after [nowEpoch], if any. */
    fun nextExtreme(nowEpoch: Long): TideExtreme? =
        extremes.filter { it.epochSeconds > nowEpoch }.minByOrNull { it.epochSeconds }

    /**
     * Whether the water is rising at [nowEpoch]. Derived from the next
     * extreme: rising if the next turning point is a High. Null if unknown.
     */
    fun isRising(nowEpoch: Long): Boolean? =
        nextExtreme(nowEpoch)?.let { it.type == TideType.High }

    /** Min/max heights across the window, for scaling the curve's y-axis. */
    fun heightRange(): ClosedFloatingPointRange<Double>? {
        val heights = points.map { it.heightM } + extremes.map { it.heightM }
        val min = heights.minOrNull() ?: return null
        val max = heights.maxOrNull() ?: return null
        return min..max
    }
}
