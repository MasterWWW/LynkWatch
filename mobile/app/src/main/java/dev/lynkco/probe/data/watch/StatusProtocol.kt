package dev.lynkco.probe.data.watch


import org.json.JSONArray
import org.json.JSONObject

/**
 * P3 v1 只读状态协议（手机与手表共用约定，样例见 docs/vivo-watch/P3-protocol.md）。
 * 所有判定纯 Kotlin，可离线测。限制：版本=1、类型白名单、id 1..32 安全字符、总长 4096、嵌套深度 <=4。
 */
object StatusProtocol {
    const val VERSION = 1
    const val MAX_BYTES = 4096
    const val MAX_DEPTH = 4
    private val ID = Regex("[A-Za-z0-9_-]{1,32}")

    sealed interface Inbound {
        data class Get(val id: String, val ctx: String?) : Inbound
        data class Bad(val id: String?, val code: String) : Inbound
    }

    private fun depth(node: Any?, d: Int): Int {
        if (d > MAX_DEPTH) return d
        if (node is JSONObject) {
            var m = d
            for (k in node.keys()) { m = maxOf(m, depth(node.opt(k), d + 1)); if (m > MAX_DEPTH) return m }
            return m
        }
        if (node is JSONArray) {
            var m = d
            for (i in 0 until node.length()) m = maxOf(m, depth(node.opt(i), d + 1))
            return m
        }
        return d
    }

    /** 解包 SDK 包装：JSON 对象或 JSON 字符串，最多 4 层。返回最内层对象。 */
    private fun unwrap(raw: String?): JSONObject? {
        if (raw == null) return null
        var text = raw.trim()
        if (text.isEmpty() || text.length > MAX_BYTES) return null
        var obj: JSONObject? = null
        repeat(4) {
            val parsed = runCatching { JSONObject(text) }.getOrNull() ?: return null
            if (parsed.has("type")) return parsed
            obj = parsed
            val next = parsed.opt("msg") ?: parsed.opt("data") ?: parsed.opt("result") ?: return null
            text = if (next is JSONObject) next.toString() else next.toString()
        }
        return obj
    }

    /**
     * 解析入站消息。null = 不是 STATUS 协议（例如 PING/PONG，交给原处理）。
     * 非法 STATUS 请求返回 Bad（id 可空），调用方回 ERROR。
     */
    fun parseInbound(raw: String?): Inbound? {
        if (raw == null) return null
        if (raw.length > MAX_BYTES) return Inbound.Bad(null, "TOO_LARGE")
        val obj = unwrap(raw) ?: return null
        val type = obj.optString("type")
        if (type.isEmpty()) return Inbound.Bad(null, "NO_TYPE")
        if (type != "STATUS_GET") {
            return if (type.startsWith("STATUS_") || type == "ERROR") Inbound.Bad(obj.optString("id").takeIf { ID.matches(it) }, "TYPE") else null
        }
        if (depth(obj, 0) > MAX_DEPTH) return Inbound.Bad(null, "TOO_DEEP")
        if (obj.optInt("v", -1) != VERSION) return Inbound.Bad(obj.optString("id").takeIf { ID.matches(it) }, "VERSION")
        val id = obj.optString("id")
        if (!ID.matches(id)) return Inbound.Bad(id, "ID")
        val ctx = obj.optString("ctx").takeIf { it.isNotEmpty() && it.length <= 64 }
        if (obj.has("ctx") && obj.isNull("ctx").not() && ctx == null) return Inbound.Bad(id, "CTX")
        return Inbound.Get(id, ctx)
    }

    fun statusResult(
        id: String,
        ctx: String?,
        source: String,
        sampledAt: Long?,
        queriedAt: Long,
        batteryPct: Int?,
        rangeKm: Int?,
        rangeKind: String?,
        reason: String? = null,
    ): String {
        val o = JSONObject()
            .put("v", VERSION).put("type", "STATUS_RESULT").put("id", id)
            .put("ctx", ctx ?: JSONObject.NULL)
            .put("source", source)
            .put("sampledAt", sampledAt ?: JSONObject.NULL)
            .put("queriedAt", queriedAt)
            .put("batteryPct", batteryPct ?: JSONObject.NULL)
            .put("rangeKm", rangeKm ?: JSONObject.NULL)
            .put("rangeKind", rangeKind ?: JSONObject.NULL)
        if (reason != null) o.put("reason", reason)
        return o.toString()
    }

    /** C05：手机 → 表端的主动失效通知（退出/换车/授权撤销）。表端收到后丢 ctx 并等待重新同步。 */
    fun invalidate(reason: String): String =
        JSONObject().put("v", VERSION).put("type", "STATUS_INVALIDATE").put("reason", reason).toString()

    fun error(id: String?, stage: String, code: String): String =
        JSONObject().put("v", VERSION).put("type", "ERROR").put("id", id ?: "").put("stage", stage).put("code", code).toString()

    /** 每请求唯一的业务 id（8 位数字，沿用 PING 编号风格）。 */
    fun newId(seed: Long = System.currentTimeMillis()): String {
        val seq = (seqCounter.incrementAndGet() % 97).toInt()
        return ((seed % 90_000_000L) + 10_000_000L + seq).toString().take(8).padStart(8, '0')
    }

    private val seqCounter = java.util.concurrent.atomic.AtomicInteger(0)
}