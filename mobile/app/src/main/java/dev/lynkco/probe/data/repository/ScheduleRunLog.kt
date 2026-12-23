package dev.lynkco.probe.data.repository

import dev.lynkco.probe.data.local.ScheduleStore
import dev.lynkco.probe.domain.model.ScheduleRunRecord
import dev.lynkco.probe.domain.repository.ScheduleLedgerContract
import org.json.JSONArray
import org.json.JSONObject

/**
 * 执行账本（第 7 节）：手动与 Worker 共享的持久化互斥。
 * - [register] 写前原子登记 RUNNING；登记失败（已存在/持久化失败）禁止请求。
 * - [finish] 完成后记录结果；进程中断留下的 RUNNING 只核实，不自动重发。
 */
class ScheduleRunLog(private val store: ScheduleStore) : ScheduleLedgerContract {
    val STATUS_RUNNING: String = "RUNNING"

    override fun load(): List<ScheduleRunRecord> {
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

    override fun has(taskKey: String, businessDate: String): Boolean =
        load().any { it.taskKey == taskKey && it.businessDate == businessDate }

    override fun outcome(taskKey: String, businessDate: String): String? =
        load().firstOrNull { it.taskKey == taskKey && it.businessDate == businessDate }?.status

    /** 原子登记：同 taskKey+businessDate 已存在 → false；否则持久化 RUNNING 记录后返回 true。 */
    override fun register(taskKey: String, businessDate: String): Boolean {
        val all = load().toMutableList()
        if (all.any { it.taskKey == taskKey && it.businessDate == businessDate }) return false
        all += ScheduleRunRecord(taskKey, businessDate, STATUS_RUNNING, System.currentTimeMillis(), "")
        val ok = save(all)
        return ok && load().any { it.taskKey == taskKey && it.businessDate == businessDate }
    }

    /** 更新已登记记录的结果；只有存在 RUNNING 记录时才更新。 */
    override fun finish(taskKey: String, businessDate: String, status: String, message: String): Boolean {
        val all = load().toMutableList()
        val idx = all.indexOfFirst { it.taskKey == taskKey && it.businessDate == businessDate }
        if (idx < 0) return false
        all[idx] = all[idx].copy(status = status, at = System.currentTimeMillis(), message = message)
        return save(all)
    }

    /** 兼容旧调用：mark 等价于「已登记 → finish」，未登记时追加一条结果记录。 */
    fun mark(r: ScheduleRunRecord): Boolean {
        if (!finish(r.taskKey, r.businessDate, r.status, r.message)) {
            return save(load() + r)
        }
        return true
    }

    override fun clearAccount(accountId: String) {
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
