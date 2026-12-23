package dev.lynkco.probe.domain.repository

import org.json.JSONObject

/** 手机 USP 只读网关的领域结果：Ok 携带回包 data 对象，由领域侧解析；失败分层不混为一类。 */
sealed interface GatewayQueryResult {
    data class Ok(val data: JSONObject?) : GatewayQueryResult
    data class Fail(val kind: GatewayErrorKind, val code: String?, val hint: String) : GatewayQueryResult
}

enum class GatewayErrorKind { ACCOUNT, TIMEOUT, NETWORK, HTTP, NON_JSON, MISSING_FIELD, GATEWAY_REJECTED, BUSINESS_FAILED, PROTOCOL, CANCELLED }

/** 手机 USP 车况查询契约（第 6.3 节）。实现位于 data.remote.usp。 */
interface PhoneStatusGateway {
    suspend fun queryState(vin: String, token: String, deviceId: String): GatewayQueryResult
}

/** 手机 USP 行程契约（第 6.7 节）。实现位于 data.remote.usp。 */
interface TripGateway {
    suspend fun queryTripList(vin: String, startDateTime: Long, endDateTime: Long, pageIndex: Int, pageSize: Int, token: String, deviceId: String): GatewayQueryResult
    suspend fun queryTripDetail(vin: String, id: String, token: String, deviceId: String): GatewayQueryResult
}

