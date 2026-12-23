package dev.lynkco.probe.data.repository
import dev.lynkco.probe.domain.model.DailyTaskSetting
import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.repository.ScheduleRepositoryContract

import org.json.JSONArray
import org.json.JSONObject

/**
 * 计划仓库（6.8）：最多 3 条空调预约、签到/分享各一份设置。
 * 数据损坏不静默重置（报告并停用），写入失败可见且不产生部分状态。
 * 任何配置修改递增 version（供 Worker 拒绝旧任务）。
 */
class ScheduleRepository(
    private val load: () -> String?,
    private val save: (String) -> Boolean,
) : ScheduleRepositoryContract {
    override var lastError: String? = null
        private set

    override fun loadSettings(): ScheduleSettings? {
        lastError = null
        val raw = load() ?: return ScheduleSettings()
        return try { decode(raw) } catch (e: Exception) { lastError = "计划数据损坏"; null }
    }

    override fun saveSettings(s: ScheduleSettings): Boolean {
        lastError = null
        if (s.acSchedules.size > 3) { lastError = "最多 3 条空调预约"; return false }
        // 递增计划版本：任何配置修改都必须让已入队旧任务失效。
        val bumped = s.copy(version = (s.version + 1).coerceAtLeast(1))
        val ok = runCatching { save(encode(bumped)) }.getOrDefault(false)
        if (!ok) lastError = "计划保存失败"
        return ok
    }

    override fun addAc(s: ScheduleSettings, a: AcSchedule): ScheduleSettings? {
        if (s.acSchedules.size >= 3) { lastError = "最多 3 条空调预约"; return null }
        if (s.acSchedules.any { it.id == a.id }) { lastError = "重复的预约 ID"; return null }
        val next = s.copy(acSchedules = s.acSchedules + a)
        return if (saveSettings(next)) next.copy(version = next.version + 1) else null
    }

    override fun updateAc(s: ScheduleSettings, a: AcSchedule): ScheduleSettings? {
        if (s.acSchedules.none { it.id == a.id }) { lastError = "预约不存在"; return null }
        val next = s.copy(acSchedules = s.acSchedules.map { if (it.id == a.id) a else it })
        return if (saveSettings(next)) next.copy(version = next.version + 1) else null
    }

    override fun deleteAc(s: ScheduleSettings, id: String): ScheduleSettings? {
        val next = s.copy(acSchedules = s.acSchedules.filterNot { it.id == id })
        return if (saveSettings(next)) next.copy(version = next.version + 1) else null
    }

    override fun setEnabled(s: ScheduleSettings, id: String, enabled: Boolean): ScheduleSettings? =
        s.acSchedules.firstOrNull { it.id == id }?.let { updateAc(s, it.copy(enabled = enabled)) }

    private fun encode(s: ScheduleSettings): String = JSONObject()
        .put("version", s.version)
        .put("signin", JSONObject().put("enabled", s.signin.enabled).put("time", s.signin.time)
            .put("weekdaysOnly", s.signin.weekdaysOnly).put("jitterMinutes", s.signin.jitterMinutes))
        .put("share", JSONObject().put("enabled", s.share.enabled).put("time", s.share.time)
            .put("weekdaysOnly", s.share.weekdaysOnly).put("jitterMinutes", s.share.jitterMinutes))
        .put("acSchedules", JSONArray().apply { s.acSchedules.forEach { a ->
            put(JSONObject().put("id", a.id).put("accountId", a.accountId).put("vehicleKey", a.vehicleKey)
                .put("enabled", a.enabled).put("days", JSONArray(a.days.sorted()))
                .put("time", a.time).put("temperatureC", a.temperatureC)
                .put("seatHeatLevel", a.seatHeatLevel).put("wheelHeatLevel", a.wheelHeatLevel))
        } }).toString()

    private fun decode(raw: String): ScheduleSettings {
        val o = JSONObject(raw)
        fun daily(k: String, defTime: String, defJitter: Int): DailyTaskSetting {
            val d = o.optJSONObject(k) ?: return DailyTaskSetting(time = defTime, jitterMinutes = defJitter)
            return DailyTaskSetting(d.optBoolean("enabled", false), d.optString("time", defTime),
                d.optBoolean("weekdaysOnly", false), d.optInt("jitterMinutes", defJitter))
        }
        val arr = o.optJSONArray("acSchedules") ?: JSONArray()
        val list = ArrayList<AcSchedule>()
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val days = HashSet<Int>()
            val da = a.optJSONArray("days") ?: JSONArray()
            for (j in 0 until da.length()) days += da.getInt(j)
            list += AcSchedule(a.getString("id"), a.optString("accountId"), a.optString("vehicleKey"),
                a.optBoolean("enabled", true), if (days.isEmpty()) setOf(1,2,3,4,5) else days,
                a.optString("time", "07:45"), a.optDouble("temperatureC", 24.0),
                a.optInt("seatHeatLevel", 0), a.optInt("wheelHeatLevel", 0))
        }
        return ScheduleSettings(o.optInt("version", 1), daily("signin", "08:30", 30), daily("share", "12:00", 60), list)
    }
}
