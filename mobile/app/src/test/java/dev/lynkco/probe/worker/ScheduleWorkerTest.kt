package dev.lynkco.probe.worker

import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.DailyTaskSetting
import dev.lynkco.probe.domain.model.ScheduleSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleWorkerTest {
    private fun ctx(now: Int = 510, account: String? = "a", valid: Boolean = true, vehicle: String? = "v") =
        WorkerContext(account, "2026-12-22", now, 1, valid, vehicle)
    private fun settings() = ScheduleSettings(
        signin = DailyTaskSetting(true, "08:30", false, 30),
        share = DailyTaskSetting(true, "12:00", false, 60),
        acSchedules = listOf(AcSchedule("s1", "a", "v", true, setOf(2), "08:30", 24.0)))

    @Test fun coldStartWorksWithoutUiAndUnknownAccountStops() {
        val w = ScheduleWorker(WorkerLedger())
        assertTrue(w.decideSignin(ctx(now = signinTarget(), account = "a"), settings()).run)
        assertFalse(w.decideSignin(ctx(account = null), settings()).run)
        assertFalse(w.decideSignin(ctx(valid = false), settings()).run)
    }

    @Test fun windowAndDedupOncePerBusinessDate() {
        val ledger = WorkerLedger(); val w = ScheduleWorker(ledger)
        val target = dev.lynkco.probe.domain.usecase.ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)
        assertFalse(w.decideSignin(ctx(now = target - 1), settings()).run)
        val d = w.decideSignin(ctx(now = target), settings())
        assertTrue(d.run); ledger.markProcessed(d.taskKey!!, "ok")
        assertFalse(w.decideSignin(ctx(now = target), settings()).run)
    }

    @Test fun missedWindowIsRecordedAsMissed() {
        val w = ScheduleWorker(WorkerLedger())
        val target = dev.lynkco.probe.domain.usecase.ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)
        val d = w.decideSignin(ctx(now = target + 21), settings())
        assertEquals("错过", d.reason); assertFalse(d.run)
    }

    @Test fun acRemindDoesNotHoldVinAndStopsAfterVehicleSwitch() {
        val w = ScheduleWorker(WorkerLedger())
        val all = w.decideAcReminders(ctx(now = 510, vehicle = "v"), settings())
        assertTrue(all.any { it.run && it.action == "AC_REMIND" })
        val switched = w.decideAcReminders(ctx(now = 510, vehicle = "other"), settings())
        assertTrue(switched.any { it.reason == "切车后停用旧车预约" && !it.run })
    }
}

private fun signinTarget(): Int =
    dev.lynkco.probe.domain.usecase.ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)
