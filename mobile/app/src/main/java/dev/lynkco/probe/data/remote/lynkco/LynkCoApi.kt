package dev.lynkco.probe.data.remote.lynkco
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.common.LynkCoTokens
import dev.lynkco.probe.core.common.LynkCoGeetest
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.common.LynkCoSecurityConfig
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.common.LynkCoRefreshGateway
import dev.lynkco.probe.core.network.HttpTransport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URLEncoder
import java.util.Locale


data class LynkCoSecrets(
    val appKey: String = "",
    val appSecret: String = "",
    val appCode: String = "",
    val loginAppCode: String = "",
) {
    val complete: Boolean
        get() = listOf(appKey, appSecret, appCode, loginAppCode).all { it.isNotBlank() }
}

class LynkCoApi(
    private val secrets: () -> LynkCoSecrets?,
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newRequestId: () -> String = { "L" + java.util.UUID.randomUUID().toString().take(6) },
) : LynkCoRefreshGateway {

    private val base = "https://app-services.lynkco.com.cn"

    suspend fun getSecurityConfig(deviceId: String): LynkCoResult<LynkCoSecurityConfig> {
        val rid = newRequestId()
        val stage = "滑块配置"
        val s = secrets() ?: return missingSecrets(stage, rid)
        val path = "/auth/v1/security/config"
        val query = mapOf("type" to "GEE_TEST_V4")
        return guarded(stage, rid) {
            val headers = LynkCoSign.nativeHeaders(
                s.appKey, s.appSecret, s.loginAppCode, "GET", path, query,
                accept = "application/json; charset=utf-8",
                contentType = "application/x-www-form-urlencoded; charset=utf-8",
                stamp = LynkCoSign.stamp(clock),
            ) + mapOf(
                "ca_version" to "1",
                "tenantid" to LynkCoSign.TENANT_ID,
                "x-refresh-token" to "true",
            ) + LynkCoSign.nativeAppHeaders(deviceId)
            val res = transport.execute(HttpRequest("GET", url(path, query), headers, null))
            val fail = failure(stage, rid, res)
            if (fail != null) return@guarded fail
            val obj = JSONObject(res.body)
            val data = obj.optJSONObject("data") ?: return@guarded protocol(stage, rid)
            val captchaId = text(data, "captchaId")?.takeIf { it.isNotBlank() } ?: return@guarded protocol(stage, rid)
            val apiServer = text(data, "apiServer")?.takeIf { it.isNotBlank() } ?: "https://captcha4.geely.com"
            LynkCoResult.Ok(LynkCoSecurityConfig(captchaId, apiServer))
        }
    }

    suspend fun validateGeetest(deviceId: String, g: LynkCoGeetest): LynkCoResult<String> {
        val rid = newRequestId()
        val stage = "滑块校验"
        val s = secrets() ?: return missingSecrets(stage, rid)
        val path = "/auth/v1/security/geeTestV4/validate"
        val body = "{\"passToken\":" + JSONObject.quote(g.passToken) +
            ",\"lotNumber\":" + JSONObject.quote(g.lotNumber) +
            ",\"genTime\":" + JSONObject.quote(g.genTime) +
            ",\"captchaOutput\":" + JSONObject.quote(g.captchaOutput) +
            ",\"scene\":" + JSONObject.quote(g.scene) + "}"
        val bytes = body.toByteArray(Charsets.UTF_8)
        return guarded(stage, rid) {
            val headers = LynkCoSign.nativeHeaders(
                s.appKey, s.appSecret, s.loginAppCode, "POST", path, emptyMap(),
                accept = "application/json; charset=utf-8",
                contentType = "application/json; charset=utf-8",
                body = bytes, stamp = LynkCoSign.stamp(clock),
            ) + mapOf(
                "ca_version" to "1",
                "tenantid" to LynkCoSign.TENANT_ID,
                "x-refresh-token" to "true",
            ) + LynkCoSign.nativeAppHeaders(deviceId)
            val res = transport.execute(HttpRequest("POST", url(path, emptyMap()), headers, bytes))
            val fail = failure(stage, rid, res)
            if (fail != null) return@guarded fail
            val obj = JSONObject(res.body)
            val certify = text(obj.optJSONObject("data"), "certifyId")?.takeIf { it.isNotBlank() }
                ?: return@guarded protocol(stage, rid)
            LynkCoResult.Ok(certify)
        }
    }

    suspend fun sendLoginSms(deviceId: String, mobile: String, certifyId: String): LynkCoResult<Unit> {
        val rid = newRequestId()
        val stage = "发送短信"
        val s = secrets() ?: return missingSecrets(stage, rid)
        val path = "/auth/login/sliding/sendSms"
        val body = "{\"mobile\":" + JSONObject.quote(mobile) +
            ",\"challenge\":" + JSONObject.quote(certifyId) + "}"
        val bytes = body.toByteArray(Charsets.UTF_8)
        return guarded(stage, rid) {
            val headers = LynkCoSign.iosHeaders(
                s.appKey, s.appSecret, "POST", path, emptyMap(),
                accept = "application/json", contentType = "application/json; charset=UTF-8",
                body = bytes, stamp = LynkCoSign.stamp(clock),
            ) + mapOf("ca_version" to "1") + LynkCoSign.nativeAppHeaders(deviceId)
            val res = transport.execute(HttpRequest("POST", url(path, emptyMap()), headers, bytes))
            val fail = failure(stage, rid, res)
            if (fail != null) return@guarded fail
            LynkCoResult.Ok(Unit)
        }
    }

    suspend fun loginByMobileCode(
        deviceId: String,
        mobile: String,
        verificationCode: String,
    ): LynkCoResult<LynkCoTokens> {
        val rid = newRequestId()
        val stage = "短信登录"
        val s = secrets() ?: return missingSecrets(stage, rid)
        val path = "/auth/login/mobileCodeLogin"
        val query = linkedMapOf(
            "deviceType" to "IOS",
            "appVersion" to LynkCoSign.APP_VERSION,
            "hardwareDeviceId" to deviceId,
            "mobile" to mobile,
            "deviceModel" to LynkCoSign.IOS_DEVICE_MODEL,
            "verificationCode" to verificationCode,
        )
        val bytes = "{}".toByteArray(Charsets.UTF_8)
        return guarded(stage, rid) {
            val headers = LynkCoSign.iosHeaders(
                s.appKey, s.appSecret, "POST", path, query,
                accept = "application/json", contentType = "application/json; charset=UTF-8",
                body = bytes, stamp = LynkCoSign.stamp(clock),
            ) + mapOf("certifyid" to "", "ca_version" to "1") + LynkCoSign.nativeAppHeaders(deviceId)
            val res = transport.execute(HttpRequest("POST", url(path, query), headers, bytes))
            val fail = failure(stage, rid, res)
            if (fail != null) return@guarded fail
            parseTokens(stage, rid, JSONObject(res.body), "")
        }
    }

    suspend fun getUserInfo(deviceId: String, token: String): LynkCoResult<String> {
        val rid = newRequestId()
        val stage = "用户信息"
        val s = secrets() ?: return missingSecrets(stage, rid)
        val path = "/auth/user/info"
        val bearer = if (token.lowercase(Locale.ROOT).startsWith("bearer")) token else "bearer$token"
        return guarded(stage, rid) {
            val headers = LynkCoSign.iosHeaders(
                s.appKey, s.appSecret, "GET", path, emptyMap(),
                accept = "application/json", contentType = "application/json; charset=UTF-8",
                token = bearer, stamp = LynkCoSign.stamp(clock),
            ) + LynkCoSign.nativeAppHeaders(deviceId, token = bearer)
            val res = transport.execute(HttpRequest("GET", url(path, emptyMap()), headers, null))
            val fail = failure(stage, rid, res)
            if (fail != null) return@guarded fail
            val obj = JSONObject(res.body)
            val id = text(obj.optJSONObject("data"), "id")?.trim() ?: ""
            if (id.isEmpty() || !id.all { it.isDigit() }) return@guarded protocol(stage, rid)
            LynkCoResult.Ok(id)
        }
    }

    override suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> {
        val first = refreshByAppCode(refreshToken, deviceId)
        if (first is LynkCoResult.Ok) return first
        val second = refreshBySignature(refreshToken, deviceId)
        if (second is LynkCoResult.Ok) return second
        return second
    }

    suspend fun refreshByAppCode(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> {
        val rid = newRequestId()
        val stage = "会话续期"
        val s = secrets() ?: return missingSecrets(stage, rid)
        val path = "/auth/login/refresh"
        val query = linkedMapOf(
            "refreshToken" to refreshToken,
            "deviceId" to deviceId,
            "deviceType" to "IOS",
            "appVersion" to LynkCoSign.APP_VERSION,
        )
        return guarded(stage, rid) {
            val headers = linkedMapOf(
                "Authorization" to "APPCODE ${s.appCode}",
                "accept" to "application/json",
                "content-type" to "application/json; charset=UTF-8",
                "token" to "",
                "x-ca-version" to "1",
            ) + LynkCoSign.nativeAppHeaders(deviceId)
            val res = transport.execute(HttpRequest("GET", url(path, query), headers, null))
            val fail = failure(stage, rid, res)
            if (fail != null) return@guarded fail
            parseTokens(stage, rid, JSONObject(res.body), refreshToken)
        }
    }

    suspend fun refreshBySignature(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> {
        val rid = newRequestId()
        val stage = "会话续期"
        val s = secrets() ?: return missingSecrets(stage, rid)
        val path = "/auth/login/refresh"
        val query = linkedMapOf("deviceId" to deviceId, "refreshToken" to refreshToken)
        return guarded(stage, rid) {
            val headers = LynkCoSign.iosHeaders(
                s.appKey, s.appSecret, "GET", path, query,
                accept = "application/json", contentType = "application/json; charset=UTF-8",
                token = "", stamp = LynkCoSign.stamp(clock),
            ) + mapOf(
                "ca_version" to "1",
                "x-requiretoken" to "false",
                "oauth" to "false",
            ) + LynkCoSign.nativeAppHeaders(deviceId)
            val res = transport.execute(HttpRequest("GET", url(path, query), headers, null))
            val fail = failure(stage, rid, res)
            if (fail != null) return@guarded fail
            parseTokens(stage, rid, JSONObject(res.body), refreshToken)
        }
    }

    private fun parseTokens(stage: String, rid: String, obj: JSONObject, previousRefresh: String): LynkCoResult<LynkCoTokens> {
        val code = text(obj, "code") ?: ""
        if (code != "success") return LynkCoResult.Err(businessError(stage, code, rid))
        val dto = obj.optJSONObject("data")?.optJSONObject("centerTokenDto")
            ?: return protocol(stage, rid)
        val token = text(dto, "token")?.takeIf { it.isNotBlank() } ?: return protocol(stage, rid)
        val refresh = text(dto, "refreshToken")?.takeIf { it.isNotBlank() } ?: previousRefresh
        return LynkCoResult.Ok(
            LynkCoTokens(
                token = token,
                refreshToken = refresh,
                expireAt = parseExpiryMs(dto.opt("expireAt")),
                refreshExpireAt = parseExpiryMs(dto.opt("refreshExpireAt")),
            ),
        )
    }

    private fun failure(stage: String, rid: String, res: HttpResponse): LynkCoResult.Err? {
        if (res.status !in 200..299) return LynkCoResult.Err(statusError(stage, res.status, rid))
        val obj = runCatching { JSONObject(res.body) }.getOrNull()
            ?: return LynkCoResult.Err(protocol(stage, rid).error)
        val code = text(obj, "code") ?: ""
        if (code == "success") return null
        return LynkCoResult.Err(businessError(stage, code, rid))
    }

    private fun statusError(stage: String, status: Int, rid: String): LynkCoError = when (status) {
        401, 403 -> LynkCoError(stage, LynkCoErrorKind.ACCOUNT, status.toString(), "登录已失效，请重新登录", rid)
        else -> LynkCoError(stage, LynkCoErrorKind.SERVICE, status.toString(), "服务暂不可用，请稍后重试", rid)
    }

    private fun businessError(stage: String, code: String, rid: String): LynkCoError {
        val public = publicCode(code)
        val account = looksLikeAccountCode(public)
        return LynkCoError(
            stage = stage,
            kind = if (account) LynkCoErrorKind.ACCOUNT else LynkCoErrorKind.SERVICE,
            code = public,
            hint = if (account) "登录已失效，请重新登录" else "服务返回错误，请稍后重试",
            requestId = rid,
        )
    }

    private fun protocol(stage: String, rid: String): LynkCoResult.Err =
        LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.PROTOCOL, hint = "响应无法识别，请稍后重试", requestId = rid))

    private fun missingSecrets(stage: String, rid: String): LynkCoResult.Err =
        LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.INPUT, hint = "请先填写并保存签名配置", requestId = rid))

    private suspend fun <T> guarded(stage: String, rid: String, block: suspend () -> LynkCoResult<T>): LynkCoResult<T> =
        try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: InterruptedIOException) {
            LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.TIMEOUT, hint = "本地超时，请检查网络后重试", requestId = rid))
        } catch (e: IOException) {
            LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.NETWORK, hint = "网络不可用，请检查网络后重试", requestId = rid))
        } catch (e: Exception) {
            LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.UNKNOWN, hint = "请求异常，请稍后重试", requestId = rid))
        }

    private fun url(path: String, query: Map<String, String>): String {
        if (query.isEmpty()) return base + path
        return base + path + "?" + query.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun text(o: JSONObject?, key: String): String? =
        if (o == null || !o.has(key) || o.isNull(key)) null else o.optString(key)

    private fun publicCode(raw: String): String? =
        raw.trim().takeIf { it.isNotEmpty() && it.length <= 40 && it.all { c -> c.isLetterOrDigit() || c in "_.:-" } }

    private fun looksLikeAccountCode(code: String?): Boolean {
        val c = code?.lowercase(Locale.ROOT) ?: return false
        return "token" in c || "login" in c || c == "401" || c == "403"
    }
}

internal fun parseExpiryMs(value: Any?): Long? {
    val text = value?.toString()?.trim() ?: return null
    if (text.isEmpty() || text == "null") return null
    val number = text.toDoubleOrNull() ?: return null
    if (number <= 0) return null
    return if (number < 10_000_000_000.0) (number * 1000).toLong() else number.toLong()
}
