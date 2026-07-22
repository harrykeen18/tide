package com.harrykeen.tide

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A daytime window (see [TideTime.todayWindow]) in the device's local time zone. */
data class DayWindow(val startEpoch: Long, val endEpoch: Long) {
    val lengthSeconds: Long get() = endEpoch - startEpoch

    /**
     * Where [nowEpoch] sits across the window as a 0f..1f fraction, for
     * placing the "Now" marker on the curve. Clamped to the window.
     */
    fun fractionOf(nowEpoch: Long): Float {
        if (lengthSeconds <= 0) return 0f
        return ((nowEpoch - startEpoch).toDouble() / lengthSeconds).toFloat().coerceIn(0f, 1f)
    }

    fun contains(nowEpoch: Long): Boolean = nowEpoch in startEpoch until endEpoch

    /**
     * Hour-axis ticks as (localHour, fraction) pairs, every [stepHours] hours,
     * aligned to multiples of [stepHours] within the window.
     */
    fun hourTicks(stepHours: Int = 3, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Int, Float>> {
        val startHour = Instant.ofEpochSecond(startEpoch).atZone(zone).hour
        val totalHours = (lengthSeconds / 3600).toInt()
        if (totalHours <= 0) return emptyList()
        var h = if (startHour % stepHours == 0) startHour else startHour + (stepHours - startHour % stepHours)
        val ticks = mutableListOf<Pair<Int, Float>>()
        while (h <= startHour + totalHours) {
            ticks.add(h to (h - startHour).toFloat() / totalHours)
            h += stepHours
        }
        return ticks
    }
}

object TideTime {
    /** Daytime window is 5am..10pm; the overnight low-activity hours are hidden. */
    const val START_HOUR = 5
    const val END_HOUR = 22

    /** Today's local daytime window (6am..10pm). */
    fun todayWindow(
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
    ): DayWindow {
        val start = today.atTime(START_HOUR, 0).atZone(zone).toEpochSecond()
        val end = today.atTime(END_HOUR, 0).atZone(zone).toEpochSecond()
        return DayWindow(start, end)
    }

    fun nowEpoch(): Long = System.currentTimeMillis() / 1000
}
