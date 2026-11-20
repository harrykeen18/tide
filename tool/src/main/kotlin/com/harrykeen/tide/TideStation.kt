package com.harrykeen.tide

/**
 * The single location this tool reports on.
 *
 * Heights come from [TideConstants], fitted to the Cascais tide gauge a few
 * kilometres east; the tide at Sao Pedro differs by minutes and centimetres.
 * For another coastline, re-run scripts/tidefit.py on a nearby gauge.
 */
object TideStation {
    /** Human-readable label shown at the top of the screen. */
    const val NAME: String = "Sao Pedro"

    /** Decimal degrees; informational only (the constants fix the location). */
    const val LATITUDE: Double = 38.693490
    const val LONGITUDE: Double = -9.369541

    /**
     * Fixed vertical scale for the chart, in metres. Heights come back on the
     * LAT datum (lowest astronomical tide), so the floor is ~0; the ceiling is
     * roughly the local highest astronomical tide. Because the scale is fixed
     * (not auto-fit to each day), the wave's amplitude honestly reflects the
     * spring/neap cycle — small at neaps, large at springs. Tune the ceiling to
     * your location: too high makes every wave look small, too low clips springs.
     */
    const val CHART_MIN_M: Double = 0.0
    const val CHART_MAX_M: Double = 3.8 // HAT is 3.60 m (TideConstants)
}
