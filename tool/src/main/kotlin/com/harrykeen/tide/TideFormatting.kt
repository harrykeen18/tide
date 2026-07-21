package com.harrykeen.tide

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

enum class HeightUnit { Meters, Feet }

fun HeightUnit.toggle(): HeightUnit = when (this) {
    HeightUnit.Meters -> HeightUnit.Feet
    HeightUnit.Feet -> HeightUnit.Meters
}

fun HeightUnit.storageValue(): String = when (this) {
    HeightUnit.Meters -> "m"
    HeightUnit.Feet -> "ft"
}

fun heightUnitFromStorage(value: String?): HeightUnit =
    if (value == "ft") HeightUnit.Feet else HeightUnit.Meters

private const val METERS_TO_FEET = 3.28084

/** "1.3m" / "4.3ft" — one decimal, matching the reference chip. */
fun formatHeight(meters: Double, unit: HeightUnit): String = when (unit) {
    HeightUnit.Meters -> "${meters.round1()}m"
    HeightUnit.Feet -> "${(meters * METERS_TO_FEET).round1()}ft"
}

private val clockFormatter = DateTimeFormatter.ofPattern("h:mm", Locale.US)

/** "2:04am" / "8:43pm" — lowercase, no space, like the reference labels. */
fun formatClock(epochSeconds: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochSecond(epochSeconds).atZone(zone)
    val hhmm = time.format(clockFormatter)
    val suffix = if (time.hour < 12) "am" else "pm"
    return "$hhmm$suffix"
}

/** Axis ticks: "12am", "3am", "Noon", "3pm". */
fun formatHourTick(hour: Int): String = when (hour) {
    0, 24 -> "12am"
    12 -> "Noon"
    in 1..11 -> "${hour}am"
    else -> "${hour - 12}pm"
}

fun risingLabel(isRising: Boolean?): String = when (isRising) {
    true -> "Rising"
    false -> "Falling"
    null -> ""
}

fun TideType.label(): String = when (this) {
    TideType.High -> "High"
    TideType.Low -> "Low"
}

private fun Double.round1(): String {
    val rounded = (this * 10).roundToInt() / 10.0
    return if (rounded == rounded.toLong().toDouble()) {
        rounded.toLong().toString()
    } else {
        rounded.toString()
    }
}
