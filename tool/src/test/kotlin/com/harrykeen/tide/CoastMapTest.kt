package com.harrykeen.tide

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoastMapTest {

    @Test
    fun mercatorRoundTrips() {
        for ((lat, lon) in listOf(0.0 to 0.0, 38.69 to -9.42, -33.9 to 18.4, 80.0 to 179.9, -60.0 to -179.9)) {
            assertEquals(lat, Mercator.lat(Mercator.y(lat)), 1e-9)
            assertEquals(lon, Mercator.lon(Mercator.x(lon)), 1e-9)
        }
    }

    @Test
    fun mercatorPutsTheEquatorAndGreenwichInTheMiddle() {
        assertEquals(0.5, Mercator.x(0.0), 1e-12)
        assertEquals(0.5, Mercator.y(0.0), 1e-12)
        assertTrue(Mercator.y(50.0) < 0.5, "north is up")
    }

    @Test
    fun bundledCoastlineParses() {
        val coast = Coastline.parse(File("src/main/assets/${Coastline.ASSET}").readBytes())
        assertEquals(3, coast.levels.size)
        // Finer levels have more points.
        val points = coast.levels.map { level -> level.sumOf { it.xy.size / 2 } }
        assertTrue(points[0] < points[1] && points[1] < points[2], "$points")
        for (line in coast.levels.flatten()) {
            assertTrue(line.xy.size >= 4)
            assertTrue(line.minX >= 0f && line.maxX <= 1f && line.minY >= 0f && line.maxY <= 1f)
            // No step jumps across the antimeridian (which would draw a line across the world).
            for (i in 2 until line.xy.size step 2) {
                assertTrue(kotlin.math.abs(line.xy[i] - line.xy[i - 2]) < 0.5f)
            }
        }
    }

    @Test
    fun nearestPointIsTheClosestGauge() {
        val points = TestCatalog.gauges.map(MapPoint::of)
        val (p, km) = MapPoints.nearest(points, 38.6917, -9.4167)!!
        assertEquals(TestCatalog.cascais.id, p.id)
        assertTrue(km < 1)
        assertTrue(points.single { it.id == "eot20:14.728,-17.365" }.model)
    }
}
