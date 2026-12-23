package dev.lynkco.probe.worker
import dev.lynkco.probe.domain.usecase.DueState
import dev.lynkco.probe.domain.usecase.ScheduleTime
import dev.lynkco.probe.domain.model.ScheduleSettings


data class WorkerContext(
    val accountId: String?,
    val businessDate: String,
    val nowMinutes: Int,
    val planVersion: Long,
    val sessionValid: Boolean,
    val currentVehicleKey: String? = null,
)

data class WorkerDecision(val action: String, val run: Boolean, val reason: String, val taskKey: String? = null)

/** 每周期最多处理一次的内存账本（由调用方从持久账本预热）。 */
class WorkerLedger {
    private val processed = HashMap<String, String>()
    private val versionByTask = HashMap<String, Long>()
    fun key(account: String, task: String, date: String) = account + "|" + task + "|" + date
    fun alreadyProcessed(k: String) = processed.containsKey(k)
    fun markProcessed(k: String, outcome: String) { processed[k] = outcome }
    fun outcome(k: String) = processed[k]
    fun recordVersion(k: String, v: Long) { versionByTask[k] = v }
    fun acceptsVersion(k: String, v: Long): Boolean = (versionByTask[k] ?: v) <= v
    fun clearAccount(account: String) { processed.keys.removeIf { it.startsWith(account + "|") } }
}

/**
 * 定时计划执行规则（6.8）：读最新开关/账号/计划版本/日期/时间；窗口 目标分钟..+20；
 * 去重 = 账号 + 任务类型(+稳定 ID) + 业务日期；旧版本任务拒绝；无界面冷启动可执行。
 * 空调到期只发「提醒」，不持有 VIN、不写车。
 */
class ScheduleWorker(private val ledger: WorkerLedger) {
    fun decideSignin(ctx: WorkerContext, settings: ScheduleSettings): WorkerDecision {
        val s = settings.signin
        if (!s.enabled) return WorkerDecision("SIGNIN", false, "已关闭")
        if (ctx.planVersion < settings.version) return WorkerDecision("SIGNIN", false, "旧版本任务")
        if (ctx.accountId == null || !ctx.sessionValid) return WorkerDecision("SIGNIN", false, "会话无效")
        if (s.weekdaysOnly && !ScheduleTime.inWeekday(ctx.businessDate)) return WorkerDecision("SIGNIN", false, "仅工作日")
        val target = ScheduleTime.targetMinutes(s.time, ctx.businessDate, "signin", s.jitterMinutes)
        return windowDecision(ctx, target, ctx.accountId, "SIGNIN")
    }

    fun decideShare(ctx: WorkerContext, settings: ScheduleSettings): WorkerDecision {
        val s = settings.share
        if (!s.enabled) return WorkerDecision("SHARE", false, "已关闭")
        if (ctx.planVersion < settings.version) return WorkerDecision("SHARE", false, "旧版本任务")
        if (ctx.accountId == null || !ctx.sessionValid) return WorkerDecision("SHARE", false, "会话无效")
        val target = ScheduleTime.targetMinutes(s.time, ctx.businessDate, "share", s.jitterMinutes)
        return windowDecision(ctx, target, ctx.accountId, "SHARE")
    }

    private fun windowDecision(ctx: WorkerContext, target: Int, account: String, task: String): WorkerDecision {
        val k = ledger.key(account, task, ctx.businessDate)
        if (ledger.alreadyProcessed(k)) return WorkerDecision(task, false, "本周期已处理")
        return when (ScheduleTime.state(ctx.nowMinutes, target)) {
            DueState.NOT_DUE -> WorkerDecision(task, false, "未到时间")
            DueState.MISSED -> WorkerDecision(task, false, "错过")
            DueState.EXECUTABLE -> WorkerDecision(task, true, "到点", k)
            DueState.SKIPPED -> WorkerDecision(task, false, "时间无效")
        }
    }

    fun decideAcReminders(ctx: WorkerContext, settings: ScheduleSettings): List<WorkerDecision> {
        val out = ArrayList<WorkerDecision>()
        if (ctx.planVersion < settings.version) return listOf(WorkerDecision("AC_REMIND", false, "旧版本任务"))
        for (a in settings.acSchedules) {
            if (!a.enabled) continue
            if (ctx.accountId != a.accountId) continue
            if (ctx.currentVehicleKey != a.vehicleKey) { out += WorkerDecision("AC_REMIND", false, "切车后停用旧车预约", a.id); continue }
            if (!ctx.sessionValid) { out += WorkerDecision("AC_REMIND", false, "会话无效", a.id); continue }
            val d = java.time.LocalDate.parse(ctx.businessDate).dayOfWeek.value % 7
            if (d !in a.days) continue
            val target = ScheduleTime.parseTime(a.time)?.let { it.first * 60 + it.second } ?: continue
            val k = ledger.key(ctx.accountId, "AC_REMIND:" + a.id, ctx.businessDate)
            if (ledger.alreadyProcessed(k)) continue
            if (ScheduleTime.state(ctx.nowMinutes, target) == DueState.EXECUTABLE) {
                out += WorkerDecision("AC_REMIND", true, "到期提醒（不写车）", k)
            }
        }
        return out
    }
}
