package com.harrykeen.tide

import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TidePredictorTest {

    private val start = Instant.parse("2026-11-20T05:00:00Z").epochSecond
    private val end = Instant.parse("2026-11-20T22:00:00Z").epochSecond

    @Test
    fun findsTurningPointsToTheMinuteOnAKnownCurve() {
        // A 12.42 h cosine peaking at 08:13 UTC: high, then low 6.21 h later, then high.
        val peak = Instant.parse("2026-11-20T08:13:00Z").epochSecond
        val period = (12.42 * 3600).toLong()
        val curve = { t: Long -> 2.0 + cos(2 * PI * (t - peak) / period) }

        val extremes = TidePredictor.extremes(start, end, curve)

        assertEquals(listOf(TideType.High, TideType.Low, TideType.High), extremes.map { it.type })
        assertEquals(peak, extremes[0].epochSeconds)
        assertTrue(abs(extremes[1].epochSeconds - (peak + period / 2)) <= 60, "low within a minute")
        assertTrue(abs(extremes[2].epochSeconds - (peak + period)) <= 60, "second high within a minute")
        // Refined to whole minutes, so heights are exact only to the curve's flatness there.
        assertEquals(3.0, extremes[0].heightM, 1e-4)
        assertEquals(1.0, extremes[1].heightM, 1e-4)
    }

    @Test
    fun aRealDayAlternatesHighsAndLowsInsideTheWindow() {
        val tides = TidePredictor.predict(start, end, TestCatalog.cascais)

        // Turns come every ~6.2 h, so 17 h holds 2-3 (this day: 10:52 high, 17:12 low UTC,
        // matching scripts/tidefit.py; the 04:42 low falls just before the window).
        assertTrue(tides.extremes.size in 2..3, "a 17 h window holds 2-3 turns, got ${tides.extremes.size}")
        tides.extremes.zipWithNext { a, b ->
            assertTrue(a.type != b.type, "highs and lows alternate")
            assertTrue(b.epochSeconds - a.epochSeconds in 4 * 3600..8 * 3600, "turns 4-8 h apart")
        }
        assertTrue(tides.extremes.all { it.epochSeconds in start..end })
        tides.extremes.filter { it.type == TideType.High }.forEach { high ->
            tides.extremes.filter { it.type == TideType.Low }.forEach { low -> assertTrue(high.heightM > low.heightM) }
        }
    }

    @Test
    fun theCurveSpansTheWholeWindow() {
        val tides = TidePredictor.predict(start, end, TestCatalog.cascais)

        assertEquals(start, tides.points.first().epochSeconds)
        assertEquals(end, tides.points.last().epochSeconds)
        assertTrue(tides.covers(start + 3600))
        val mid = start + (end - start) / 2
        assertEquals(TideHarmonics.heightAboveLat(mid, TestCatalog.cascais), tides.heightAt(mid)!!, 0.01)
    }
}
