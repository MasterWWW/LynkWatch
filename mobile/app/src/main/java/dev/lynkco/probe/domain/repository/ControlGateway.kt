package dev.lynkco.probe.domain.repository

import org.json.JSONObject

/** 车控发送与回执查询的领域结果（第 6.5 节）。数据层把 UspEnvelope 分层映射为本类型。 */
sealed interface ControlSendResult {
    data class Accepted(val data: JSONObject?) : ControlSendResult
    data class BusyNotAccepted(val message: String) : ControlSendResult
    data class SecurityVerification(val code: String?, val message: String) : ControlSendResult
    data class Rejected(val code: String?, val message: String) : ControlSendResult
    data class AccountInvalid(val code: String?, val message: String) : ControlSendResult
    data class Timeout(val message: String) : ControlSendResult
    data class Network(val message: String) : ControlSendResult
    data class Protocol(val message: String) : ControlSendResult
}

/** 手机车控写通道契约：只暴露「构造好的报文」的发送与回执查询，不暴露任意 path/body 写入口。 */
interface PhoneControlGateway {
    suspend fun send(path: String, body: JSONObject, token: String, deviceId: String): ControlSendResult
    suspend fun pollResult(requestId: String, token: String, deviceId: String): ControlSendResult
}

