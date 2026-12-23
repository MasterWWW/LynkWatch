package dev.lynkco.probe.data.remote.usp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UspResultTest {
    private fun kindOf(status: Int, body: String): UspErrorKind =
        (UspEnvelope.classify(status, body, "车况", "r1") as UspResult.Err).error.kind

    @Test fun httpAccountAndServiceAreSeparated() {
        assertEquals(UspErrorKind.ACCOUNT, kindOf(401, "{}"))
        assertEquals(UspErrorKind.ACCOUNT, kindOf(403, "{}"))
        assertEquals(UspErrorKind.HTTP, kindOf(500, "{}"))
    }

    @Test fun nonJsonAndMissingDataAreSeparated() {
        assertEquals(UspErrorKind.NON_JSON, kindOf(200, "not-json"))
        assertEquals(UspErrorKind.MISSING_FIELD, kindOf(200, "{\"code\":\"success\",\"data\":null}"))
    }

    @Test fun gatewayRejectionBusyAndBusinessFailureDiffer() {
        val busy = UspEnvelope.classify(200, "{\"code\":\"500\",\"message\":\"已有指令在执行\"}", "车控", "r")
        assertTrue(busy is UspResult.Err && busy.error.kind == UspErrorKind.GATEWAY_REJECTED && busy.error.code == "BUSY")
        val biz = UspEnvelope.classify(200, "{\"code\":\"EX-01\",\"message\":\"参数错误\"}", "车控", "r")
        assertTrue(biz is UspResult.Err && biz.error.kind == UspErrorKind.BUSINESS_FAILED)
        val ok = UspEnvelope.classify(200, "{\"code\":\"success\",\"data\":{\"x\":1}}", "车况", "r")
        assertTrue(ok is UspResult.Ok)
    }

    @Test fun accountErrorMapsToAccountAndNotToProtocol() {
        val e = UspEnvelope.classify(401, "", "车况", "r") as UspResult.Err
        assertEquals("r", e.error.requestId)
        assertTrue(e.error.hint.contains("重新登录"))
    }
}
