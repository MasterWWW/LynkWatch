package dev.lynkco.probe.worker

import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.usecase.ScheduleTime
import java.time.Instant
import java.time.ZoneId

/** 计算下一执行时刻（窗口起点=目标分钟）。纯函数，无 Android 依赖。 */
object ScheduleNext {
    data class Occurrence(val epochMs: Long, val businessDate: String, val targetMinute: Int, val label: String)

    fun nextOccurrence(
        settings: ScheduleSettings,
        accountId: String?,
        vehicleKey: String?,
        nowEpochMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        horizonDays: Int = 30,
    ): Occurrence? {
        if (accountId == null) return null
        val zdt = Instant.ofEpochMilli(nowEpochMs).atZone(zone)
        val today = zdt.toLocalDate()
        val nowMinute = zdt.hour * 60 + zdt.minute
        for (d in 0 until horizonDays) {
            val date = today.plusDays(d.toLong())
            val dateStr = date.toString()
            val candidates = ArrayList<Pair<Int, String>>()
            if (settings.signin.enabled && (!settings.signin.weekdaysOnly || ScheduleTime.inWeekday(dateStr))) {
                candidates += ScheduleTime.targetMinutes(settings.signin.time, dateStr, "signin", settings.signin.jitterMinutes) to "signin"
            }
            if (settings.share.enabled && (!settings.share.weekdaysOnly || ScheduleTime.inWeekday(dateStr))) {
                candidates += ScheduleTime.targetMinutes(settings.share.time, dateStr, "share", settings.share.jitterMinutes) to "share"
            }
            val dayOfWeek = date.dayOfWeek.value % 7
            for (a in settings.acSchedules) {
                if (!a.enabled || a.accountId != accountId || a.vehicleKey != vehicleKey) continue
                if (dayOfWeek !in a.days) continue
                val m = ScheduleTime.parseTime(a.time)?.let { it.first * 60 + it.second } ?: continue
                candidates += m to ("ac:" + a.id)
            }
            var best: Occurrence? = null
            for ((m, label) in candidates) {
                if (m < 0) continue
                val epoch = date.atStartOfDay(zone).toInstant().toEpochMilli() + m * 60_000L
                if (d == 0) {
                    when {
                        // 仍在执行窗口（目标..+20，含边界，不跨本地日期）→ 立即执行，而不是跳到次日。
                        nowMinute in m..minOf(1439, m + ScheduleTime.WINDOW_MINUTES) -> {
                            val immediate = Occurrence(nowEpochMs, dateStr, m, label)
                            if (best == null || immediate.targetMinute < best.targetMinute) best = immediate
                        }
                        // 未来目标 → 正常候选；已过窗口 → 跳过（次日）。
                        nowMinute < m -> if (best == null || epoch < best.epochMs || (epoch == best.epochMs && m < best.targetMinute)) best = Occurrence(epoch, dateStr, m, label)
                    }
                } else {
                    if (best == null || epoch < best.epochMs) best = Occurrence(epoch, dateStr, m, label)
                }
            }
            if (best != null) return best
        }
        return null
    }
}
