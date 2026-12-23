package dev.lynkco.probe.data.remote.usp

import org.json.JSONObject

enum class UspErrorKind { TIMEOUT, NETWORK, HTTP, NON_JSON, MISSING_FIELD, GATEWAY_REJECTED, BUSINESS_FAILED, ACCOUNT, CANCELLED, PROTOCOL }

data class UspError(
    val stage: String,
    val kind: UspErrorKind,
    val code: String? = null,
    val hint: String = "",
    val requestId: String = "",
)

sealed interface UspResult<out T> {
    data class Ok<T>(val value: T) : UspResult<T>
    data class Err(val error: UspError) : UspResult<Nothing>
}

/** USP 回包分层：HTTP 失败 / 非 JSON / 缺字段 / 网关拒绝 / 业务失败 不混为一类。 */
object UspEnvelope {
    fun isBusyMessage(message: String?): Boolean = message?.contains("已有指令在执行") == true

    fun classify(status: Int, body: String, stage: String, requestId: String = ""): UspResult<JSONObject> {
        if (status == 401 || status == 403) return UspResult.Err(UspError(stage, UspErrorKind.ACCOUNT, status.toString(), "登录已失效，请重新登录", requestId))
        if (status !in 200..299) return UspResult.Err(UspError(stage, UspErrorKind.HTTP, status.toString(), "网关暂不可用，请稍后重试", requestId))
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return UspResult.Err(UspError(stage, UspErrorKind.NON_JSON, hint = "响应不是 JSON", requestId = requestId))
        val code = json.optString("code", "")
        if (code != "success") {
            val msg = json.optString("message").ifBlank { json.optString("msg") }
            val busy = isBusyMessage(msg)
            return UspResult.Err(UspError(stage, if (busy) UspErrorKind.GATEWAY_REJECTED else UspErrorKind.BUSINESS_FAILED,
                if (busy) "BUSY" else code.takeIf { it.isNotBlank() }, msg.take(60), requestId))
        }
        val data = json.opt("data")
        if (data == null || data == JSONObject.NULL) return UspResult.Err(UspError(stage, UspErrorKind.MISSING_FIELD, "data", "响应缺少 data", requestId))
        return UspResult.Ok(json)
    }
}
