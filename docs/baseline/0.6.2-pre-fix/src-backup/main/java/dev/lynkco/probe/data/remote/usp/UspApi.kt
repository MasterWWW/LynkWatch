package dev.lynkco.probe.data.remote.usp
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpTransport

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
 * 手机 USP 网关（只读车况 / 行程 / 回执查询 + 控制报文发送）。
 * 签名见 UspSign；手机业务只能走 USP，失败不切 GRIC。
 */
class UspApi(
    private val config: () -> UspConfig?,
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val nonce: () -> String = { UUID.randomUUID().toString() },
    private val newRequestId: () -> String = { "U" + UUID.randomUUID().toString().take(6) },
) {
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

    suspend fun control(path: String, body: JSONObject, token: String, deviceId: String): UspResult<JSONObject> =
        post(path, body, token, deviceId, "车控")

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
}
