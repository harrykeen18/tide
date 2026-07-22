package com.harrykeen.tide

/**
 * The single tide station this tool reports on.
 *
 * v1 is intentionally a single hard-coded location. Swap these constants for
 * your own coastline. WorldTides works from any lat/lon and snaps to the
 * nearest supported tide station, so you don't need a station id — just
 * coordinates near the water you care about.
 */
object TideStation {
    /** Human-readable label shown at the top of the screen. */
    const val NAME: String = "Sao Pedro"

    /** Decimal degrees. TODO: replace with your location. */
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
    const val CHART_MAX_M: Double = 4.2
}
