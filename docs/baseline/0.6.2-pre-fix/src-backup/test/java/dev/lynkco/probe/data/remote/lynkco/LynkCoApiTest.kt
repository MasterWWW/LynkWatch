package dev.lynkco.probe.data.remote.lynkco

import dev.lynkco.probe.core.common.*
import dev.lynkco.probe.core.network.*
import dev.lynkco.probe.core.security.*
import dev.lynkco.probe.domain.model.*
import dev.lynkco.probe.domain.usecase.*
import dev.lynkco.probe.data.repository.*
import dev.lynkco.probe.data.local.*
import dev.lynkco.probe.data.remote.lynkco.*
import dev.lynkco.probe.data.remote.gric.*
import dev.lynkco.probe.data.watch.*
import dev.lynkco.probe.app.di.*
import dev.lynkco.probe.feature.auth.*
import dev.lynkco.probe.feature.watch.*

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

private class FakeTransport(vararg responses: HttpResponse) : HttpTransport {
    val requests = mutableListOf<HttpRequest>()
    private val queue = ArrayDeque(responses.toList())
    var throwOnNext: Exception? = null

    override fun execute(request: HttpRequest): HttpResponse {
        requests += request
        throwOnNext?.let { throwOnNext = null; throw it }
        return queue.removeFirstOrNull() ?: error("no queued response")
    }
}

class LynkCoApiTest {
    private val secrets = LynkCoSecrets("golden-app-key", "golden-app-secret", "golden-app-code", "golden-login-app-code")
    private fun api(t: HttpTransport): LynkCoApi =
        LynkCoApi({ secrets }, t, clock = { 1700000000123L }, newRequestId = { "REQ1" })

    private fun ok(body: String) = HttpResponse(200, body)

    @Test fun securityConfigBuildsSignedNativeRequest() = runBlocking {
        val t = FakeTransport(ok("{\"code\":\"success\",\"data\":{\"captchaId\":\"cid-1\",\"apiServer\":\"https://captcha4.geely.com\"}}"))
        val r = api(t).getSecurityConfig("dev-1")
        assertTrue(r is LynkCoResult.Ok)
        val v = (r as LynkCoResult.Ok).value
        assertEquals("cid-1", v.captchaId)
        assertEquals("https://captcha4.geely.com", v.apiServer)
        val req = t.requests.single()
        assertEquals("GET", req.method)
        assertEquals("https://app-services.lynkco.com.cn/auth/v1/security/config?type=GEE_TEST_V4", req.url)
        assertEquals("application/json; charset=utf-8", req.headers["accept"])
        assertEquals("application/x-www-form-urlencoded; charset=utf-8", req.headers["content-type"])
        assertEquals("golden-login-app-code", req.headers["x-ca-appcode"])
        assertEquals("1", req.headers["ca_version"])
        assertEquals("569001643002", req.headers["tenantid"])
        assertEquals("true", req.headers["x-refresh-token"])
        assertEquals("dev-1", req.headers["gl_dev_id"])
        assertEquals("CA_iOS_SDK_2.0", req.headers["User-Agent"])
        assertNotNull(req.headers["x-ca-signature"])
        assertEquals("x-ca-appcode,x-ca-nonce,x-ca-key,x-ca-timestamp", req.headers["x-ca-signature-headers"])
        assertNull(req.body)
    }

    @Test fun securityConfigDefaultsApiServerAndRejectsMissingCaptcha() = runBlocking {
        val t = FakeTransport(ok("{\"code\":\"success\",\"data\":{\"captchaId\":\"cid\"}}"),
            ok("{\"code\":\"success\",\"data\":{}}"))
        val first = api(t).getSecurityConfig("dev")
        assertEquals("https://captcha4.geely.com", (first as LynkCoResult.Ok).value.apiServer)
        val second = api(t).getSecurityConfig("dev")
        assertEquals(LynkCoErrorKind.PROTOCOL, (second as LynkCoResult.Err).error.kind)
    }

    @Test fun validateGeetestSendsReferenceBody() = runBlocking {
        val t = FakeTransport(ok("{\"code\":\"success\",\"data\":{\"certifyId\":\"cert-1\"}}"))
        val g = LynkCoGeetest("golden-lot", "golden-output", "golden-pass-token", "1700000000", "mobileLoginSendsms")
        val r = api(t).validateGeetest("dev", g)
        assertEquals("cert-1", (r as LynkCoResult.Ok).value)
        val req = t.requests.single()
        assertEquals("POST", req.method)
        assertEquals("https://app-services.lynkco.com.cn/auth/v1/security/geeTestV4/validate", req.url)
        assertEquals(
            "{\"passToken\":\"golden-pass-token\",\"lotNumber\":\"golden-lot\",\"genTime\":\"1700000000\",\"captchaOutput\":\"golden-output\",\"scene\":\"mobileLoginSendsms\"}",
            req.body!!.decodeToString(),
        )
        assertEquals("application/json; charset=utf-8", req.headers["content-type"])
        assertEquals("application/json; charset=utf-8", req.headers["accept"])
        assertEquals("569001643002", req.headers["tenantid"])
        assertNotNull(req.headers["content-md5"])
    }

    @Test fun sendLoginSmsUsesIosSignature() = runBlocking {
        val t = FakeTransport(ok("{\"code\":\"success\",\"data\":{}}"))
        val r = api(t).sendLoginSms("dev", "13800138000", "golden-certify")
        assertTrue(r is LynkCoResult.Ok)
        val req = t.requests.single()
        assertEquals("https://app-services.lynkco.com.cn/auth/login/sliding/sendSms", req.url)
        assertEquals("{\"mobile\":\"13800138000\",\"challenge\":\"golden-certify\"}", req.body!!.decodeToString())
        assertEquals("HmacSHA256", req.headers["X-Ca-Signature-Method"])
        assertEquals("1", req.headers["ca_version"])
        assertEquals("dev", req.headers["gl_dev_id"])
        assertEquals("X-Ca-Key,X-Ca-Nonce,X-Ca-Signature-Method,X-Ca-Timestamp,X-Ca-Version,token", req.headers["x-ca-signature-headers"])
        assertNotNull(req.headers["x-ca-signature"])
    }

    @Test fun loginByMobileCodeSendsQueryAndEmptyBody() = runBlocking {
        val body = "{\"code\":\"success\",\"data\":{\"centerTokenDto\":{\"token\":\"tok-1\",\"refreshToken\":\"rt-1\",\"expireAt\":\"1700000000\",\"refreshExpireAt\":1700000000000}}}"
        val t = FakeTransport(ok(body))
        val r = api(t).loginByMobileCode("dev-1", "13800138000", "123456")
        val tokens = (r as LynkCoResult.Ok).value
        assertEquals("tok-1", tokens.token)
        assertEquals("rt-1", tokens.refreshToken)
        assertEquals(1700000000000L, tokens.expireAt)
        assertEquals(1700000000000L, tokens.refreshExpireAt)
        val req = t.requests.single()
        assertTrue(req.url.startsWith("https://app-services.lynkco.com.cn/auth/login/mobileCodeLogin?"))
        assertTrue(req.url.contains("mobile=13800138000"))
        assertTrue(req.url.contains("verificationCode=123456"))
        assertTrue(req.url.contains("deviceModel=iPhone+15+Pro"))
        assertTrue(req.url.contains("hardwareDeviceId=dev-1"))
        assertEquals("{}", req.body!!.decodeToString())
        assertEquals("", req.headers["certifyid"])
        assertEquals("1", req.headers["ca_version"])
    }

    @Test fun getUserInfoSendsBearerToken() = runBlocking {
        val t = FakeTransport(ok("{\"code\":\"success\",\"data\":{\"id\":12345}}"))
        val r = api(t).getUserInfo("dev-1", "tok-1")
        assertEquals("12345", (r as LynkCoResult.Ok).value)
        val req = t.requests.single()
        assertEquals("https://app-services.lynkco.com.cn/auth/user/info", req.url)
        assertEquals("bearer tok-1".replace(" ", ""), req.headers["token"])
        assertEquals("bearer tok-1".replace(" ", ""), req.headers["svcsid"])
        assertEquals("dev-1", req.headers["gl_dev_id"])
    }

    @Test fun httpStatusAndBusinessCodeAreClassifiedWithoutRawBody() = runBlocking {
        val t1 = FakeTransport(HttpResponse(401, "{\"code\":\"whatever\"}"))
        val e1 = (api(t1).loginByMobileCode("d", "1", "2") as LynkCoResult.Err).error
        assertEquals(LynkCoErrorKind.ACCOUNT, e1.kind)
        assertEquals("401", e1.code)

        val t2 = FakeTransport(HttpResponse(500, "server exploded secretstuff"))
        val e2 = (api(t2).getSecurityConfig("d") as LynkCoResult.Err).error
        assertEquals(LynkCoErrorKind.SERVICE, e2.kind)
        assertFalse(e2.toString().contains("secretstuff"))

        val t3 = FakeTransport(ok("{\"code\":\"E1001\",\"message\":\"raw message should not surface\"}"))
        val e3 = (api(t3).sendLoginSms("d", "1", "2") as LynkCoResult.Err).error
        assertEquals(LynkCoErrorKind.SERVICE, e3.kind)
        assertEquals("E1001", e3.code)
        assertFalse(e3.toString().contains("raw message"))

        val t4 = FakeTransport(ok("not json"))
        assertEquals(LynkCoErrorKind.PROTOCOL, (api(t4).getSecurityConfig("d") as LynkCoResult.Err).error.kind)
    }

    @Test fun timeoutAndNetworkAreSeparated() = runBlocking {
        val t1 = FakeTransport()
        t1.throwOnNext = SocketTimeoutException("slow")
        assertEquals(LynkCoErrorKind.TIMEOUT, (api(t1).getSecurityConfig("d") as LynkCoResult.Err).error.kind)
        val t2 = FakeTransport()
        t2.throwOnNext = IOException("down")
        assertEquals(LynkCoErrorKind.NETWORK, (api(t2).getSecurityConfig("d") as LynkCoResult.Err).error.kind)
    }

    @Test fun refreshFallsBackToSignatureWhenAppCodeFails() = runBlocking {
        val fail = ok("{\"code\":\"E_REFRESH\"}")
        val good = ok("{\"code\":\"success\",\"data\":{\"centerTokenDto\":{\"token\":\"tok-2\",\"refreshToken\":\"rt-2\"}}}")
        val t = FakeTransport(fail, good)
        val r = api(t).refresh("rt-1", "dev-1")
        assertEquals("tok-2", (r as LynkCoResult.Ok).value.token)
        assertEquals(2, t.requests.size)
        assertTrue(t.requests[0].headers["Authorization"]!!.startsWith("APPCODE "))
        assertNull(t.requests[0].headers["x-ca-signature"])
        assertTrue(t.requests[1].url.contains("refreshToken=rt-1"))
        assertNotNull(t.requests[1].headers["x-ca-signature"])
        assertEquals("false", t.requests[1].headers["x-requiretoken"])
    }

    @Test fun wrongVerificationCodeIsReportedWithoutRawMessage() = runBlocking {
        val t = FakeTransport(ok("{\"code\":\"MOBILE_CODE_ERROR\",\"message\":\"验证码错误，请重新输入\"}"))
        val e = (api(t).loginByMobileCode("d", "13800138000", "000000") as LynkCoResult.Err).error
        assertEquals(LynkCoErrorKind.SERVICE, e.kind)
        assertEquals("MOBILE_CODE_ERROR", e.code)
        assertFalse(e.toString().contains("验证码错误"))
        assertEquals("REQ1", e.requestId)
    }

    @Test fun parseExpiryMsMatchesServerRules() {
        assertEquals(1700000000000L, parseExpiryMs("1700000000"))
        assertEquals(1700000000000L, parseExpiryMs(1700000000000L))
        assertNull(parseExpiryMs(null))
        assertNull(parseExpiryMs(""))
        assertNull(parseExpiryMs("0"))
        assertNull(parseExpiryMs("-5"))
        assertNull(parseExpiryMs("abc"))
    }
}
