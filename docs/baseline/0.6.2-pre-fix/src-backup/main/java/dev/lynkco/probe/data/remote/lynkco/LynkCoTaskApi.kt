package dev.lynkco.probe.data.remote.lynkco
import dev.lynkco.probe.domain.usecase.ShareFlow
import dev.lynkco.probe.domain.model.TaskArticle
import dev.lynkco.probe.domain.model.SignReward
import dev.lynkco.probe.domain.model.SignInfo
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpTransport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URLEncoder
import java.util.Locale

/**
 * 领克任务接口（签到 / 分享 / 积分）：逐项对照 lynkco-api.js。
 * 只读自动重放由 LynkCoSession.authorized 包裹；写操作（签到、分享上报）绝不经闭包自动重试。
 */
class LynkCoTaskApi(
    private val secrets: () -> LynkCoSecrets?,
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newRequestId: () -> String = { "T" + java.util.UUID.randomUUID().toString().take(6) },
) {
    private val base = "https://app-api-gw-toc.lynkco.com"

    private fun signHeaders(
        s: LynkCoSecrets, method: String, path: String, token: String, deviceId: String,
        body: ByteArray? = null, share: Boolean = false, extra: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val value = LynkCoSign.iosHeaders(
            s.appKey, s.appSecret, method, path, emptyMap(),
            accept = "application/json; charset=UTF-8", contentType = "application/json; charset=UTF-8",
            body = body, token = token, stamp = LynkCoSign.stamp(clock),
        )
        val out = LinkedHashMap(value)
        out["ca_version"] = "1"
        if (share) {
            out["x-requiretoken"] = "false"
            out.putAll(LynkCoSign.nativeAppHeaders(deviceId, token = token))
            out["Origin"] = "https://h5.lynkco.cn"
            out["Referer"] = "https://h5.lynkco.cn/"
        } else {
            out["x-requiretoken"] = "false"
            out.putAll(LynkCoSign.nativeAppHeaders(deviceId))
        }
        out.putAll(extra)
        return out
    }

    private suspend fun call(stage: String, build: () -> HttpRequest): LynkCoResult<JSONObject> {
        val rid = newRequestId()
        return try {
            withContext(Dispatchers.IO) {
                val res: HttpResponse = transport.execute(build())
                val obj = runCatching { JSONObject(res.body) }.getOrNull()
                val e = failure(stage, res.status, res.body, rid)
                if (e != null) return@withContext e
                if (obj == null) return@withContext LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.PROTOCOL, hint = "响应无法识别", requestId = rid))
                LynkCoResult.Ok(obj)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: InterruptedIOException) { LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.TIMEOUT, hint = "本地超时", requestId = rid)) }
        catch (e: IOException) { LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.NETWORK, hint = "网络不可用", requestId = rid)) }
        catch (e: Exception) { LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.UNKNOWN, hint = "请求异常", requestId = rid)) }
    }

    private fun failure(stage: String, status: Int, body: String, rid: String): LynkCoResult.Err? {
        if (status == 401 || status == 403) return LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.ACCOUNT, status.toString(), "登录已失效，请重新登录", rid))
        if (status !in 200..299) return LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.SERVICE, status.toString(), "服务暂不可用", rid))
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.PROTOCOL, hint = "响应无法识别", requestId = rid))
        val ok = o.optBoolean("success", false) || o.optString("code") in setOf("200", "success")
        if (!ok) return LynkCoResult.Err(LynkCoError(stage, LynkCoErrorKind.SERVICE, o.optString("code").takeIf { it.isNotBlank() }, "服务返回错误", rid))
        return null
    }

    private fun text(o: JSONObject?, k: String): String? = if (o == null || !o.has(k) || o.isNull(k)) null else o.optString(k)

    suspend fun querySignInfo(deviceId: String, token: String): LynkCoResult<SignInfo> {
        val s = secrets() ?: return LynkCoResult.Err(LynkCoError("签到状态", LynkCoErrorKind.INPUT, hint = "请先填写并保存签名配置"))
        val path = "/up/api/v1/user/sign/day/info"
        val r = call("签到状态") { HttpRequest("GET", base + path, signHeaders(s, "GET", path, token, deviceId), null) }
        if (r is LynkCoResult.Err) return r
        val data = (r as LynkCoResult.Ok).value.optJSONObject("data")
        val raw = text(data, "signStatus")
        val signed = raw == "1" || raw == "1.0"
        var days: Int? = null
        try {
            val cp = "/up/api/v1/userReward/getContinueDaysAndSignCard"
            val cr = call("连续天数") { HttpRequest("GET", base + cp, signHeaders(s, "GET", cp, token, deviceId), null) }
            if (cr is LynkCoResult.Ok) days = text(cr.value.optJSONObject("data"), "continueDays")?.toIntOrNull()
        } catch (_: Exception) {}
        return LynkCoResult.Ok(SignInfo(signed, days))
    }

    suspend fun doSign(deviceId: String, token: String): LynkCoResult<SignReward> {
        val s = secrets() ?: return LynkCoResult.Err(LynkCoError("签到", LynkCoErrorKind.INPUT, hint = "请先填写并保存签名配置"))
        val path = "/up/api/v1/user/sign/upgrade"
        val body = "{}".toByteArray(Charsets.UTF_8)
        val r = call("签到") { HttpRequest("POST", base + path, signHeaders(s, "POST", path, token, deviceId, body), body) }
        if (r is LynkCoResult.Err) return r
        val d = (r as LynkCoResult.Ok).value.optJSONObject("data")
        return LynkCoResult.Ok(SignReward(text(d, "rewardEnergyNumber")?.toIntOrNull()))
    }

    suspend fun getEnergy(deviceId: String, token: String): LynkCoResult<Int> {
        val s = secrets() ?: return LynkCoResult.Err(LynkCoError("积分", LynkCoErrorKind.INPUT, hint = "请先填写并保存签名配置"))
        val path = "/app/energy/myEnergy"
        val r = call("积分") { HttpRequest("GET", base + path, signHeaders(s, "GET", path, token, deviceId), null) }
        if (r is LynkCoResult.Err) return r
        val p = text((r as LynkCoResult.Ok).value.optJSONObject("data"), "point")?.toIntOrNull()
            ?: return LynkCoResult.Err(LynkCoError("积分", LynkCoErrorKind.PROTOCOL, hint = "未读到积分"))
        return LynkCoResult.Ok(p)
    }

    suspend fun getLatestArticle(deviceId: String, token: String): LynkCoResult<TaskArticle?> {
        val s = secrets() ?: return LynkCoResult.Err(LynkCoError("探索广场", LynkCoErrorKind.INPUT, hint = "请先填写并保存签名配置"))
        val path = "/app/explore/home-page/square/index2"
        for (page in 1..5) {
            val body = ("{\"dynamicSort\":\"new\",\"uniqueId\":\"\",\"refreshType\":\"MORE\",\"pageNo\":" + page + "}").toByteArray(Charsets.UTF_8)
            val r = call("探索广场") { HttpRequest("POST", base + path, signHeaders(s, "POST", path, token, deviceId, body, share = true), body) }
            if (r is LynkCoResult.Ok) {
                ShareFlow.articleIdOf(r.value)?.let { return LynkCoResult.Ok(it) }
            }
        }
        return LynkCoResult.Ok(null)
    }

    suspend fun getShareCode(deviceId: String, token: String, articleId: String): LynkCoResult<String> {
        val s = secrets() ?: return LynkCoResult.Err(LynkCoError("分享码", LynkCoErrorKind.INPUT, hint = "请先填写并保存签名配置"))
        val path = "/app/v1/task/getShareCode"
        val risk = JSONObject().put("openTimeStamp", "2026-12-22 12:00:00").put("shareContentType", 1)
            .put("shareContentURL", ShareFlow.shareUrl(articleId)).toString()
        val sweet = JSONObject().put("osVersion", "27.0.1").put("platform", "ios").put("os", "iOS")
            .put("brand", "Apple").put("model", "iPhone 15 Pro").put("appVersion", LynkCoSign.APP_VERSION)
            .put("geelyDeviceId", deviceId).put("deviceUUID", deviceId).put("deviceToken", "").toString()
        val extra = mapOf("risk_type" to "1", "risk_request_info" to risk, "sweet_security_info" to sweet, "os" to "13", "appversion" to LynkCoSign.APP_VERSION)
        val r = call("分享码") { HttpRequest("GET", base + path, signHeaders(s, "GET", path, token, deviceId, share = true, extra = extra), null) }
        if (r is LynkCoResult.Err) return r
        val code = text((r as LynkCoResult.Ok).value, "data")?.takeIf { it.isNotBlank() }
            ?: return LynkCoResult.Err(LynkCoError("分享码", LynkCoErrorKind.SERVICE, hint = "未返回 shareCode"))
        return LynkCoResult.Ok(code)
    }

    suspend fun shareReporting(deviceId: String, token: String, shareCode: String, articleId: String): LynkCoResult<Boolean> {
        val s = secrets() ?: return LynkCoResult.Err(LynkCoError("分享上报", LynkCoErrorKind.INPUT, hint = "请先填写并保存签名配置"))
        val path = "/app/v1/task/shareReporting"
        val q = "?shareCode=" + URLEncoder.encode(shareCode, "UTF-8")
        val body = JSONObject().put("businessNo", articleId)
            .put("eventData", JSONObject().put("firstClassification", "文章").put("secondClassification", ""))
            .toString().toByteArray(Charsets.UTF_8)
        val r = call("分享上报") { HttpRequest("POST", base + path + q, signHeaders(s, "POST", path, token, deviceId, body, share = true), body) }
        if (r is LynkCoResult.Ok) return LynkCoResult.Ok(true)
        val e = (r as LynkCoResult.Err).error
        return if (ShareFlow.isIdempotentMessage(e.hint) || ShareFlow.isIdempotentMessage(e.code)) LynkCoResult.Ok(true) else r
    }
}
