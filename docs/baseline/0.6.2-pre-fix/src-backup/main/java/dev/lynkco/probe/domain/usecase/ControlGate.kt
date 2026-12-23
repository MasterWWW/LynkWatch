package dev.lynkco.probe.domain.usecase


import org.json.JSONArray
import org.json.JSONObject

/** P4 控制行动白名单（表端只能提交这些意图名称）。 */
enum class ControlAction { LOCK, UNLOCK, CLIMATE_ON, CLIMATE_OFF, SET_TEMP, FIND_CAR, HORN_LIGHT }

data class ControlIntent(val action: ControlAction, val temperatureC: Double? = null)

data class ControlRequest(
    val id: String,
    val accountId: String,
    val vehicleKey: String,
    val action: ControlAction,
    val temperatureC: Double?,
    val createdAt: Long,
    val expiresAt: Long,
)

sealed interface ControlOutcome {
    data class Ok(val request: ControlRequest?) : ControlOutcome
    data class Reject(val code: String) : ControlOutcome
}

enum class ControlState { IDLE, PENDING_CONFIRM, DISPATCHED, ACCEPTED, EXECUTED, FAILED, UNKNOWN, CANCELLED, REJECTED }

/**
 * P4-2/P4-3 控制闸门（默认关闭，纯离线状态机）。
 * - 默认 enabled=false / readOnly=true：任何意图直接 Reject("CONTROL_DISABLED")，不下发。
 * - 确认绑定 账号+车辆+动作+参数+一次性编号；越界、过期、重放、取消、切车、断连全部拒绝。
 * - 每次授权至多下发一次；超时或重启先查结果（state -> UNKNOWN），不自动重发。
 * - 只有可核验的最终反馈才能进入 EXECUTED。
 *
 * B07：逐单账本。每条请求按 id 单独保存状态，新的意图不会覆盖上一条命令的状态/回执
 * （[onAccepted] 等按 id 查找）。未决的 PENDING_CONFIRM 存在时拒绝提交新意图。
 * [exportState]/[importState] 可把账本序列化到新实例，模拟「进程重启后查回结果」。
 */
class ControlGate(
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = 120_000L,
    private val newId: () -> String = { "c" + java.util.UUID.randomUUID().toString().take(9) },
) {
    private data class Record(val request: ControlRequest, var state: ControlState, var dispatchCount: Int = 0)

    private val records = LinkedHashMap<String, Record>()
    private var lastIdValue: String? = null
    private val consumed = mutableSetOf<String>()

    var enabled: Boolean = false
        private set
    var readOnly: Boolean = true
        private set
    private var contextAccount: String? = null
    private var contextVehicle: String? = null
    private var connected: Boolean = true

    /** 最近一次被操作的请求状态（旧测试按此断言）。 */
    val state: ControlState get() = lastIdValue?.let { records[it]?.state } ?: ControlState.IDLE
    val lastId: String? get() = lastIdValue
    val dispatchCount: Int get() = records.values.sumOf { it.dispatchCount }

    private fun pending(): Record? = records.values.firstOrNull { it.state == ControlState.PENDING_CONFIRM }

    fun enableControl() { enabled = true; readOnly = false }

    fun emergencyDisable() {
        enabled = false
        readOnly = true
        for (r in records.values) if (r.state == ControlState.PENDING_CONFIRM) r.state = ControlState.CANCELLED
    }

    fun setContext(accountId: String?, vehicleKey: String?) {
        if (accountId != contextAccount || vehicleKey != contextVehicle) {
            for (r in records.values) if (r.state == ControlState.PENDING_CONFIRM) r.state = ControlState.CANCELLED
            contextAccount = accountId
            contextVehicle = vehicleKey
        }
    }

    fun setConnected(value: Boolean) {
        connected = value
        if (!value) for (r in records.values) if (r.state == ControlState.PENDING_CONFIRM) r.state = ControlState.CANCELLED
    }

    fun request(intent: ControlIntent): ControlOutcome {
        if (!enabled || readOnly) return ControlOutcome.Reject("CONTROL_DISABLED")
        if (!connected) return ControlOutcome.Reject("DISCONNECTED")
        val account = contextAccount ?: return ControlOutcome.Reject("NO_ACCOUNT")
        val vehicle = contextVehicle ?: return ControlOutcome.Reject("NO_VEHICLE")
        validate(intent)?.let { return ControlOutcome.Reject(it) }
        // B07：未决的确认请求不能被新意图覆盖。
        if (pending() != null) return ControlOutcome.Reject("PENDING_CONFIRM_EXISTS")
        val now = clock()
        // C06：clock() 可重入（如 clock 钩子里调 emergencyDisable）→ 复核当前开关/连接/上下文/未决，避免留下永远 PENDING。
        if (!enabled || readOnly) return ControlOutcome.Reject("CONTROL_DISABLED")
        if (!connected) return ControlOutcome.Reject("DISCONNECTED")
        if (contextAccount != account || contextVehicle != vehicle) return ControlOutcome.Reject("CONTEXT_CHANGED")
        if (pending() != null) return ControlOutcome.Reject("PENDING_CONFIRM_EXISTS")
        val req = ControlRequest(newId(), account, vehicle, intent.action, intent.temperatureC, now, now + ttlMs)
        // PEER-S2-4：同 id 且该命令仍未终结 → 拒绝，不能静默覆盖账本（终态记录允许复用 id，旧测试 newId 常量走此路）。
        records[req.id]?.let { old ->
            if (old.state == ControlState.PENDING_CONFIRM || old.state == ControlState.DISPATCHED ||
                old.state == ControlState.ACCEPTED || old.state == ControlState.UNKNOWN) {
                return ControlOutcome.Reject("ID_EXISTS")
            }
        }
        records[req.id] = Record(req, ControlState.PENDING_CONFIRM)
        lastIdValue = req.id
        return ControlOutcome.Ok(req)
    }

    /**
     * 用户逐次确认：必须与对应 pending 的绑定完全一致；过期/重放/切车/断连均拒绝。
     * C06：确认与停用必须串行 —— 提交前核对当前开关（enabled/readOnly）、状态、上下文、时效与一次性编号；
     * clock() 是外部钩子、可能重入造成紧急停用（readOnly 已真）→ 取完时间后必须重新核对，绝不下发。
     */
    fun confirm(id: String, accountId: String, vehicleKey: String, action: ControlAction, temperatureC: Double?): ControlOutcome {
        val rec = records[id] ?: return ControlOutcome.Reject("NO_PENDING")
        if (!enabled || readOnly) return ControlOutcome.Reject("CONTROL_DISABLED")
        if (rec.state != ControlState.PENDING_CONFIRM) return ControlOutcome.Reject("NOT_PENDING")
        val p = rec.request
        if (accountId != p.accountId || vehicleKey != p.vehicleKey || action != p.action || temperatureC != p.temperatureC) {
            return ControlOutcome.Reject("BINDING_MISMATCH")
        }
        val now = clock()
        // C06：clock() 可能重入（例如紧急停用）→ 重新核对当前开关与记录状态。
        if (!enabled || readOnly) {
            if (rec.state == ControlState.PENDING_CONFIRM) rec.state = ControlState.CANCELLED
            return ControlOutcome.Reject("CONTROL_DISABLED")
        }
        if (rec.state != ControlState.PENDING_CONFIRM) return ControlOutcome.Reject("NOT_PENDING")
        if (now > p.expiresAt) { rec.state = ControlState.CANCELLED; return ControlOutcome.Reject("EXPIRED") }
        if (!connected) return ControlOutcome.Reject("DISCONNECTED")
        if (contextAccount != p.accountId || contextVehicle != p.vehicleKey) {
            rec.state = ControlState.CANCELLED
            return ControlOutcome.Reject("CONTEXT_CHANGED")
        }
        if (!consumed.add(id)) return ControlOutcome.Reject("REPLAY")
        rec.state = ControlState.DISPATCHED
        rec.dispatchCount += 1
        lastIdValue = id
        return ControlOutcome.Ok(p)
    }

    fun cancel(id: String): Boolean {
        val rec = records[id] ?: return false
        if (rec.state != ControlState.PENDING_CONFIRM) return false
        rec.state = ControlState.CANCELLED
        lastIdValue = id
        return true
    }

    /** 远程回执：受理（ACCEPTED）不是执行成功。按 id 更新对应订单，不受之后新意图影响。 */
    fun onAccepted(id: String): Boolean {
        val rec = records[id] ?: return false
        if (rec.state != ControlState.DISPATCHED) return false
        rec.state = ControlState.ACCEPTED
        lastIdValue = id
        return true
    }

    /** 超时或进程重启：状态改为 UNKNOWN 并先查结果；不改变 dispatchCount（禁止自动重发）。 */
    fun onTimeoutOrRestart(id: String): Boolean {
        val rec = records[id] ?: return false
        if (rec.state == ControlState.DISPATCHED || rec.state == ControlState.ACCEPTED) {
            rec.state = ControlState.UNKNOWN
            lastIdValue = id
            return true
        }
        return false
    }

    /** 只有可核验的最终反馈才能进入 EXECUTED / FAILED。 */
    fun onFinalFeedback(id: String, verified: Boolean, success: Boolean): Boolean {
        val rec = records[id] ?: return false
        if (!verified) return false
        if (rec.state != ControlState.ACCEPTED && rec.state != ControlState.UNKNOWN) return false
        rec.state = if (success) ControlState.EXECUTED else ControlState.FAILED
        lastIdValue = id
        return true
    }

    /** B07：账本快照（模拟进程重启）。新实例 [importState] 后仍能按 id 查回状态与回执。 */
    fun exportState(): String {
        val arr = JSONArray()
        for ((id, r) in records) {
            arr.put(JSONObject()
                .put("id", id)
                .put("accountId", r.request.accountId)
                .put("vehicleKey", r.request.vehicleKey)
                .put("action", r.request.action.name)
                .put("temperatureC", r.request.temperatureC ?: JSONObject.NULL)
                .put("createdAt", r.request.createdAt)
                .put("expiresAt", r.request.expiresAt)
                .put("state", r.state.name)
                .put("dispatchCount", r.dispatchCount))
        }
        return JSONObject()
            .put("records", arr)
            .put("lastId", lastIdValue ?: JSONObject.NULL)
            .put("enabled", enabled).put("readOnly", readOnly).put("connected", connected)
            .put("contextAccount", contextAccount ?: JSONObject.NULL)
            .put("contextVehicle", contextVehicle ?: JSONObject.NULL)
            .put("consumed", JSONArray(consumed.toList()))
            .toString()
    }

    fun importState(json: String) {
        val root = JSONObject(json)
        records.clear()
        consumed.clear()
        val arr = root.optJSONArray("records") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val t = o.opt("temperatureC")
            val req = ControlRequest(
                id = id,
                accountId = o.optString("accountId"),
                vehicleKey = o.optString("vehicleKey"),
                action = ControlAction.valueOf(o.optString("action")),
                temperatureC = if (t == null || t == JSONObject.NULL) null else (t as Number).toDouble(),
                createdAt = o.optLong("createdAt"),
                expiresAt = o.optLong("expiresAt"),
            )
            records[id] = Record(req, ControlState.valueOf(o.optString("state")), o.optInt("dispatchCount"))
        }
        lastIdValue = if (root.isNull("lastId")) null else root.optString("lastId")
        // C06：重启默认只读 —— 不恢复历史发送权限（enabled/readOnly 一律强制为 停用+只读），
        // 也不恢复待确认意图（PENDING_CONFIRM → CANCELLED）；仅保留已提交订单的查询/追踪记录。
        enabled = false
        readOnly = true
        for (r in records.values) if (r.state == ControlState.PENDING_CONFIRM) r.state = ControlState.CANCELLED
        connected = root.optBoolean("connected", true)
        contextAccount = if (root.isNull("contextAccount")) null else root.optString("contextAccount")
        contextVehicle = if (root.isNull("contextVehicle")) null else root.optString("contextVehicle")
        val c = root.optJSONArray("consumed") ?: JSONArray()
        for (i in 0 until c.length()) consumed.add(c.optString(i))
    }

    private fun validate(intent: ControlIntent): String? = when (intent.action) {
        ControlAction.SET_TEMP -> {
            val t = intent.temperatureC ?: return "TEMP_REQUIRED"
            if (t < 16.0 || t > 30.0) "TEMP_RANGE" else if ((t * 2) % 1.0 != 0.0) "TEMP_STEP" else null
        }
        else -> if (intent.temperatureC != null) "TEMP_NOT_ALLOWED" else null
    }
}

/** P4-1 能力清单（全部默认关闭；当前没有可用的控制接口证据）。 */
data class ControlCapability(
    val action: ControlAction,
    val title: String,
    val interfaceBasis: String,
    val models: String,
    val permission: String,
    val preconditions: String,
    val finalResult: String,
    val risk: String,
    val enabledByDefault: Boolean = false,
    val status: String = "待验（无控制接口依据，入口关闭）",
)

object ControlCapabilities {
    private const val BASIS = "无：geely_gric.py 仅有只读接口（vehicle_status_latest 等），未找到任何车控写接口"
    val all: List<ControlCapability> = listOf(
        ControlCapability(ControlAction.LOCK, "锁车", BASIS, "未确认", "未确认", "未确认", "未确认（无回执接口）", "误锁/重复锁"),
        ControlCapability(ControlAction.UNLOCK, "解锁", BASIS, "未确认", "未确认", "未确认", "未确认（无回执接口）", "误解锁"),
        ControlCapability(ControlAction.CLIMATE_ON, "开空调", BASIS, "未确认", "未确认", "未确认", "未确认", "误开耗电"),
        ControlCapability(ControlAction.CLIMATE_OFF, "关空调", BASIS, "未确认", "未确认", "未确认", "未确认", "误关"),
        ControlCapability(ControlAction.SET_TEMP, "调温 16–30℃", BASIS, "未确认", "未确认", "未确认", "未确认", "误调温"),
        ControlCapability(ControlAction.FIND_CAR, "寻车（鸣笛闪灯）", BASIS, "未确认", "未确认", "未确认", "未确认", "扰民/耗电"),
        ControlCapability(ControlAction.HORN_LIGHT, "鸣笛闪灯", BASIS, "未确认", "未确认", "未确认", "未确认", "扰民/耗电"),
    )
}