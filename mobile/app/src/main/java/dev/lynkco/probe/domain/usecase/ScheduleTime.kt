package dev.lynkco.probe.domain.usecase

enum class DueState { NOT_DUE, EXECUTABLE, MISSED, SKIPPED }

object ScheduleTime {
    const val WINDOW_MINUTES = 20

    fun parseTime(s: String): Pair<Int, Int>? {
        val m = Regex("""^(\d{1,2}):(\d{2})$""").matchEntire(s.trim()) ?: return null
        val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
        if (h !in 0..23 || mi !in 0..59) return null
        return h to mi
    }

    /** 与 trigger.js dailyOffset 相同的哈希：同日期同键固定偏移。 */
    fun dailyOffset(dateStr: String, key: String, jitter: Int): Int {
        val j = if (jitter < 0) 0 else jitter
        if (j <= 0) return 0
        val str = dateStr + "|" + key
        var h = 7L
        for (ch in str) h = (h * 131 + ch.code) % 2147483647L
        return (h % (j + 1)).toInt()
    }

    fun targetMinutes(baseTime: String, dateStr: String, key: String, jitter: Int): Int {
        val t = parseTime(baseTime) ?: return -1
        val m = t.first * 60 + t.second + dailyOffset(dateStr, key, jitter)
        return if (m >= 1440) m % 1440 else m
    }

    fun fmtMinutes(m: Int): String = String.format("%02d:%02d", (m / 60) % 24, m % 60)

    /** 窗口目标分钟至其后 20 分钟（含边界），不跨本地日期。 */
    fun state(nowMinutes: Int, targetMinutes: Int): DueState {
        if (targetMinutes < 0) return DueState.SKIPPED
        val end = minOf(1439, targetMinutes + WINDOW_MINUTES)
        return when {
            nowMinutes < targetMinutes -> DueState.NOT_DUE
            nowMinutes <= end -> DueState.EXECUTABLE
            else -> DueState.MISSED
        }
    }

    fun inWeekday(dateIso: String): Boolean {
        // 0=Sunday ... 6=Saturday, 使用 java.time（本地日期）
        val d = java.time.LocalDate.parse(dateIso)
        return d.dayOfWeek.value in 1..5
    }

    /** 每天固定偏移的时间；返回当天或次日（跨午夜回绕按原版当日回绕处理）。 */
    fun displayTime(baseTime: String, dateStr: String, key: String, jitter: Int): String =
        fmtMinutes(targetMinutes(baseTime, dateStr, key, jitter))
}
