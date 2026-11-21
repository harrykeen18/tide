package com.harrykeen.tide

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TideHarmonicsTest {

    private val cascais = TestCatalog.cascais

    /** Heights above LAT for Cascais, computed by scripts/tidefit.py from the catalogue's own (rounded) entry. */
    private val golden = listOf(
        "2026-11-20T00:17:00Z" to 2.230809209536881,
        "2026-11-20T06:17:00Z" to 1.3847389415447147,
        "2026-11-20T12:17:00Z" to 2.4512454336654548,
        "2026-11-20T18:17:00Z" to 1.0655243288478933,
        "2031-03-05T09:00:00Z" to 1.4946686361080626,
        "2038-07-01T00:00:00Z" to 2.406752858422397,
    )

    @Test
    fun matchesTheFitScriptToTheMillimetre() {
        for ((iso, expected) in golden) {
            val actual = TideHarmonics.heightAboveLat(Instant.parse(iso).epochSecond, cascais)
            assertEquals(expected, actual, 0.0005, "height at $iso")
        }
    }

    @Test
    fun everyGaugeHasAConstantPerConstituent() {
        // TideStations.parse also checks the catalogue's constituent names.
        assertTrue(TestCatalog.gauges.isNotEmpty())
        val n = TideHarmonics.CONSTITUENTS.size
        assertTrue(TestCatalog.gauges.all { it.amplitudesM.size == n && it.phasesDeg.size == n })
    }

    @Test
    fun staysBetweenLatAndHatAcrossAYear() {
        val start = Instant.parse("2027-01-01T00:00:00Z").epochSecond
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (i in 0 until 365 * 24 * 6) {
            val h = TideHarmonics.heightAboveLat(start + i * 600L, cascais)
            lo = minOf(lo, h)
            hi = maxOf(hi, h)
        }
        assertTrue(lo >= -0.01, "lowest $lo should not go below LAT")
        assertTrue(hi <= cascais.hatAboveLatM + 0.01, "highest $hi should not exceed HAT")
        assertTrue(hi - lo > 3.0, "a year's range ${hi - lo} should include spring tides")
    }
}
