package com.harrykeen.tide

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Spring/neap position derived from the moon phase — the tide curve doesn't carry
 * it, but it's an astronomical function of the date, so we compute it offline.
 *
 * Spring tides (large range) occur near the new and full moon; neap tides
 * (small range) near the quarter moons. The spring→neap cycle is therefore
 * half a synodic month.
 */
object MoonPhase {
    private const val SYNODIC_MONTH = 29.530588853
    private const val SPRING_NEAP_CYCLE = SYNODIC_MONTH / 2      // ~14.765 days
    private const val NEAP_POINT = SPRING_NEAP_CYCLE / 2         // ~7.383 days

    // A known new moon: 2000-01-06 18:14 UTC.
    private const val KNOWN_NEW_MOON_EPOCH = 947_182_440L

    /** Days since the last new moon, 0..~29.53. */
    fun moonAgeDays(nowEpoch: Long): Double =
        ((nowEpoch - KNOWN_NEW_MOON_EPOCH) / 86_400.0).mod(SYNODIC_MONTH)

    /**
     * How today's tidal range compares for this location: "large" near springs,
     * "small" near neaps, "average" in between. (Range is largest at spring
     * tides and smallest at neaps, so this follows from the same cycle.)
     */
    fun rangeWord(nowEpoch: Long): String {
        val x = moonAgeDays(nowEpoch).mod(SPRING_NEAP_CYCLE)
        val distFromSpring = minOf(x, SPRING_NEAP_CYCLE - x)   // 0 at spring, NEAP_POINT at neap
        return when {
            distFromSpring <= 2.5 -> "large"
            distFromSpring >= NEAP_POINT - 2.5 -> "small"
            else -> "average"
        }
    }

    /**
     * Short label for where we are in the spring/neap cycle, e.g.
     * "Spring tides", "Neap tides", "Springs in 3d", "Neaps in 5d".
     */
    fun springNeapLabel(nowEpoch: Long): String {
        // Distance into the current spring→neap→spring cycle (0 = spring).
        val x = moonAgeDays(nowEpoch).mod(SPRING_NEAP_CYCLE)
        val near = 1.6
        return when {
            x <= near || x >= SPRING_NEAP_CYCLE - near -> "Spring tides"
            abs(x - NEAP_POINT) <= near -> "Neap tides"
            x < NEAP_POINT -> "Neaps in ${(NEAP_POINT - x).roundToInt().coerceAtLeast(1)}d"
            else -> "Springs in ${(SPRING_NEAP_CYCLE - x).roundToInt().coerceAtLeast(1)}d"
        }
    }
}
