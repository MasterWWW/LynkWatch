package dev.lynkco.probe.worker

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.ScheduleRunRecord
import dev.lynkco.probe.domain.model.ScheduleSettings

/**
 * 无 Android 依赖的调度执行器：组合 ScheduleWorker（纯决策）与注入的动作，结果写持久账本后重排。
 * Worker 每周期最多处理一次（ledger），提醒不写车，跳过/失败原因可查。
 */
class ScheduleExecutor(
    private val loadSettings: () -> ScheduleSettings?,
    private val restoreSession: suspend () -> Boolean,
    private val accountId: () -> String?,
    private val deviceId: () -> String?,
    private val vehicleKey: () -> String?,
    private val businessDate: () -> String,
    private val nowMinutes: () -> Int,
    private val nowEpochMs: () -> Long,
    private val ledger: WorkerLedger,
    private val tokenForRequest: suspend () -> LynkCoResult<String>,
    private val runSignin: suspend (String, String) -> String,
    private val runShare: suspend (String, String) -> String,
    private val notifyAc: suspend (String, String) -> Boolean,
    private val record: (ScheduleRunRecord) -> Unit,
    private val reschedule: () -> Unit,
) {
    suspend fun execute(): List<String> {
        val logs = ArrayList<String>()
        val sessionValid = restoreSession()
        val s = loadSettings()
        if (s == null) { logs += "计划数据损坏"; reschedule(); return logs }
        if (!s.signin.enabled && !s.share.enabled && s.acSchedules.none { it.enabled }) {
            logs += "无启用计划"; reschedule(); return logs
        }
        val ctx = WorkerContext(accountId(), businessDate(), nowMinutes(), s.version.toLong(), sessionValid, vehicleKey())
        val worker = ScheduleWorker(ledger)

        val signin = worker.decideSignin(ctx, s)
        if (signin.run && signin.taskKey != null) {
            val out = performTask(deviceId(), tokenForRequest, runSignin)
            ledger.markProcessed(signin.taskKey, out)
            record(ScheduleRunRecord(signin.taskKey, ctx.businessDate, out, nowEpochMs()))
            logs += "签到:" + out
        } else logs += "签到:" + signin.reason

        val share = worker.decideShare(ctx, s)
        if (share.run && share.taskKey != null) {
            val out = performTask(deviceId(), tokenForRequest, runShare)
            ledger.markProcessed(share.taskKey, out)
            record(ScheduleRunRecord(share.taskKey, ctx.businessDate, out, nowEpochMs()))
            logs += "分享:" + out
        } else logs += "分享:" + share.reason

        for (d in worker.decideAcReminders(ctx, s)) {
            if (!d.run) { logs += "空调:" + d.reason; continue }
            val id = d.taskKey?.split("|")?.getOrNull(1)?.substringAfter("AC_REMIND:")
            val a = s.acSchedules.firstOrNull { it.id == id }
            val status = if (a != null && notifyAc(a.id, a.time)) "已提醒" else "通知不可达"
            d.taskKey?.let { ledger.markProcessed(it, status) }
            d.taskKey?.let { record(ScheduleRunRecord(it, ctx.businessDate, status, nowEpochMs())) }
            logs += "空调:" + status
        }
        reschedule()
        return logs
    }

    private suspend fun performTask(
        dev: String?,
        token: suspend () -> LynkCoResult<String>,
        action: suspend (String, String) -> String,
    ): String {
        if (dev.isNullOrBlank()) return "缺少设备标识"
        return when (val t = token()) {
            is LynkCoResult.Err -> t.error.hint
            is LynkCoResult.Ok -> action(dev, t.value)
        }
    }
}