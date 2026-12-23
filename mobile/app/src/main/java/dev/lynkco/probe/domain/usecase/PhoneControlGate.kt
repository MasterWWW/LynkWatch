package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.domain.model.FindMode
import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.model.PhoneControlKind
import dev.lynkco.probe.domain.model.SeatSide
import dev.lynkco.probe.domain.model.WindowTarget

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class PhoneControlState { PENDING_CONFIRM, CONFIRMED, SENT, ACCEPTED, EXECUTED, FAILED, UNKNOWN, CANCELLED }

data class PhoneControlRecord(
    val id: String,
    val accountId: String,
    val vehicleKey: String,
    val sessionVersion: Long,
    val authEpoch: Long,
    val intent: PhoneControlIntent,
    val createdAt: Long,
    val expiresAt: Long,
    var state: PhoneControlState = PhoneControlState.PENDING_CONFIRM,
    /** 逐次确认消费次数（一个本地编号只消费一次）。 */
    var confirmCount: Int = 0,
    /** 逻辑下发次数（首发+唯一 busy 重试共用，最多 1 次逻辑下发）。 */
    var logicalDispatchCount: Int = 0,
    /** 实际 HTTP 写请求次数（最多 2 次：首发 + 唯一 busy 重试）。 */
    var httpWriteCount: Int = 0,
    /** 服务端受理次数。 */
    var acceptedCount: Int = 0,
    /** 可核验的执行结果次数。 */
    var resultCount: Int = 0,
    /** 受理编号（sessionId 优先，其次 requestId）；无编号禁止轮询。 */
    var receiptId: String? = null,
)

sealed interface PhoneGateOutcome {
    data class Ok(val record: PhoneControlRecord) : PhoneGateOutcome
    data class Reject(val code: String) : PhoneGateOutcome
}

/**
 * 手机车控闸门（第 6.5.1 节）：默认 CONTROL_DISABLED。
 * 确认绑定账号+车辆+会话版本+授权代际+全部参数+一次性编号+有效期；
 * 取消/过期/参数变化/切车/换号/断连/紧急关闭/重启均失效；同车同刻只允许一条在途。
 * 确认与停用串行；成功确认不代表已发送/已受理/已执行（各环节分别计数）。
 */
class PhoneControlGate(
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = 120_000L,
    private val newId: () -> String = { "p" + UUID.randomUUID().toString().take(9) },
) {
    private val records = linkedMapOf<String, PhoneControlRecord>()
    private val consumed = mutableSetOf<String>()
    private var account: String? = null
    private var vehicle: String? = null
    private var connected = true
    private var contextVersion = 0L

    var enabled: Boolean = false
        private set
    var readOnly: Boolean = true
        private set

    fun enableForSimulation() { enabled = true; readOnly = false }
    fun emergencyDisable() { enabled = false; readOnly = true; cancelAllPending() }

    private fun cancelAllPending() { records.values.forEach { if (it.state == PhoneControlState.PENDING_CONFIRM) it.state = PhoneControlState.CANCELLED } }

    fun setContext(accountId: String?, vehicleKey: String?, sessionVersion: Long = 0, authEpoch: Long = 0) {
        if (accountId != account || vehicleKey != vehicle) {
            cancelAllPending(); contextVersion++
        }
        account = accountId; vehicle = vehicleKey
    }
    fun setConnected(value: Boolean) { connected = value; if (!value) cancelAllPending() }
    fun contextVersion(): Long = contextVersion

    fun state(id: String): PhoneControlState? = records[id]?.state
    fun record(id: String): PhoneControlRecord? = records[id]
    fun totalHttpWrites(): Int = records.values.sumOf { it.httpWriteCount }
    fun totalLogicalDispatches(): Int = records.values.sumOf { it.logicalDispatchCount }
    fun totalConfirms(): Int = records.values.sumOf { it.confirmCount }
    fun totalAccepted(): Int = records.values.sumOf { it.acceptedCount }
    fun totalResults(): Int = records.values.sumOf { it.resultCount }

    private fun inFlight(vehicleKey: String): Boolean = records.values.any {
        it.vehicleKey == vehicleKey && it.state in setOf(PhoneControlState.PENDING_CONFIRM, PhoneControlState.CONFIRMED,
            PhoneControlState.SENT, PhoneControlState.ACCEPTED, PhoneControlState.UNKNOWN)
    }

    fun request(intent: PhoneControlIntent, accountId: String, vehicleKey: String, sessionVersion: Long, authEpoch: Long): PhoneGateOutcome {
        if (!enabled || readOnly) return PhoneGateOutcome.Reject("CONTROL_DISABLED")
        if (!connected) return PhoneGateOutcome.Reject("DISCONNECTED")
        if (account != accountId || vehicle != vehicleKey) return PhoneGateOutcome.Reject("CONTEXT_CHANGED")
        if (inFlight(vehicleKey)) return PhoneGateOutcome.Reject("IN_FLIGHT")
        val now = clock()
        val r = PhoneControlRecord(newId(), accountId, vehicleKey, sessionVersion, authEpoch, intent, now, now + ttlMs)
        records[r.id] = r
        return PhoneGateOutcome.Ok(r)
    }

    /** 逐次确认：绑定全部参数与当前上下文；一次性；过期/重放/失效拒绝。成功只计确认与逻辑下发，不发送 HTTP。 */
    fun confirm(id: String, intent: PhoneControlIntent, accountId: String, vehicleKey: String,
                sessionVersion: Long, authEpoch: Long): PhoneGateOutcome {
        val rec = records[id] ?: return PhoneGateOutcome.Reject("NO_PENDING")
        if (!enabled || readOnly) return PhoneGateOutcome.Reject("CONTROL_DISABLED")
        if (rec.state != PhoneControlState.PENDING_CONFIRM) return PhoneGateOutcome.Reject("NOT_PENDING")
        if (rec.accountId != accountId || rec.vehicleKey != vehicleKey || rec.sessionVersion != sessionVersion || rec.authEpoch != authEpoch) return PhoneGateOutcome.Reject("CONTEXT_CHANGED")
        if (rec.intent != intent) return PhoneGateOutcome.Reject("BINDING_MISMATCH")
        if (!connected) return PhoneGateOutcome.Reject("DISCONNECTED")
        if (clock() > rec.expiresAt) { rec.state = PhoneControlState.CANCELLED; return PhoneGateOutcome.Reject("EXPIRED") }
        if (!consumed.add(id)) return PhoneGateOutcome.Reject("REPLAY")
        rec.state = PhoneControlState.CONFIRMED
        rec.confirmCount += 1
        rec.logicalDispatchCount += 1
        return PhoneGateOutcome.Ok(rec)
    }

    /** 实际 HTTP 写请求前调用；只有 CONFIRMED 状态可进入 SENT（并计一次 HTTP 写）。 */
    fun markHttpWrite(id: String): Boolean {
        val r = records[id] ?: return false
        if (r.state != PhoneControlState.CONFIRMED) return false
        r.httpWriteCount += 1
        r.state = PhoneControlState.SENT
        return true
    }

    /** 唯一 busy 重试前：把 SENT 退回 CONFIRMED 以便再次 markHttpWrite（不新增逻辑下发）。 */
    fun revertForBusyRetry(id: String): Boolean {
        val r = records[id] ?: return false
        if (r.state != PhoneControlState.SENT) return false
        r.state = PhoneControlState.CONFIRMED
        return true
    }

    fun cancel(id: String): Boolean {
        val rec = records[id] ?: return false
        if (rec.state != PhoneControlState.PENDING_CONFIRM) return false
        rec.state = PhoneControlState.CANCELLED
        return true
    }

    /** 受理：关联受理编号（sessionId 优先 requestId）；无编号调用方不得轮询。 */
    fun onAccepted(id: String, receiptId: String?): Boolean {
        val r = records[id] ?: return false
        if (r.state != PhoneControlState.SENT) return false
        r.state = PhoneControlState.ACCEPTED
        r.receiptId = receiptId
        r.acceptedCount += 1
        return true
    }

    fun onFinal(id: String, success: Boolean): Boolean {
        val r = records[id] ?: return false
        if (r.state != PhoneControlState.ACCEPTED && r.state != PhoneControlState.UNKNOWN) return false
        r.state = if (success) PhoneControlState.EXECUTED else PhoneControlState.FAILED
        r.resultCount += 1
        return true
    }

    fun onUnknown(id: String): Boolean {
        val r = records[id] ?: return false
        if (r.state == PhoneControlState.SENT || r.state == PhoneControlState.ACCEPTED) { r.state = PhoneControlState.UNKNOWN; return true }
        return false
    }

    /** 派发前取 token 失败：确认已消费但未发生任何 HTTP 写，把确认撤销为 CANCELLED。 */
    fun cancelAfterDispatchFailure(id: String): Boolean {
        val r = records[id] ?: return false
        if (r.state != PhoneControlState.CONFIRMED) return false
        r.state = PhoneControlState.CANCELLED
        return true
    }

    /** 安全验证/车辆拒绝/网关明确失败/busy 用尽：确定失败（D5 手动操作），不发结果计数（无执行结果）。 */
    fun markFailed(id: String): Boolean {
        val r = records[id] ?: return false
        if (r.state !in setOf(PhoneControlState.CONFIRMED, PhoneControlState.SENT, PhoneControlState.ACCEPTED, PhoneControlState.UNKNOWN)) return false
        r.state = PhoneControlState.FAILED
        return true
    }

    fun exportState(): String {
        val arr = JSONArray()
        for (r in records.values) arr.put(JSONObject()
            .put("id", r.id).put("accountId", r.accountId).put("vehicleKey", r.vehicleKey)
            .put("sessionVersion", r.sessionVersion).put("authEpoch", r.authEpoch).put("state", r.state.name)
            .put("kind", r.intent.kind.name)
            .put("temperatureC", r.intent.temperatureC ?: JSONObject.NULL)
            .put("level", r.intent.level ?: JSONObject.NULL)
            .put("seat", r.intent.seat?.code ?: JSONObject.NULL)
            .put("window", r.intent.window?.code ?: JSONObject.NULL)
            .put("find", r.intent.find?.code ?: JSONObject.NULL)
            .put("createdAt", r.createdAt).put("expiresAt", r.expiresAt)
            .put("confirm", r.confirmCount).put("logical", r.logicalDispatchCount).put("http", r.httpWriteCount)
            .put("accepted", r.acceptedCount).put("result", r.resultCount).put("receiptId", r.receiptId ?: JSONObject.NULL))
        return JSONObject().put("records", arr).put("consumed", JSONArray(consumed.toList())).toString()
    }

    /** 重启：默认关闭只读，待确认取消；不恢复发送权限。已发未决 → UNKNOWN，只核对结果不重发。 */
    fun importState(json: String) {
        records.clear(); consumed.clear()
        val root = JSONObject(json)
        val a = root.optJSONArray("records") ?: JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val intent = PhoneControlIntent(
                kind = runCatching { PhoneControlKind.valueOf(o.optString("kind")) }.getOrDefault(PhoneControlKind.AC_OFF),
                temperatureC = if (o.isNull("temperatureC")) null else o.optDouble("temperatureC"),
                level = if (o.isNull("level")) null else o.optInt("level"),
                seat = if (o.isNull("seat")) null else SeatSide.entries.firstOrNull { it.code == o.optInt("seat") },
                window = if (o.isNull("window")) null else WindowTarget.entries.firstOrNull { it.code == o.optInt("window") },
                find = if (o.isNull("find")) null else FindMode.entries.firstOrNull { it.code == o.optInt("find") },
            )
            var state = runCatching { PhoneControlState.valueOf(o.optString("state")) }.getOrDefault(PhoneControlState.CANCELLED)
            if (state == PhoneControlState.PENDING_CONFIRM) state = PhoneControlState.CANCELLED
            if (state == PhoneControlState.SENT || state == PhoneControlState.CONFIRMED) state = PhoneControlState.UNKNOWN
            val r = PhoneControlRecord(o.optString("id"), o.optString("accountId"), o.optString("vehicleKey"),
                o.optLong("sessionVersion"), o.optLong("authEpoch"), intent, o.optLong("createdAt"), o.optLong("expiresAt"),
                state, o.optInt("confirm"), o.optInt("logical"), o.optInt("http"), o.optInt("accepted"), o.optInt("result"),
                if (o.isNull("receiptId")) null else o.optString("receiptId"))
            records[r.id] = r
        }
        enabled = false; readOnly = true
        val c = root.optJSONArray("consumed") ?: JSONArray()
        for (i in 0 until c.length()) consumed.add(c.optString(i))
    }
}
