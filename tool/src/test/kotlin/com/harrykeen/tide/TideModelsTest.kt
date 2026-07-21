package com.harrykeen.tide

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TideModelsTest {

    private fun tides(
        points: List<TidePoint> = emptyList(),
        extremes: List<TideExtreme> = emptyList(),
        start: Long = 0,
        end: Long = 86_400,
    ) = StoredTides(
        stationName = "Test",
        latitude = 0.0,
        longitude = 0.0,
        fetchedAtEpoch = 0,
        windowStartEpoch = start,
        windowEndEpoch = end,
        extremes = extremes,
        points = points,
    )

    @Test
    fun heightAt_interpolatesBetweenPoints() {
        val t = tides(points = listOf(TidePoint(0, 1.0), TidePoint(100, 3.0)))
        assertEquals(2.0, t.heightAt(50)!!, 1e-9)
    }

    @Test
    fun heightAt_clampsToEnds() {
        val t = tides(points = listOf(TidePoint(10, 1.0), TidePoint(20, 2.0)))
        assertEquals(1.0, t.heightAt(0)!!, 1e-9)
        assertEquals(2.0, t.heightAt(999)!!, 1e-9)
    }

    @Test
    fun heightAt_nullWhenNoPoints() {
        assertNull(tides().heightAt(50))
    }

    @Test
    fun isRising_trueWhenNextExtremeIsHigh() {
        val t = tides(
            extremes = listOf(
                TideExtreme(100, 0.5, TideType.Low),
                TideExtreme(200, 3.0, TideType.High),
            ),
        )
        assertTrue(t.isRising(150) == true)
        assertTrue(t.isRising(50) == false) // next extreme is the Low
    }

    @Test
    fun covers_respectsWindow() {
        val t = tides(start = 100, end = 200)
        assertTrue(t.covers(150))
        assertTrue(!t.covers(200))
        assertTrue(!t.covers(50))
    }
}
