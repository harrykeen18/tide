package com.harrykeen.tide

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TideHarmonicsTest {

    /** Heights above LAT computed by scripts/tidefit.py (golden.json) for the same constants. */
    private val golden = listOf(
        "2026-11-20T00:17:00Z" to 2.2316411359090447,
        "2026-11-20T06:17:00Z" to 1.3839234974231205,
        "2026-11-20T12:17:00Z" to 2.4521801507182515,
        "2026-11-20T18:17:00Z" to 1.0670832849565444,
        "2031-03-05T09:00:00Z" to 1.4975633313708072,
        "2038-07-01T00:00:00Z" to 2.411701871621528,
    )

    @Test
    fun matchesTheFitScriptToTheMillimetre() {
        for ((iso, expected) in golden) {
            val actual = TideHarmonics.heightAboveLat(Instant.parse(iso).epochSecond)
            // Constants are rounded when written to Kotlin, so allow 2 mm.
            assertEquals(expected, actual, 0.002, "height at $iso")
        }
    }

    @Test
    fun constantsLineUpWithTheConstituentTable() {
        assertEquals(
            TideHarmonics.CONSTITUENTS.map { it.name },
            TideConstants.CONSTANTS.map { it.name },
        )
    }

    @Test
    fun staysBetweenLatAndHatAcrossAYear() {
        val start = Instant.parse("2027-01-01T00:00:00Z").epochSecond
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (i in 0 until 365 * 24 * 6) {
            val h = TideHarmonics.heightAboveLat(start + i * 600L)
            lo = minOf(lo, h)
            hi = maxOf(hi, h)
        }
        assertTrue(lo >= -0.01, "lowest $lo should not go below LAT")
        assertTrue(hi <= TideConstants.HAT_ABOVE_LAT_M + 0.01, "highest $hi should not exceed HAT")
        assertTrue(hi - lo > 3.0, "a year's range ${hi - lo} should include spring tides")
    }
}
