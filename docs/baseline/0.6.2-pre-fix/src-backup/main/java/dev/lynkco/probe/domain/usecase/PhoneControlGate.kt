package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.data.remote.usp.PhoneControlIntent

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
    var logicalDispatchCount: Int = 0,
    var httpWriteCount: Int = 0,
)

sealed interface PhoneGateOutcome {
    data class Ok(val record: PhoneControlRecord) : PhoneGateOutcome
    data class Reject(val code: String) : PhoneGateOutcome
}

/**
 * 手机车控闸门（第 6.5.1 节）：默认 CONTROL_DISABLED。
 * 确认绑定账号+车辆+会话版本+授权代际+全部参数+一次性编号+有效期；
 * 取消/过期/参数变化/切车/换号/断连/紧急关闭/重启均失效；同车同刻只允许一条在途。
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

    fun state(id: String): PhoneControlState? = records[id]?.state
    fun record(id: String): PhoneControlRecord? = records[id]
    fun totalHttpWrites(): Int = records.values.sumOf { it.httpWriteCount }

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

    /** 逐次确认：绑定全部参数与当前上下文；一次性；过期/重放/失效拒绝。成功才计 1 次 HTTP 写。 */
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
        rec.logicalDispatchCount += 1
        rec.httpWriteCount += 1
        return PhoneGateOutcome.Ok(rec)
    }

    fun cancel(id: String): Boolean {
        val rec = records[id] ?: return false
        if (rec.state != PhoneControlState.PENDING_CONFIRM) return false
        rec.state = PhoneControlState.CANCELLED
        return true
    }

    fun markSent(id: String): Boolean { val r = records[id] ?: return false; if (r.state != PhoneControlState.CONFIRMED) return false; r.state = PhoneControlState.SENT; return true }
    fun onAccepted(id: String, receiptId: String?): Boolean { val r = records[id] ?: return false; if (r.state != PhoneControlState.SENT) return false; r.state = PhoneControlState.ACCEPTED; return true }
    fun onFinal(id: String, success: Boolean): Boolean { val r = records[id] ?: return false; if (r.state != PhoneControlState.ACCEPTED && r.state != PhoneControlState.UNKNOWN) return false; r.state = if (success) PhoneControlState.EXECUTED else PhoneControlState.FAILED; return true }
    fun onUnknown(id: String): Boolean { val r = records[id] ?: return false; if (r.state == PhoneControlState.SENT || r.state == PhoneControlState.ACCEPTED) { r.state = PhoneControlState.UNKNOWN; return true }; return false }

    fun exportState(): String {
        val arr = JSONArray()
        for (r in records.values) arr.put(JSONObject().put("id", r.id).put("accountId", r.accountId).put("vehicleKey", r.vehicleKey)
            .put("sessionVersion", r.sessionVersion).put("authEpoch", r.authEpoch).put("state", r.state.name)
            .put("createdAt", r.createdAt).put("expiresAt", r.expiresAt).put("logical", r.logicalDispatchCount).put("http", r.httpWriteCount))
        return JSONObject().put("records", arr).put("consumed", JSONArray(consumed.toList())).toString()
    }

    /** 重启：默认关闭只读，待确认取消；不恢复发送权限。 */
    fun importState(json: String) {
        records.clear(); consumed.clear()
        val root = JSONObject(json)
        val a = root.optJSONArray("records") ?: JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val r = PhoneControlRecord(o.optString("id"), o.optString("accountId"), o.optString("vehicleKey"),
                o.optLong("sessionVersion"), o.optLong("authEpoch"),
                PhoneControlIntent(dev.lynkco.probe.data.remote.usp.PhoneControlKind.AC_OFF), o.optLong("createdAt"), o.optLong("expiresAt"),
                PhoneControlState.valueOf(o.optString("state")), o.optInt("logical"), o.optInt("http"))
            if (r.state == PhoneControlState.PENDING_CONFIRM) r.state = PhoneControlState.CANCELLED
            records[r.id] = r
        }
        enabled = false; readOnly = true
    }
}
