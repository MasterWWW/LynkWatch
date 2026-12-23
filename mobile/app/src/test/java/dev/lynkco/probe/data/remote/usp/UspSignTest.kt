package dev.lynkco.probe.data.remote.usp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UspSignTest {
    private val body = "{\"a\":1,\"msg\":\"中文\"}".toByteArray(Charsets.UTF_8)
    private val stsExpected = "POST\napplication/json\nqfKkrtA5vOVv61/+YFFkFQ==\napplication/json; charset=UTF-8\nTue, 14 Nov 2023 22:13:20 GMT\nx-ca-key:test-app-key\nx-ca-nonce:fixed-nonce-1\nx-ca-timestamp:1700000000000\n/api/v1/uspAggregation/queryVehicleState"

    @Test fun gmtDateUsesUtcRfc1123() {
        assertEquals("Tue, 14 Nov 2023 22:13:20 GMT", UspSign.gmtDate(1700000000000L))
    }

    @Test fun md5MatchesIndependentVector() {
        assertEquals("qfKkrtA5vOVv61/+YFFkFQ==", UspSign.md5Base64(body))
    }

    @Test fun stringToSignMatchesIndependentVector() {
        assertEquals(stsExpected, UspSign.stringToSign("application/json", "qfKkrtA5vOVv61/+YFFkFQ==",
            "application/json; charset=UTF-8", "Tue, 14 Nov 2023 22:13:20 GMT",
            "test-app-key", "fixed-nonce-1", "1700000000000", "/api/v1/uspAggregation/queryVehicleState"))
    }

    @Test fun hmacMatchesIndependentVector() {
        assertEquals("rr/HiL5xMuxJiwXsY3vQIC3Pvr7hXH7FA8LVtJwU7rA=", UspSign.hmacSha256Base64("test-secret", stsExpected))
    }

    @Test fun headersCarryAllRequiredFieldsAndSignature() {
        val h = UspSign.buildHeaders("/api/v1/uspAggregation/queryVehicleState", body, "test-app-key",
            "test-secret", "appcode-x", "stage-x", "tok-x", "device-x", UspSign.Stamp("fixed-nonce-1", 1700000000000L))
        assertEquals("application/json", h["Accept"])
        assertEquals("application/json; charset=UTF-8", h["Content-Type"])
        assertEquals("Tue, 14 Nov 2023 22:13:20 GMT", h["Date"])
        assertEquals("qfKkrtA5vOVv61/+YFFkFQ==", h["Content-MD5"])
        assertEquals("HmacSHA256", h["x-ca-signature-method"])
        assertEquals("x-ca-key,x-ca-nonce,x-ca-timestamp", h["x-ca-signature-headers"])
        assertEquals("rr/HiL5xMuxJiwXsY3vQIC3Pvr7hXH7FA8LVtJwU7rA=", h["x-ca-signature"])
        assertEquals("appcode-x", h["x-ca-appcode"]); assertEquals("stage-x", h["x-ca-stage"])
        assertEquals("1", h["ca_version"]); assertEquals("tok-x", h["token"])
        assertEquals("CA_iOS_SDK_2.0", h["User-Agent"]); assertEquals("device-x", h["gl_dev_id"])
    }

    @Test fun pathOrBodyChangeChangesSignature() {
        val a = UspSign.hmacSha256Base64("test-secret", UspSign.stringToSign("application/json", UspSign.md5Base64(body),
            "application/json; charset=UTF-8", "Tue, 14 Nov 2023 22:13:20 GMT", "k", "n", "1", "/a"))
        val b = UspSign.hmacSha256Base64("test-secret", UspSign.stringToSign("application/json", UspSign.md5Base64(body),
            "application/json; charset=UTF-8", "Tue, 14 Nov 2023 22:13:20 GMT", "k", "n", "1", "/b"))
        assertNotEquals(a, b)
        assertTrue(UspSign.stringToSign("application/json", "", "", "", "", "", "", "/x").endsWith("\n/x"))
    }
}
