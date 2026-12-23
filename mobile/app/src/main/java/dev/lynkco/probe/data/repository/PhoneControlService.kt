package dev.lynkco.probe.data.repository

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.data.remote.usp.UspResult
import dev.lynkco.probe.data.remote.usp.VehicleControlApi
import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.model.VehicleIds
import dev.lynkco.probe.domain.repository.ControlSendResult
import dev.lynkco.probe.domain.repository.PhoneControlGateway
import dev.lynkco.probe.domain.repository.PhoneControlRepository
import dev.lynkco.probe.domain.usecase.ControlDispatchPolicy
import dev.lynkco.probe.domain.usecase.ControlReceipt
import dev.lynkco.probe.domain.usecase.DispatchFailureKind
import dev.lynkco.probe.domain.usecase.PhoneControlState
import dev.lynkco.probe.domain.usecase.PhoneControlGate
import dev.lynkco.probe.domain.usecase.PhoneGateOutcome

/** 手机车控安全服务（第 6.5 节）。唯一能发送车控报文的入口；界面/Worker 都经它。 */
class PhoneControlService(
    private val gate: PhoneControlGate,
    private val channel: PhoneControlGateway,
    private val tokenForRequest: suspend () -> LynkCoResult<String>,
    private val deviceId: () -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val persist: (String) -> Unit = {},
    private val load: () -> String? = { null },
) : PhoneControlRepository {
    init {
        // 重启恢复：importState 会强制只读、待确认取消、已发未决转 UNKNOWN（不恢复发送权限）。
        load()?.let { gate.importState(it) }
    }

    override val enabled: Boolean get() = gate.enabled
    override val readOnly: Boolean get() = gate.readOnly
    override fun setContext(accountId: String?, vehicleKey: String?, sessionVersion: Long, authEpoch: Long) =
        gate.setContext(accountId, vehicleKey, sessionVersion, authEpoch)
    override fun state(id: String): PhoneControlState? = gate.state(id)
    override fun record(id: String): dev.lynkco.probe.domain.usecase.PhoneControlRecord? = gate.record(id)

    override fun request(intent: PhoneControlIntent, accountId: String, vehicleKey: String, sessionVersion: Long, authEpoch: Long): PhoneGateOutcome {
        val o = gate.request(intent, accountId, vehicleKey, sessionVersion, authEpoch)
        if (o is PhoneGateOutcome.Ok) persist(gate.exportState())
        return o
    }

    /** 确认 → 派发 → HTTP 传输 → 受理 → 4s×20 轮询 → 终态/未知。真实车控默认 CONTROL_DISABLED。 */
    override suspend fun confirm(
        id: String, intent: PhoneControlIntent, accountId: String, vehicleKey: String,
        sessionVersion: Long, authEpoch: Long, vin: String,
    ): PhoneGateOutcome {
        // 车辆身份强校验：VIN 与 vehicleKey 必须一致，防止串号。
        if (VehicleIds.key(vin) != vehicleKey) return PhoneGateOutcome.Reject("VEHICLE_KEY_MISMATCH")
        val built = VehicleControlApi.build(intent, vin)
        if (built is UspResult.Err) return PhoneGateOutcome.Reject(built.error.code ?: "BUILD_FAILED")
        val confirmed = gate.confirm(id, intent, accountId, vehicleKey, sessionVersion, authEpoch)
        if (confirmed !is PhoneGateOutcome.Ok) { persist(gate.exportState()); return confirmed }
        val record = confirmed.record
        val token = when (val t = tokenForRequest()) {
            is LynkCoResult.Ok -> t.value
            is LynkCoResult.Err -> { gate.cancelAfterDispatchFailure(id); persist(gate.exportState()); return PhoneGateOutcome.Reject(t.error.kind.name) }
        }
        val dev = deviceId() ?: ""
        val body = (built as UspResult.Ok).value
        var sent = sendOnce(id, record, body.path, body.body, token, dev)
        if (sent is DispatchOutcome.Busy && ControlDispatchPolicy.decide(
                DispatchFailureKind.BUSY_NOT_ACCEPTED, record.httpWriteCount,
                contextStillValid = contextStillValid(id, accountId, vehicleKey, sessionVersion, authEpoch),
                confirmStillValid = true, enabled = gate.enabled && !gate.readOnly).allowRetry) {
            sleep(ControlDispatchPolicy.BUSY_RETRY_DELAY_MS)
            if (!contextStillValid(id, accountId, vehicleKey, sessionVersion, authEpoch) || !gate.enabled || gate.readOnly) {
                gate.onUnknown(id); persist(gate.exportState()); return PhoneGateOutcome.Reject("CONTEXT_CHANGED")
            }
            gate.revertForBusyRetry(id)
            sent = sendOnce(id, record, body.path, body.body, token, dev)
        }
        return when (sent) {
            is DispatchOutcome.Busy -> { gate.markFailed(id); persist(gate.exportState()); PhoneGateOutcome.Reject("BUSY_EXHAUSTED") }
            is DispatchOutcome.Failed -> { gate.markFailed(id); persist(gate.exportState()); PhoneGateOutcome.Reject(sent.code) }
            is DispatchOutcome.Unknown -> { gate.onUnknown(id); persist(gate.exportState()); PhoneGateOutcome.Reject("RESULT_UNKNOWN") }
            is DispatchOutcome.Accepted -> {
                val receiptId = ControlReceipt.acceptanceId(sent.data)
                gate.onAccepted(id, receiptId)
                if (receiptId == null) {
                    gate.onUnknown(id); persist(gate.exportState()); PhoneGateOutcome.Reject("NO_RECEIPT_ID")
                } else {
                    pollToTerminal(id, receiptId, token, dev)
                    persist(gate.exportState())
                    val rec = gate.record(id)
                    PhoneGateOutcome.Ok(rec ?: record)
                }
            }
        }
    }

    private fun contextStillValid(id: String, accountId: String, vehicleKey: String, sessionVersion: Long, authEpoch: Long): Boolean {
        val r = gate.record(id) ?: return false
        return r.accountId == accountId && r.vehicleKey == vehicleKey && r.sessionVersion == sessionVersion && r.authEpoch == authEpoch
    }

    private suspend fun sendOnce(
        id: String, record: dev.lynkco.probe.domain.usecase.PhoneControlRecord,
        path: String, body: org.json.JSONObject, token: String, deviceId: String,
    ): DispatchOutcome {
        if (!gate.markHttpWrite(id)) return DispatchOutcome.Failed("NOT_CONFIRMED")
        return try {
            when (val r = channel.send(path, body, token, deviceId)) {
                is ControlSendResult.Accepted -> DispatchOutcome.Accepted(r.data)
                is ControlSendResult.BusyNotAccepted -> DispatchOutcome.Busy
                is ControlSendResult.AccountInvalid -> DispatchOutcome.Failed("ACCOUNT")
                is ControlSendResult.SecurityVerification -> DispatchOutcome.Failed("SECURITY_VERIFICATION")
                is ControlSendResult.Rejected -> DispatchOutcome.Failed("REJECTED")
                is ControlSendResult.Timeout -> DispatchOutcome.Unknown
                is ControlSendResult.Network -> DispatchOutcome.Unknown
                is ControlSendResult.Protocol -> DispatchOutcome.Failed("PROTOCOL")
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { DispatchOutcome.Unknown }
    }

    /** 4 秒一次、最多 20 次；终态立即停止；空/3 继续；未知码按结果未知处理并先核实。 */
    private suspend fun pollToTerminal(id: String, receiptId: String, token: String, deviceId: String) {
        var polls = 0
        while (polls < ControlReceipt.MAX_POLLS) {
            val state = gate.state(id)
            if (state != PhoneControlState.ACCEPTED && state != PhoneControlState.UNKNOWN) return
            sleep(ControlReceipt.POLL_INTERVAL_MS)
            polls++
            val r = try { channel.pollResult(receiptId, token, deviceId) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { continue }
            when (r) {
                is ControlSendResult.Accepted -> {
                    val interp = ControlReceipt.interpret(r.data?.opt("operationResult"), r.data?.opt("descriptionCode"))
                    when (interp.phase) {
                        dev.lynkco.probe.domain.usecase.ReceiptPhase.SUCCESS -> { gate.onFinal(id, true); return }
                        dev.lynkco.probe.domain.usecase.ReceiptPhase.FAILED,
                        dev.lynkco.probe.domain.usecase.ReceiptPhase.REJECTED_IN_USE,
                        dev.lynkco.probe.domain.usecase.ReceiptPhase.UNKNOWN -> { gate.onFinal(id, false); return }
                        dev.lynkco.probe.domain.usecase.ReceiptPhase.PENDING -> Unit
                    }
                }
                is ControlSendResult.AccountInvalid -> { gate.onUnknown(id); return }
                is ControlSendResult.SecurityVerification -> { gate.markFailed(id); return }
                else -> Unit // 网络/协议/超时只消耗查询预算
            }
        }
        gate.onUnknown(id)
    }
}

internal sealed interface DispatchOutcome {
    data class Accepted(val data: org.json.JSONObject?) : DispatchOutcome
    data object Busy : DispatchOutcome
    data class Failed(val code: String) : DispatchOutcome
    data object Unknown : DispatchOutcome
}