package com.harrykeen.tide

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Web Mercator in "world units": the whole world is the unit square, x east
 * from the antimeridian, y south from the top edge (~85°N).
 */
internal object Mercator {
    private const val MAX_LAT = 85.05112878

    fun x(lon: Double): Double = (lon + 180.0) / 360.0

    fun y(lat: Double): Double {
        val r = lat.coerceIn(-MAX_LAT, MAX_LAT) * PI / 180.0
        return (1.0 - ln(tan(PI / 4 + r / 2)) / PI) / 2.0
    }

    fun lon(x: Double): Double = x * 360.0 - 180.0

    fun lat(y: Double): Double = atan(sinh(PI * (1.0 - 2.0 * y))) * 180.0 / PI
}

/** One coastline polyline, as interleaved world-unit x/y, with its bounding box. */
internal class CoastPath(val xy: FloatArray, val minX: Float, val minY: Float, val maxX: Float, val maxY: Float)

/**
 * The map's coastlines at a few levels of detail, coarsest first: the asset
 * [ASSET], packed by scripts/coastmap.py from Natural Earth.
 */
internal class Coastline(val levels: List<List<CoastPath>>) {

    companion object {
        const val ASSET = "coast.bin"

        /** See scripts/coastmap.py for the format. */
        fun parse(bytes: ByteArray): Coastline {
            var at = 0
            fun u16(): Int = (bytes[at].toInt() and 0xFF or (bytes[at + 1].toInt() and 0xFF shl 8)).also { at += 2 }
            fun i16(): Int = u16().toShort().toInt()
            fun i32(): Int = (u16() or (u16() shl 16))

            val levels = List(i32()) {
                List(i32()) {
                    val n = u16()
                    val xy = FloatArray(n * 2)
                    var lon = i32()
                    var lat = i32()
                    var minX = Float.MAX_VALUE
                    var minY = Float.MAX_VALUE
                    var maxX = -Float.MAX_VALUE
                    var maxY = -Float.MAX_VALUE
                    for (i in 0 until n) {
                        if (i > 0) {
                            lon += i16()
                            lat += i16()
                        }
                        val x = Mercator.x(lon * UNIT).toFloat()
                        val y = Mercator.y(lat * UNIT).toFloat()
                        xy[2 * i] = x
                        xy[2 * i + 1] = y
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                    CoastPath(xy, minX, minY, maxX, maxY)
                }
            }
            return Coastline(levels)
        }

        private const val UNIT = 1e-4
    }
}

/** A gauge as the map draws it. */
internal class MapPoint(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val checkRmsM: Double,
    /** An EOT20 model point rather than a real gauge. */
    val model: Boolean,
) {
    val x: Float = Mercator.x(longitude).toFloat()
    val y: Float = Mercator.y(latitude).toFloat()

    companion object {
        fun of(gauge: TideGauge) = MapPoint(
            gauge.id, gauge.name, gauge.latitude, gauge.longitude, gauge.checkRmsM, gauge.id.startsWith("eot20:"),
        )
    }
}

internal object MapPoints {
    /** The point closest to (lat, lon), with its distance in km. Runs every frame of a pan, so no allocation. */
    fun nearest(points: List<MapPoint>, latitude: Double, longitude: Double): Pair<MapPoint, Double>? {
        var best: MapPoint? = null
        var bestKm = Double.MAX_VALUE
        for (p in points) {
            val km = TideStations.distanceKm(latitude, longitude, p.latitude, p.longitude)
            if (km < bestKm) {
                best = p
                bestKm = km
            }
        }
        return best?.let { it to bestKm }
    }
}
