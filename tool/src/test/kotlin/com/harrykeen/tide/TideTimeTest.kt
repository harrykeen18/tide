package com.harrykeen.tide

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class TideTimeTest {

    @Test
    fun dayLabelsReadNaturally() {
        val today = LocalDate.of(2026, 11, 22)
        assertEquals("Today", TideTime.dayLabel(0, today))
        assertEquals("Tomorrow", TideTime.dayLabel(1, today))
        assertEquals("Tue 24 Nov", TideTime.dayLabel(2, today))
    }

    @Test
    fun dayWindowsStepByWholeDays() {
        val zone = ZoneId.of("Europe/Lisbon")
        val today = TideTime.todayWindow(zone)
        val tomorrow = TideTime.dayWindow(1, zone)
        assertEquals(86_400L, tomorrow.startEpoch - today.startEpoch)
        assertEquals(today.lengthSeconds, tomorrow.lengthSeconds)
    }
}
