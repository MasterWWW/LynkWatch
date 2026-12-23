package dev.lynkco.probe.worker

import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.DailyTaskSetting
import dev.lynkco.probe.domain.model.ScheduleSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleNextTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun settings() = ScheduleSettings(
        signin = DailyTaskSetting(true, "08:30", false, 30),
        share = DailyTaskSetting(true, "12:00", false, 60),
        acSchedules = listOf(AcSchedule("s1", "a", "v", true, setOf(1, 2, 3, 4, 5), "07:45", 24.0)),
    )

    private fun epoch(y: Int, m: Int, d: Int, hh: Int, mm: Int) =
        ZonedDateTime.of(y, m, d, hh, mm, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun noAccountMeansNothingScheduled() {
        assertNull(ScheduleNext.nextOccurrence(settings(), null, "v", epoch(2026, 12, 22, 0, 0), zone))
    }

    @Test fun earliestSameDayCandidateWins() {
        val o = ScheduleNext.nextOccurrence(settings(), "a", "v", epoch(2026, 12, 22, 0, 0), zone)!!
        assertEquals("ac:s1", o.label)
        assertEquals(7 * 60 + 45, o.targetMinute)
    }

    @Test fun vehicleMismatchSkipsAcButKeepsDaily() {
        val o = ScheduleNext.nextOccurrence(settings(), "a", "other", epoch(2026, 12, 22, 0, 0), zone)!!
        assertEquals("signin", o.label)
        assertTrue(o.targetMinute >= 8 * 60 + 30)
    }

    @Test fun passedTargetsRollToNextDay() {
        // 当天 23:55：今天所有目标已过，返回明天最早。
        val o = ScheduleNext.nextOccurrence(settings(), "a", "v", epoch(2026, 12, 22, 23, 55), zone)!!
        assertEquals("2026-12-23", o.businessDate)
        assertEquals("ac:s1", o.label)
    }

    @Test fun inWindowReschedulesImmediatelyNotNextDay() {
        // 修复：目标时间后 20 分钟窗口内重排应立即执行，而不是直接跳到次日。
        val s = ScheduleSettings(signin = DailyTaskSetting(true, "08:30", false, 30))
        val target = dev.lynkco.probe.domain.usecase.ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)
        val inWindow = epoch(2026, 12, 22, target / 60, target % 60) + 10 * 60_000L
        val o = ScheduleNext.nextOccurrence(s, "a", "v", inWindow, zone)!!
        assertEquals(inWindow, o.epochMs)
        assertEquals("2026-12-22", o.businessDate)
    }

    @Test fun allDisabledMeansNothing() {
        val s = settings().copy(signin = DailyTaskSetting(false), share = DailyTaskSetting(false), acSchedules = emptyList())
        assertNull(ScheduleNext.nextOccurrence(s, "a", "v", epoch(2026, 12, 22, 0, 0), zone))
    }
}