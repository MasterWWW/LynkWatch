package dev.lynkco.probe.data.repository

import dev.lynkco.probe.data.local.ScheduleStore
import dev.lynkco.probe.domain.model.ScheduleRunRecord
import org.json.JSONArray
import org.json.JSONObject

/** 执行摘要（7）：按 taskKey + businessDate 持久登记，供 Worker 去重与页面展示历史。 */
class ScheduleRunLog(private val store: ScheduleStore) {
    fun load(): List<ScheduleRunRecord> {
        val raw = store.loadRunsRaw() ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ScheduleRunRecord(
                    o.optString("taskKey"),
                    o.optString("businessDate"),
                    o.optString("status"),
                    o.optLong("at", 0L),
                    o.optString("message"),
                )
            }
        } catch (e: Exception) { emptyList() }
    }

    fun mark(r: ScheduleRunRecord): Boolean = save(load() + r)

    fun has(taskKey: String, businessDate: String): Boolean =
        load().any { it.taskKey == taskKey && it.businessDate == businessDate }

    fun outcome(taskKey: String, businessDate: String): String? =
        load().firstOrNull { it.taskKey == taskKey && it.businessDate == businessDate }?.status

    fun clearAccount(accountId: String) {
        save(load().filterNot { it.taskKey.startsWith(accountId + "|") })
    }

    fun clear() { store.saveRunsRaw("[]") }

    private fun save(all: List<ScheduleRunRecord>): Boolean {
        val arr = JSONArray()
        all.forEach { r ->
            arr.put(JSONObject().put("taskKey", r.taskKey).put("businessDate", r.businessDate)
                .put("status", r.status).put("at", r.at).put("message", r.message))
        }
        return store.saveRunsRaw(arr.toString())
    }
}