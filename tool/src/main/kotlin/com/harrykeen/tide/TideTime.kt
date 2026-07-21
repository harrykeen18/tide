package com.harrykeen.tide

import java.time.LocalDate
import java.time.ZoneId

/** A midnight-to-midnight window in the device's local time zone. */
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
}

object TideTime {
    /** Today's local midnight-to-midnight window. */
    fun todayWindow(
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
    ): DayWindow {
        val start = today.atStartOfDay(zone).toEpochSecond()
        val end = today.plusDays(1).atStartOfDay(zone).toEpochSecond()
        return DayWindow(start, end)
    }

    fun nowEpoch(): Long = System.currentTimeMillis() / 1000
}
