package com.harrykeen.tide

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Harmonic tide prediction: the height is a mean level plus a sum of cosines,
 * one per tidal constituent, each with its own astronomical speed.
 *
 * This mirrors `scripts/tidefit.py` term for term (astro, base_nodal,
 * arguments). The constants in [TideConstants] were fitted with that exact
 * formulation, so phase conventions cancel out; only the speeds (Doodson
 * numbers) and nodal corrections have to be right, and the golden test pins
 * this port to the script's output.
 */
internal object TideHarmonics {

    /** Doodson numbers on (tau, s, h, p, N', p1) and nodal factors built from base constituents. */
    class Constituent(val name: String, val doodson: IntArray, val nodal: List<Pair<String, Double>>)

    val CONSTITUENTS: List<Constituent> = listOf(
        c("SA", 0, 0, 1, 0, 0, 0),
        c("SSA", 0, 0, 2, 0, 0, 0),
        c("MM", 0, 1, 0, -1, 0, 0, "MM" to 1.0),
        c("MSF", 0, 2, -2, 0, 0, 0, "M2" to -1.0),
        c("MF", 0, 2, 0, 0, 0, 0, "MF" to 1.0),
        c("2Q1", 1, -3, 0, 2, 0, 0, "O1" to 1.0),
        c("Q1", 1, -2, 0, 1, 0, 0, "O1" to 1.0),
        c("RHO1", 1, -2, 2, -1, 0, 0, "O1" to 1.0),
        c("O1", 1, -1, 0, 0, 0, 0, "O1" to 1.0),
        c("P1", 1, 1, -2, 0, 0, 0),
        c("S1", 1, 1, -1, 0, 0, 0),
        c("K1", 1, 1, 0, 0, 0, 0, "K1" to 1.0),
        c("J1", 1, 2, 0, -1, 0, 0, "J1" to 1.0),
        c("OO1", 1, 3, 0, 0, 0, 0, "OO1" to 1.0),
        c("2N2", 2, -2, 0, 2, 0, 0, "M2" to 1.0),
        c("MU2", 2, -2, 2, 0, 0, 0, "M2" to 1.0),
        c("N2", 2, -1, 0, 1, 0, 0, "M2" to 1.0),
        c("NU2", 2, -1, 2, -1, 0, 0, "M2" to 1.0),
        c("M2", 2, 0, 0, 0, 0, 0, "M2" to 1.0),
        c("LDA2", 2, 1, -2, 1, 0, 0, "M2" to 1.0),
        c("L2", 2, 1, 0, -1, 0, 0, "M2" to 1.0),
        c("T2", 2, 2, -3, 0, 0, 1),
        c("S2", 2, 2, -2, 0, 0, 0),
        c("K2", 2, 2, 0, 0, 0, 0, "K2" to 1.0),
        c("M3", 3, 0, 0, 0, 0, 0, "M2" to 1.5),
        c("MK3", 3, 1, 0, 0, 0, 0, "M2" to 1.0, "K1" to 1.0),
        c("MN4", 4, -1, 0, 1, 0, 0, "M2" to 2.0),
        c("M4", 4, 0, 0, 0, 0, 0, "M2" to 2.0),
        c("MS4", 4, 2, -2, 0, 0, 0, "M2" to 1.0),
        c("S4", 4, 4, -4, 0, 0, 0),
        c("M6", 6, 0, 0, 0, 0, 0, "M2" to 3.0),
        c("2MS6", 6, 2, -2, 0, 0, 0, "M2" to 2.0),
    )

    /** 2000-01-01T12:00Z, the epoch the astronomical arguments count from. */
    private const val J2000_EPOCH_SECONDS = 946_728_000L

    /** Height above LAT, in metres, at [epochSeconds] (UTC). */
    fun heightAboveLat(epochSeconds: Long, constants: List<TideConstants.Constant> = TideConstants.CONSTANTS): Double {
        val days = (epochSeconds - J2000_EPOCH_SECONDS) / 86_400.0
        val t = days / 36_525.0
        val s = 218.3165 + 481_267.8813 * t
        val h = 280.4665 + 36_000.7698 * t
        val p = 83.3532 + 4_069.0137 * t
        val n = 125.0445 - 1_934.1363 * t
        val p1 = 282.9384 + 1.7195 * t
        // Mean lunar time: 360*days is the solar hour angle counted from noon.
        val tau = 360.0 * days + h - s
        val args = doubleArrayOf(tau, s, h, p, -n, p1)
        val nodal = baseNodal(n)

        var height = TideConstants.Z0_ABOVE_LAT_M
        CONSTITUENTS.forEachIndexed { i, con ->
            var v = 0.0
            for (k in 0 until 6) v += con.doodson[k] * args[k]
            var f = 1.0
            var u = 0.0
            for ((base, power) in con.nodal) {
                val (bf, bu) = nodal.getValue(base)
                f *= bf.pow(abs(power))
                u += power * bu
            }
            val constant = constants[i]
            height += f * constant.amplitudeM * cos(Math.toRadians(v + u - constant.phaseDeg))
        }
        return height
    }

    /** Nodal amplitude factor f and phase u (degrees) for base constituents (Pugh 1987, table 4.3). */
    private fun baseNodal(nodeDeg: Double): Map<String, Pair<Double, Double>> {
        val r = Math.toRadians(nodeDeg)
        val c1 = cos(r)
        val c2 = cos(2 * r)
        val c3 = cos(3 * r)
        val s1 = sin(r)
        val s2 = sin(2 * r)
        val s3 = sin(3 * r)
        return mapOf(
            "MM" to ((1.0 - 0.1300 * c1 + 0.0013 * c2) to 0.0),
            "MF" to ((1.0429 + 0.4135 * c1 - 0.004 * c2) to (-23.74 * s1 + 2.68 * s2 - 0.38 * s3)),
            "O1" to ((1.0089 + 0.1871 * c1 - 0.0147 * c2 + 0.0014 * c3) to (10.80 * s1 - 1.34 * s2 + 0.19 * s3)),
            "K1" to ((1.0060 + 0.1150 * c1 - 0.0088 * c2 + 0.0006 * c3) to (-8.86 * s1 + 0.68 * s2 - 0.07 * s3)),
            "J1" to ((1.0129 + 0.1676 * c1 - 0.0170 * c2 + 0.0016 * c3) to (-12.94 * s1 + 1.34 * s2 - 0.19 * s3)),
            "OO1" to ((1.1027 + 0.6504 * c1 + 0.0317 * c2 - 0.0014 * c3) to (-36.68 * s1 + 4.02 * s2 - 0.57 * s3)),
            "M2" to ((1.0004 - 0.0373 * c1 + 0.0002 * c2) to (-2.14 * s1)),
            "K2" to ((1.0241 + 0.2863 * c1 + 0.0083 * c2 - 0.0015 * c3) to (-17.74 * s1 + 0.68 * s2 - 0.04 * s3)),
        )
    }

    private fun c(
        name: String, d0: Int, d1: Int, d2: Int, d3: Int, d4: Int, d5: Int,
        vararg nodal: Pair<String, Double>,
    ) = Constituent(name, intArrayOf(d0, d1, d2, d3, d4, d5), nodal.toList())
}
