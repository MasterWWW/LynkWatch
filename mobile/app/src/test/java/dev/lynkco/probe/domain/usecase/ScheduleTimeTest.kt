package dev.lynkco.probe.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTimeTest {
    @Test fun fixedVectorsFromTriggerJs() {
        assertEquals(10, ScheduleTime.dailyOffset("2026-12-22", "signin", 30))
        assertEquals(1, ScheduleTime.dailyOffset("2026-12-22", "share", 60))
        assertEquals(5, ScheduleTime.dailyOffset("2026-12-23", "signin", 30))
        assertEquals(0, ScheduleTime.dailyOffset("2026-12-22", "signin", 0))
        assertTrue(ScheduleTime.dailyOffset("2026-12-22", "signin", 30) in 0..30)
    }
    @Test fun targetMinutesWrapsMidnight() {
        assertEquals(5, ScheduleTime.targetMinutes("23:55", "2026-12-22", "signin", 30))
        // 回绕：基准 23:55 + 10 分 → 00:05
        assertEquals(5, ScheduleTime.targetMinutes("23:55", "2026-12-22", "signin", 30) % 1440)
        assertEquals("00:05", ScheduleTime.fmtMinutes(5))
        assertNull(ScheduleTime.parseTime("25:00")); assertNull(ScheduleTime.parseTime("x"))
    }
    @Test fun windowBoundariesIncludeMinute20() {
        val target = 600
        assertEquals(DueState.NOT_DUE, ScheduleTime.state(599, target))
        assertEquals(DueState.EXECUTABLE, ScheduleTime.state(600, target))
        assertEquals(DueState.EXECUTABLE, ScheduleTime.state(620, target))
        assertEquals(DueState.MISSED, ScheduleTime.state(621, target))
        assertEquals(DueState.EXECUTABLE, ScheduleTime.state(1439, 1439))
    }
    @Test fun weekdayHelperMatchesLocalDate() {
        assertTrue(ScheduleTime.inWeekday("2026-12-22"))
        assertFalse(ScheduleTime.inWeekday("2026-12-26"))
    }
}
