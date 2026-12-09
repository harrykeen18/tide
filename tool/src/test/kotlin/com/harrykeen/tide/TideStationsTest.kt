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
    fun europeanCoastsHaveLocalGauges() {
        // EMODnet's national networks fill the gaps UHSLC leaves on the European mainland.
        val porto = TideStations.nearest(TestCatalog.gauges, 41.15, -8.68)
        assertEquals("Leixoes", porto.first.name)
        assertTrue(porto.second < 10)
        val bilbao = TideStations.nearest(TestCatalog.gauges, 43.30, -2.93)
        assertTrue(bilbao.second < 20, "Bilbao's nearest gauge is ${bilbao.first.name} at ${bilbao.second} km")
    }

    @Test
    fun usCoastsHaveNoaaGauges() {
        val sanFrancisco = TideStations.nearest(TestCatalog.gauges, 37.806, -122.466)
        assertEquals("noaa:9414290", sanFrancisco.first.id)
        val newYork = TideStations.nearest(TestCatalog.gauges, 40.70, -74.01)
        assertEquals("The Battery", newYork.first.name)
        assertTrue(newYork.second < 5)
    }

    @Test
    fun anchorageRecordsTheWholeTide() {
        // A cut-off IOC copy (2.9 m range) once won the duplicate check over NOAA's gauge.
        val (gauge, _) = TideStations.nearest(TestCatalog.gauges, 61.238, -149.89)
        assertEquals("noaa:9455920", gauge.id)
        assertTrue(gauge.hatAboveLatM > 10, "Anchorage's range is ~11.9 m, got ${gauge.hatAboveLatM}")
    }

    @Test
    fun coastsWithoutGaugesGetModelPoints() {
        for ((name, lat, lon) in listOf(Triple("Dakar", 14.69, -17.45), Triple("Lagos", 37.10, -8.67))) {
            val (gauge, km) = TideStations.nearest(TestCatalog.gauges, lat, lon)
            assertTrue(gauge.id.startsWith("eot20:"), "got ${gauge.id}")
            assertEquals(name, gauge.name)
            assertTrue(km < 15, "${gauge.name} is $km km away")
        }
    }

    @Test
    fun nearestIsTheClosestGauge() {
        val a = gauge(1, 0.0, 0.0)
        val b = gauge(2, 10.0, 10.0)
        assertEquals("g2", TideStations.nearest(listOf(a, b), 9.0, 9.5).first.id)
        assertEquals("g1", TideStations.nearest(listOf(a, b), 1.0, -1.0).first.id)
    }

    @Test
    fun distanceMatchesAKnownLeg() {
        // London (51.5074, -0.1278) to Paris (48.8566, 2.3522) is ~344 km.
        assertEquals(344.0, TideStations.distanceKm(51.5074, -0.1278, 48.8566, 2.3522), 3.0)
    }

    @Test
    fun nearbyListsClosestFirstAndCaps() {
        val list = TideStations.nearby(TestCatalog.gauges, 38.6935, -9.3695, limit = 5)
        assertEquals(5, list.size)
        assertEquals("Cascais", list.first().name)
        assertEquals(list.map { it.distanceKm }.sorted(), list.map { it.distanceKm })
    }

    @Test
    fun placeLabelSaysWhenPinned() {
        assertEquals("Nazare · 103 km away · pinned", placeLabel(TidePlace("Nazare", 103.2, pinned = true)))
        assertEquals("Nazare · pinned", placeLabel(TidePlace("Nazare", null, pinned = true)))
    }

    @Test
    fun placeLabelRoundsSensibly() {
        assertEquals("Cascais", placeLabel(TidePlace("Cascais", null)))
        assertEquals("Cascais · 3.2 km away", placeLabel(TidePlace("Cascais", 3.21)))
        assertEquals("Brest · 140 km away", placeLabel(TidePlace("Brest", 139.6)))
    }

    private fun gauge(id: Int, lat: Double, lon: Double) = TideGauge(
        "g$id", "g$id", "", lat, lon, 1.0, 2.0, DoubleArray(32), DoubleArray(32), 0.1,
    )
}
