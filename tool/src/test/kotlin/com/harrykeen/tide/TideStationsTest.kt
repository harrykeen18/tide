package com.harrykeen.tide

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TideStationsTest {

    @Test
    fun saoPedroPicksCascais() {
        val (gauge, km) = TideStations.nearest(TestCatalog.gauges, 38.6935, -9.3695)
        assertEquals("Cascais", gauge.name)
        assertTrue(km < 10, "Cascais is a few km from Sao Pedro, got $km")
    }

    @Test
    fun nearestIsTheClosestGauge() {
        val a = gauge(1, 0.0, 0.0)
        val b = gauge(2, 10.0, 10.0)
        assertEquals(2, TideStations.nearest(listOf(a, b), 9.0, 9.5).first.id)
        assertEquals(1, TideStations.nearest(listOf(a, b), 1.0, -1.0).first.id)
    }

    @Test
    fun distanceMatchesAKnownLeg() {
        // London (51.5074, -0.1278) to Paris (48.8566, 2.3522) is ~344 km.
        assertEquals(344.0, TideStations.distanceKm(51.5074, -0.1278, 48.8566, 2.3522), 3.0)
    }

    @Test
    fun placeLabelRoundsSensibly() {
        assertEquals("Cascais", placeLabel(TidePlace("Cascais", null)))
        assertEquals("Cascais · 3.2 km away", placeLabel(TidePlace("Cascais", 3.21)))
        assertEquals("Brest · 140 km away", placeLabel(TidePlace("Brest", 139.6)))
    }

    private fun gauge(id: Int, lat: Double, lon: Double) = TideGauge(
        id, "g$id", "", lat, lon, 1.0, 2.0, DoubleArray(32), DoubleArray(32), 0.1,
    )
}
