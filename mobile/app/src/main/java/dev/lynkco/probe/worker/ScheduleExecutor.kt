package dev.lynkco.probe.worker

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.ScheduleRunRecord
import dev.lynkco.probe.domain.model.ScheduleSettings

/**
 * 无 Android 依赖的调度执行器：组合 ScheduleWorker（纯决策）与注入的动作。
 * - 写前原子登记（register 失败禁止请求）；进程中断留下的未决记录只核实、不自动重发。
 * - 每次写前重新核对账号、会话代际、配置版本与执行窗口。
 * - 提醒不写车；跳过/失败原因可查。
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
    private val enqueuedPlanVersion: () -> Long = { -1L },
    private val sessionEpoch: () -> Long = { 0L },
    private val register: (String, String) -> Boolean = { _, _ -> true },
    private val finish: (String, String, String, String) -> Unit = { _, _, _, _ -> },
) {
    suspend fun execute(): List<String> {
        val logs = ArrayList<String>()
        val sessionValid = restoreSession()
        val startEpoch = sessionEpoch()
        val s = loadSettings()
        if (s == null) { logs += "计划数据损坏"; reschedule(); return logs }
        if (!s.signin.enabled && !s.share.enabled && s.acSchedules.none { it.enabled }) {
            logs += "无启用计划"; reschedule(); return logs
        }
        val enqueued = enqueuedPlanVersion()
        if (enqueued >= 0 && enqueued < s.version) { logs += "旧版本任务"; reschedule(); return logs }
        val ctx = WorkerContext(accountId(), businessDate(), nowMinutes(), if (enqueued >= 0) enqueued else s.version.toLong(), sessionValid, vehicleKey())
        val worker = ScheduleWorker(ledger)

        val signin = worker.decideSignin(ctx, s)
        if (signin.run && signin.taskKey != null) {
            if (!guard(signin.taskKey, ctx.businessDate, startEpoch)) logs += "签到:已登记未完成（只核实，不重发）"
            else {
                val out = performTask(deviceId(), tokenForRequest, runSignin)
                ledger.markProcessed(signin.taskKey, out)
                finish(signin.taskKey, ctx.businessDate, out, ""); record(ScheduleRunRecord(signin.taskKey, ctx.businessDate, out, nowEpochMs()))
                logs += "签到:" + out
            }
        } else logs += "签到:" + signin.reason

        val share = worker.decideShare(ctx, s)
        if (share.run && share.taskKey != null) {
            if (!guard(share.taskKey, ctx.businessDate, startEpoch)) logs += "分享:已登记未完成（只核实，不重发）"
            else {
                val out = performTask(deviceId(), tokenForRequest, runShare)
                ledger.markProcessed(share.taskKey, out)
                finish(share.taskKey, ctx.businessDate, out, ""); record(ScheduleRunRecord(share.taskKey, ctx.businessDate, out, nowEpochMs()))
                logs += "分享:" + out
            }
        } else logs += "分享:" + share.reason

        for (d in worker.decideAcReminders(ctx, s)) {
            if (!d.run) { logs += "空调:" + d.reason; continue }
            val taskKey = d.taskKey ?: continue
            if (!guard(taskKey, ctx.businessDate, startEpoch)) { logs += "空调:已登记未完成（只核实，不重发）"; continue }
            val id = taskKey.split("|")?.getOrNull(1)?.substringAfter("AC_REMIND:")
            val a = s.acSchedules.firstOrNull { it.id == id }
            val status = if (a != null && notifyAc(a.id, a.time)) "已提醒" else "通知不可达"
            ledger.markProcessed(taskKey, status)
            finish(taskKey, ctx.businessDate, status, ""); record(ScheduleRunRecord(taskKey, ctx.businessDate, status, nowEpochMs()))
            logs += "空调:" + status
        }
        reschedule()
        return logs
    }

    /** 写前原子登记 + 会话代际复核：登记成功且代际未变才允许请求。 */
    private fun guard(taskKey: String, date: String, startEpoch: Long): Boolean =
        sessionEpoch() == startEpoch && register(taskKey, date)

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
