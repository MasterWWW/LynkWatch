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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 黄金向量来自 LynkCoHelper/lynkco_common.py 的 build_native_signature / build_ios_signature
// （固定 nonce、timestamp 与测试密钥后，用 Python 参考实现生成的输出）。
class LynkCoSignTest {
    private val stamp = LynkCoSign.Stamp("00000000-0000-4000-8000-000000000001", 1700000000123L)
    private val appKey = "golden-app-key"
    private val appSecret = "golden-app-secret"

    private fun kotlin() = LynkCoSign

    @Test fun gmtDateMatchesPython() {
        assertEquals("Tue, 14 Nov 2023 22:13:20 GMT", LynkCoSign.gmtDate(1700000000123L))
    }

    @Test fun nativeGetSecurityConfigMatchesReference() {
        val got = LynkCoSign.nativeHeaders(
            appKey, appSecret, "golden-login-app-code",
            "GET", "/auth/v1/security/config", mapOf("type" to "GEE_TEST_V4"),
            accept = "application/json; charset=utf-8",
            contentType = "application/x-www-form-urlencoded; charset=utf-8",
            stamp = stamp,
        )
        assertEquals(
            mapOf(
            "accept" to "application/json; charset=utf-8",
            "content-type" to "application/x-www-form-urlencoded; charset=utf-8",
            "date" to "Tue, 14 Nov 2023 22:13:20 GMT",
            "x-ca-appcode" to "golden-login-app-code",
            "x-ca-key" to "golden-app-key",
            "x-ca-nonce" to "00000000-0000-4000-8000-000000000001",
            "x-ca-signature" to "5iPgjDGfep2K+dJuTmACmz/npaFmWvC/Jk87moxoNtA=",
            "x-ca-signature-headers" to "x-ca-appcode,x-ca-nonce,x-ca-key,x-ca-timestamp",
            "x-ca-timestamp" to "1700000000123",
            ),
            got,
        )
    }

    @Test fun nativeValidateGeetestMatchesReference() {
        val body = """{"passToken":"golden-pass-token","lotNumber":"golden-lot","genTime":"1700000000","captchaOutput":"golden-output","scene":"mobileLoginSendsms"}""".toByteArray(Charsets.UTF_8)
        val got = LynkCoSign.nativeHeaders(
            appKey, appSecret, "golden-login-app-code",
            "POST", "/auth/v1/security/geeTestV4/validate", emptyMap(),
            accept = "application/json; charset=utf-8",
            contentType = "application/json; charset=utf-8",
            body = body, stamp = stamp,
        )
        assertEquals(
            mapOf(
            "accept" to "application/json; charset=utf-8",
            "content-md5" to "orbIkSq0xzywb/aj1LUbdw==",
            "content-type" to "application/json; charset=utf-8",
            "date" to "Tue, 14 Nov 2023 22:13:20 GMT",
            "x-ca-appcode" to "golden-login-app-code",
            "x-ca-key" to "golden-app-key",
            "x-ca-nonce" to "00000000-0000-4000-8000-000000000001",
            "x-ca-signature" to "IienN8lR4hKUuHmnQbtIBB6JVymOUHqSwjZTrocpEfc=",
            "x-ca-signature-headers" to "x-ca-appcode,x-ca-nonce,x-ca-key,x-ca-timestamp",
            "x-ca-timestamp" to "1700000000123",
            ),
            got,
        )
        assertEquals("orbIkSq0xzywb/aj1LUbdw==", LynkCoSign.md5Base64(body))
    }

    @Test fun iosSendSmsMatchesReference() {
        val body = """{"mobile":"13800138000","challenge":"golden-certify"}""".toByteArray(Charsets.UTF_8)
        val got = LynkCoSign.iosHeaders(
            appKey, appSecret, "POST", "/auth/login/sliding/sendSms", emptyMap(),
            accept = "application/json", contentType = "application/json; charset=UTF-8",
            body = body, stamp = stamp,
        )
        assertEquals(
            mapOf(
            "X-Ca-Key" to "golden-app-key",
            "X-Ca-Nonce" to "00000000-0000-4000-8000-000000000001",
            "X-Ca-Signature-Method" to "HmacSHA256",
            "X-Ca-Timestamp" to "1700000000123",
            "X-Ca-Version" to "1",
            "accept" to "application/json",
            "content-md5" to "KeNJR1V7c2TO1NoeRU46dQ==",
            "content-type" to "application/json; charset=UTF-8",
            "date" to "Tue, 14 Nov 2023 22:13:20 GMT",
            "token" to "",
            "x-ca-signature" to "YmyY2YwJKb860oA09nMMg63/rjywDUtc1DuIVrjYPXI=",
            "x-ca-signature-headers" to "X-Ca-Key,X-Ca-Nonce,X-Ca-Signature-Method,X-Ca-Timestamp,X-Ca-Version,token",
            ),
            got,
        )
    }

    @Test fun iosMobileCodeLoginMatchesReference() {
        val query = mapOf(
            "deviceType" to "IOS",
            "appVersion" to "4.2.8",
            "hardwareDeviceId" to "golden-device-id",
            "mobile" to "13800138000",
            "deviceModel" to "iPhone 15 Pro",
            "verificationCode" to "123456",
        )
        val got = LynkCoSign.iosHeaders(
            appKey, appSecret, "POST", "/auth/login/mobileCodeLogin", query,
            accept = "application/json", contentType = "application/json; charset=UTF-8",
            body = "{}".toByteArray(Charsets.UTF_8), stamp = stamp,
        )
        assertEquals(
            mapOf(
            "X-Ca-Key" to "golden-app-key",
            "X-Ca-Nonce" to "00000000-0000-4000-8000-000000000001",
            "X-Ca-Signature-Method" to "HmacSHA256",
            "X-Ca-Timestamp" to "1700000000123",
            "X-Ca-Version" to "1",
            "accept" to "application/json",
            "content-md5" to "mZFLkyvTelC5g8XnyQrpOw==",
            "content-type" to "application/json; charset=UTF-8",
            "date" to "Tue, 14 Nov 2023 22:13:20 GMT",
            "token" to "",
            "x-ca-signature" to "xZB1MxVMsoi0ywz2v/YbtTgyGkSdcFgZ+k/KA1ukJAw=",
            "x-ca-signature-headers" to "X-Ca-Key,X-Ca-Nonce,X-Ca-Signature-Method,X-Ca-Timestamp,X-Ca-Version,token",
            ),
            got,
        )
    }

    @Test fun iosUserInfoMatchesReference() {
        val got = LynkCoSign.iosHeaders(
            appKey, appSecret, "GET", "/auth/user/info", emptyMap(),
            accept = "application/json", contentType = "application/json; charset=UTF-8",
            token = "bearer-golden-token", stamp = stamp,
        )
        assertEquals(
            mapOf(
            "X-Ca-Key" to "golden-app-key",
            "X-Ca-Nonce" to "00000000-0000-4000-8000-000000000001",
            "X-Ca-Signature-Method" to "HmacSHA256",
            "X-Ca-Timestamp" to "1700000000123",
            "X-Ca-Version" to "1",
            "accept" to "application/json",
            "content-type" to "application/json; charset=UTF-8",
            "date" to "Tue, 14 Nov 2023 22:13:20 GMT",
            "token" to "bearer-golden-token",
            "x-ca-signature" to "LAjHgF6lVdagiCUEIbs+lFQV0rkQgycYdagxzh0yzl0=",
            "x-ca-signature-headers" to "X-Ca-Key,X-Ca-Nonce,X-Ca-Signature-Method,X-Ca-Timestamp,X-Ca-Version,token",
            ),
            got,
        )
    }

    @Test fun iosRefreshSignatureMatchesReference() {
        val got = LynkCoSign.iosHeaders(
            appKey, appSecret, "GET", "/auth/login/refresh",
            mapOf("deviceId" to "golden-device-id", "refreshToken" to "golden-refresh"),
            accept = "application/json", contentType = "application/json; charset=UTF-8",
            token = "", stamp = stamp,
        )
        assertEquals(
            mapOf(
            "X-Ca-Key" to "golden-app-key",
            "X-Ca-Nonce" to "00000000-0000-4000-8000-000000000001",
            "X-Ca-Signature-Method" to "HmacSHA256",
            "X-Ca-Timestamp" to "1700000000123",
            "X-Ca-Version" to "1",
            "accept" to "application/json",
            "content-type" to "application/json; charset=UTF-8",
            "date" to "Tue, 14 Nov 2023 22:13:20 GMT",
            "token" to "",
            "x-ca-signature" to "3t3cMMdkAChKLp44JF3rASIPzeOuZPFr1txW0EluZJc=",
            "x-ca-signature-headers" to "X-Ca-Key,X-Ca-Nonce,X-Ca-Signature-Method,X-Ca-Timestamp,X-Ca-Version,token",
            ),
            got,
        )
    }

    @Test fun nativeAppHeadersCarryDeviceAndToken() {
        val plain = LynkCoSign.nativeAppHeaders("dev-1")
        assertEquals("CA_iOS_SDK_2.0", plain["User-Agent"])
        assertEquals("dev-1", plain["gl_dev_id"])
        assertEquals("4.2.8", plain["appVersionCode"])
        assertEquals("40208072", plain["appVersionName"])
        val withToken = LynkCoSign.nativeAppHeaders("dev-1", token = "bearer-t")
        assertEquals("bearer-t", withToken["svcsid"])
        assertTrue(withToken.keys.containsAll(plain.keys))
    }

    @Test fun emptyQueryIsNotAppendedToSignatureText() {
        val a = LynkCoSign.stringToSign("GET", "a", "", "c", "d", emptyList(), "/p", emptyMap())
        val b = LynkCoSign.stringToSign("GET", "a", "", "c", "d", emptyList(), "/p", mapOf("x" to ""))
        assertEquals(a, b)
    }
}

