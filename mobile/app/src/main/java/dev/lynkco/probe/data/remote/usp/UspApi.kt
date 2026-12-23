package dev.lynkco.probe.data.remote.usp
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpTransport
import dev.lynkco.probe.domain.repository.ControlSendResult
import dev.lynkco.probe.domain.repository.GatewayErrorKind
import dev.lynkco.probe.domain.repository.GatewayQueryResult
import dev.lynkco.probe.domain.repository.PhoneControlGateway
import dev.lynkco.probe.domain.repository.PhoneStatusGateway
import dev.lynkco.probe.domain.repository.TripGateway

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID

/** 手机 USP 网关配置（来源：defaults.js 的 uspKeys 契约；不含个人 VIN）。 */
data class UspConfig(
    val appKey: String = "",
    val appSecret: String = "",
    val appCode: String = "",
    val stage: String = "",
    val baseUrl: String = "",
) {
    val complete: Boolean get() = listOf(appKey, appSecret, appCode, stage, baseUrl).all { it.isNotBlank() }
}

/**
 * 手机 USP 网关（只读车况 / 行程 / 回执查询 + 经 [controlChannel] 的车控发送）。
 * 签名见 UspSign；手机业务只能走 USP，失败不切 GRIC。
 * 不再暴露任意 path/body 的公开写入口：车控只能经 [controlChannel] 由车控安全服务调用。
 */
class UspApi(
    private val config: () -> UspConfig?,
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val nonce: () -> String = { UUID.randomUUID().toString() },
    private val newRequestId: () -> String = { "U" + UUID.randomUUID().toString().take(6) },
) : PhoneStatusGateway, TripGateway {
    private fun configOrFail(stage: String, rid: String): UspResult.Err? {
        val c = config()
        if (c == null || !c.complete) return UspResult.Err(UspError(stage, UspErrorKind.MISSING_FIELD, "USP_CONFIG", "USP 配置不完整", rid))
        return null
    }

    private suspend fun post(
        path: String, body: JSONObject, token: String, deviceId: String, stage: String,
    ): UspResult<JSONObject> {
        val rid = newRequestId()
        configOrFail(stage, rid)?.let { return it }
        if (token.isBlank()) return UspResult.Err(UspError(stage, UspErrorKind.ACCOUNT, "LOGIN_REQUIRED", "请先登录", rid))
        val c = config()!!
        try {
            return withContext(Dispatchers.IO) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                val stamp = UspSign.Stamp(nonce(), clock())
                val headers = UspSign.buildHeaders(path, bytes, c.appKey, c.appSecret, c.appCode, c.stage, token, deviceId, stamp)
                val res = transport.execute(HttpRequest("POST", c.baseUrl.trimEnd('/') + path, headers, bytes))
                UspEnvelope.classify(res.status, res.body, stage, rid)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: InterruptedIOException) {
            return UspResult.Err(UspError(stage, UspErrorKind.TIMEOUT, hint = "本地超时", requestId = rid))
        } catch (e: IOException) {
            return UspResult.Err(UspError(stage, UspErrorKind.NETWORK, hint = "网络不可用", requestId = rid))
        } catch (e: Exception) {
            return UspResult.Err(UspError(stage, UspErrorKind.PROTOCOL, hint = "请求异常", requestId = rid))
        }
    }

    suspend fun queryVehicleState(vin: String, token: String, deviceId: String): UspResult<JSONObject> {
        if (vin.isBlank()) return UspResult.Err(UspError("车况", UspErrorKind.MISSING_FIELD, "VIN_REQUIRED", "未选择车辆"))
        val b = JSONObject().put("clientType", 2).put("dataTypeList", JSONArray().put("all"))
            .put("statusType", "local").put("vin", vin)
        return post("/api/v1/uspAggregation/queryVehicleState", b, token, deviceId, "车况")
    }

    suspend fun controlVehicleResult(requestId: String, token: String, deviceId: String): UspResult<JSONObject> {
        if (requestId.isBlank()) return UspResult.Err(UspError("回执查询", UspErrorKind.MISSING_FIELD, "REQUEST_ID_REQUIRED", "缺少受理编号"))
        val b = JSONObject().put("clientType", 2).put("requestId", requestId)
        return post("/api/v1/uspAggregation/controlVehicleResult", b, token, deviceId, "回执查询")
    }

    suspend fun queryLogList(
        vin: String, startDateTime: Long, endDateTime: Long, pageIndex: Int, pageSize: Int,
        token: String, deviceId: String,
    ): UspResult<JSONObject> {
        if (vin.isBlank()) return UspResult.Err(UspError("行程列表", UspErrorKind.MISSING_FIELD, "VIN_REQUIRED", "未选择车辆"))
        if (pageIndex < 1) return UspResult.Err(UspError("行程列表", UspErrorKind.MISSING_FIELD, "PAGE_INDEX", "页码从 1 开始"))
        if (pageSize !in 1..50) return UspResult.Err(UspError("行程列表", UspErrorKind.MISSING_FIELD, "PAGE_SIZE", "页大小 1–50"))
        val b = JSONObject().put("vin", vin).put("clientType", 2)
            .put("startDateTime", startDateTime).put("endDateTime", endDateTime)
            .put("pageSize", pageSize).put("pageIndex", pageIndex).put("version", 1)
        return post("/api/v1/uspAggregation/queryLogList", b, token, deviceId, "行程列表")
    }

    suspend fun queryLogDetail(vin: String, id: String, token: String, deviceId: String): UspResult<JSONObject> {
        if (vin.isBlank()) return UspResult.Err(UspError("行程详情", UspErrorKind.MISSING_FIELD, "VIN_REQUIRED", "未选择车辆"))
        if (id.isBlank()) return UspResult.Err(UspError("行程详情", UspErrorKind.MISSING_FIELD, "TRIP_ID_REQUIRED", "缺少行程 id"))
        val b = JSONObject().put("vin", vin).put("clientType", 2).put("id", id).put("version", 1)
        return post("/api/v1/uspAggregation/queryLogDetail", b, token, deviceId, "行程详情")
    }

    /** 车控写通道：只暴露给车控安全服务；UspApi 没有公开的任意 path/body 写入口。 */
    val controlChannel: PhoneControlGateway = object : PhoneControlGateway {
        override suspend fun send(path: String, body: JSONObject, token: String, deviceId: String): ControlSendResult =
            mapControl(post(path, body, token, deviceId, "车控"))
        override suspend fun pollResult(requestId: String, token: String, deviceId: String): ControlSendResult =
            mapControl(post("/api/v1/uspAggregation/controlVehicleResult", JSONObject().put("clientType", 2).put("requestId", requestId), token, deviceId, "回执查询"))
    }

    // ---- 领域网关适配：UspResult → GatewayQueryResult / ControlSendResult ----
    override suspend fun queryState(vin: String, token: String, deviceId: String): GatewayQueryResult =
        mapQuery(queryVehicleState(vin, token, deviceId))

    override suspend fun queryTripList(
        vin: String, startDateTime: Long, endDateTime: Long, pageIndex: Int, pageSize: Int, token: String, deviceId: String,
    ): GatewayQueryResult = mapQuery(queryLogList(vin, startDateTime, endDateTime, pageIndex, pageSize, token, deviceId))

    override suspend fun queryTripDetail(vin: String, id: String, token: String, deviceId: String): GatewayQueryResult =
        mapQuery(queryLogDetail(vin, id, token, deviceId))

    private fun mapQuery(r: UspResult<JSONObject>): GatewayQueryResult = when (r) {
        is UspResult.Ok -> GatewayQueryResult.Ok(r.value.opt("data")?.takeIf { it != JSONObject.NULL } as? JSONObject)
        is UspResult.Err -> GatewayQueryResult.Fail(mapKind(r.error.kind, r.error.code), r.error.code, r.error.hint)
    }

    private fun mapControl(r: UspResult<JSONObject>): ControlSendResult = when (r) {
        is UspResult.Ok -> ControlSendResult.Accepted(r.value.optJSONObject("data")?.takeIf { it != JSONObject.NULL })
        is UspResult.Err -> when {
            r.error.kind == UspErrorKind.GATEWAY_REJECTED && r.error.code == "BUSY" -> ControlSendResult.BusyNotAccepted(r.error.hint)
            r.error.kind == UspErrorKind.ACCOUNT -> ControlSendResult.AccountInvalid(r.error.code, r.error.hint)
            r.error.kind == UspErrorKind.TIMEOUT -> ControlSendResult.Timeout(r.error.hint)
            r.error.kind == UspErrorKind.NETWORK -> ControlSendResult.Network(r.error.hint)
            isSecurityMessage(r.error.hint) || r.error.code == "SECURITY" -> ControlSendResult.SecurityVerification(r.error.code, r.error.hint)
            r.error.kind == UspErrorKind.PROTOCOL || r.error.kind == UspErrorKind.NON_JSON || r.error.kind == UspErrorKind.MISSING_FIELD -> ControlSendResult.Protocol(r.error.hint)
            else -> ControlSendResult.Rejected(r.error.code, r.error.hint)
        }
    }

    private fun isSecurityMessage(hint: String): Boolean =
        hint.contains("安全验证") || hint.contains("风险") || hint.contains("验证码")

    private fun mapKind(kind: UspErrorKind, code: String?): GatewayErrorKind = when (kind) {
        UspErrorKind.ACCOUNT -> GatewayErrorKind.ACCOUNT
        UspErrorKind.TIMEOUT -> GatewayErrorKind.TIMEOUT
        UspErrorKind.NETWORK -> GatewayErrorKind.NETWORK
        UspErrorKind.HTTP -> GatewayErrorKind.HTTP
        UspErrorKind.NON_JSON -> GatewayErrorKind.NON_JSON
        UspErrorKind.MISSING_FIELD -> GatewayErrorKind.MISSING_FIELD
        UspErrorKind.GATEWAY_REJECTED -> if (code == "BUSY") GatewayErrorKind.GATEWAY_REJECTED else GatewayErrorKind.BUSINESS_FAILED
        UspErrorKind.BUSINESS_FAILED -> GatewayErrorKind.BUSINESS_FAILED
        UspErrorKind.PROTOCOL -> GatewayErrorKind.PROTOCOL
        UspErrorKind.CANCELLED -> GatewayErrorKind.CANCELLED
    }
}