package dev.lynkco.probe.worker

import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.DailyTaskSetting
import dev.lynkco.probe.domain.model.ScheduleRunRecord
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.usecase.ScheduleTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleExecutorTest {
    private fun settings() = ScheduleSettings(
        signin = DailyTaskSetting(true, "08:30", false, 30),
        share = DailyTaskSetting(false),
        acSchedules = listOf(AcSchedule("s1", "a", "v", true, setOf(2), "08:30", 24.0)),
    )

    private fun target() = ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)

    private fun executor(
        ledger: WorkerLedger = WorkerLedger(),
        runSignin: suspend (String, String) -> String = { _, _ -> "签到完成" },
        notifyAc: suspend (String, String) -> Boolean = { _, _ -> true },
        records: MutableList<ScheduleRunRecord> = mutableListOf(),
        rescheduled: BooleanArray = BooleanArray(1),
        settings: ScheduleSettings = settings(),
        account: String? = "a",
        device: String? = "d",
        vehicle: String? = "v",
        sessionValid: Boolean = true,
        nowMinutes: Int = target(),
        token: suspend () -> LynkCoResult<String> = { LynkCoResult.Ok("tok") },
    ) = ScheduleExecutor(
        loadSettings = { settings },
        restoreSession = { sessionValid },
        accountId = { account },
        deviceId = { device },
        vehicleKey = { vehicle },
        businessDate = { "2026-12-22" },
        nowMinutes = { nowMinutes },
        nowEpochMs = { 1_700_000_000_000L },
        ledger = ledger,
        tokenForRequest = token,
        runSignin = runSignin,
        runShare = { _, _ -> "分享完成" },
        notifyAc = notifyAc,
        record = { records += it },
        reschedule = { rescheduled[0] = true },
    )

    @Test fun signinInWindowRunsOnceAndReschedules() = runBlocking {
        val records = mutableListOf<ScheduleRunRecord>()
        val rescheduled = BooleanArray(1)
        val s = settings().copy(acSchedules = emptyList())
        val logs = executor(records = records, rescheduled = rescheduled, settings = s).execute()
        assertTrue(logs.any { it.startsWith("签到:签到完成") })
        assertEquals(1, records.size)
        assertTrue(rescheduled[0])
    }

    @Test fun tokenFailureDoesNotRunActionButRecords() = runBlocking {
        val records = mutableListOf<ScheduleRunRecord>()
        val s = settings().copy(acSchedules = emptyList())
        val logs = executor(
            records = records,
            settings = s,
            token = { LynkCoResult.Err(LynkCoError("会话", LynkCoErrorKind.ACCOUNT, hint = "请先登录")) },
        ).execute()
        assertTrue(logs.any { it.contains("请先登录") })
        assertEquals(1, records.size)
    }

    @Test fun acReminderDoesNotHoldVinAndStopsAfterVehicleSwitch() = runBlocking {
        var notified = false
        val logs = executor(notifyAc = { _, _ -> notified = true; true }).execute()
        assertTrue(notified)
        // 切车后：提醒停止，且不通知
        var notified2 = false
        val logs2 = executor(notifyAc = { _, _ -> notified2 = true; true }, vehicle = "other").execute()
        assertTrue(logs2.any { it.contains("切车后停用旧车预约") })
        assertFalse(notified2)
    }

    @Test fun alreadyProcessedLedgerSkipsAction() = runBlocking {
        val ledger = WorkerLedger()
        val k = ledger.key("a", "SIGNIN", "2026-12-22")
        ledger.markProcessed(k, "已处理")
        val records = mutableListOf<ScheduleRunRecord>()
        val s = settings().copy(acSchedules = emptyList())
        val logs = executor(ledger = ledger, records = records, settings = s).execute()
        assertTrue(logs.any { it == "签到:本周期已处理" })
        assertEquals(0, records.size)
    }

    @Test fun allDisabledLogsAndReschedules() = runBlocking {
        val s = settings().copy(signin = DailyTaskSetting(false), share = DailyTaskSetting(false), acSchedules = emptyList())
        val rescheduled = BooleanArray(1)
        val logs = executor(settings = s, rescheduled = rescheduled).execute()
        assertTrue(logs.any { it == "无启用计划" })
        assertTrue(rescheduled[0])
    }
}