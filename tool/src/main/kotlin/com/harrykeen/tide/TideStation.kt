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
}
