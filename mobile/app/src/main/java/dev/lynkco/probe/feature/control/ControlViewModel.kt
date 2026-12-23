package dev.lynkco.probe.feature.control

import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.model.VehicleStatusRich
import dev.lynkco.probe.domain.repository.PhoneControlRepository
import dev.lynkco.probe.domain.repository.PhoneStatusRefreshResult
import dev.lynkco.probe.domain.repository.PhoneStatusRepository
import dev.lynkco.probe.domain.usecase.PhoneControlState
import dev.lynkco.probe.domain.usecase.PhoneGateOutcome
import dev.lynkco.probe.ui.ActionGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ControlUiState(
    val status: VehicleStatusRich? = null,
    val source: String = "",
    val message: String = "",
    val busy: Boolean = false,
    val lastOutcome: String = "",
)

/** 车控页 ViewModel：富车况刷新/缓存/异常 + 经闸门的一次性控制（交付配置 CONTROL_DISABLED）。 */
class ControlViewModel(
    private val statusRepo: PhoneStatusRepository,
    private val controlRepo: PhoneControlRepository,
    private val accountId: () -> String?,
    private val vehicleKey: () -> String?,
    private val vin: () -> String?,
    private val sessionVersion: () -> Long,
    private val authEpoch: () -> Long,
) {
    private val _state = MutableStateFlow(ControlUiState())
    val state: StateFlow<ControlUiState> = _state
    private val refreshGate = ActionGate()
    private val actionGate = ActionGate()
    private var pendingId: String? = null

    suspend fun refresh() {
        if (!refreshGate.tryStart()) return
        try {
            _state.value = _state.value.copy(busy = true, message = "正在刷新车况…")
            when (val r = statusRepo.refresh()) {
                is PhoneStatusRefreshResult.Ok -> _state.value = _state.value.copy(status = r.status, source = "cloud", message = "已刷新", busy = false)
                is PhoneStatusRefreshResult.Stale -> _state.value = _state.value.copy(status = r.status, source = "cache", message = r.reason + "（原采样 " + (r.status.sampledAt?.toString() ?: "未知") + "）", busy = false)
                is PhoneStatusRefreshResult.Fail -> _state.value = _state.value.copy(source = "", message = (r.code ?: "") + " " + r.hint, busy = false)
            }
        } finally { refreshGate.finish() }
    }

    /** 第一步：确认参数（生成一次性本地编号）。 */
    fun request(intent: PhoneControlIntent): String? {
        val acc = accountId() ?: run { _state.value = _state.value.copy(lastOutcome = "请先登录"); return null }
        val vk = vehicleKey() ?: run { _state.value = _state.value.copy(lastOutcome = "请先选车"); return null }
        when (val r = controlRepo.request(intent, acc, vk, sessionVersion(), authEpoch())) {
            is PhoneGateOutcome.Ok -> { pendingId = r.record.id; _state.value = _state.value.copy(lastOutcome = "已生成确认 " + r.record.id.take(6)); return r.record.id }
            is PhoneGateOutcome.Reject -> { _state.value = _state.value.copy(lastOutcome = rejectHint(r.code)); return null }
        }
    }

    /** 第二步：确认并派发（离线模拟或 CONTROL_DISABLED 阻断）。 */
    suspend fun confirm(id: String, intent: PhoneControlIntent) {
        if (!actionGate.tryStart()) return
        try {
            val acc = accountId() ?: run { _state.value = _state.value.copy(lastOutcome = "请先登录"); return }
            val vk = vehicleKey() ?: run { _state.value = _state.value.copy(lastOutcome = "请先选车"); return }
            val v = vin() ?: run { _state.value = _state.value.copy(lastOutcome = "未选车"); return }
            when (val r = controlRepo.confirm(id, intent, acc, vk, sessionVersion(), authEpoch(), v)) {
                is PhoneGateOutcome.Ok -> _state.value = _state.value.copy(lastOutcome = "结果：" + (r.record.state.name))
                is PhoneGateOutcome.Reject -> _state.value = _state.value.copy(lastOutcome = rejectHint(r.code))
            }
            pendingId = null
        } finally { actionGate.finish() }
    }

    fun stateOf(id: String?): PhoneControlState? = id?.let { controlRepo.state(it) }
    fun enabled(): Boolean = controlRepo.enabled
    fun readOnly(): Boolean = controlRepo.readOnly
    fun pendingId(): String? = pendingId

    private fun rejectHint(code: String): String = when (code) {
        "CONTROL_DISABLED" -> "真实车控保持关闭，请在领克 APP 手动操作"
        "IN_FLIGHT" -> "同车已有一条控制在途，请稍后再试"
        "BUSY_EXHAUSTED", "SECURITY_VERIFICATION", "REJECTED" -> "请在领克 APP 手动操作"
        "RESULT_UNKNOWN", "NO_RECEIPT_ID" -> "执行结果未知，请先核实车辆状态"
        "EXPIRED" -> "确认已过期，请重新确认"
        else -> code
    }
}