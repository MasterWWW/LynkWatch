package dev.lynkco.probe.data.remote.gric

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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * C07：分账号复用有效 GRIC 授权、按请求有限重试、换取次数的窗口恢复。
 * 全部为合成传输，非真实云端。
 */
class GricAuthTest {
    private var now = 1_700_000_000_000L
    private val gric = GricSecrets(
        gricSecret = "fixture", lynkcoAppsecret = "fixture",
        vehicleAesKey = "x".repeat(16), vehicleAesIv = "y".repeat(16),
    )
    private val app = LynkCoSecrets(appKey = "k", appSecret = "s", appCode = "c", loginAppCode = "l")

    private class Fake : HttpTransport {
        var accessCode = 0
        var token = 0
        var failToken = 0
        override fun execute(request: HttpRequest): HttpResponse {
            if (request.url.contains("access-code")) {
                accessCode++
                return HttpResponse(200, """{"data":{"accessCode":"ac-$accessCode"}}""")
            }
            if (request.url.contains("favorite-vehicles")) return HttpResponse(200, """{"code":0,"data":[]}""")
            if (request.method == "POST") {
                token++
                if (failToken > 0) { failToken--; throw IOException("synthetic network down") }
                return HttpResponse(200, """{"code":"0","data":{"token":"jwt-$token"}}""")
            }
            return HttpResponse(200, """{"code":0,"data":[]}""")
        }
    }

    private fun api(t: HttpTransport, budget: Int = 6) =
        GricApi(secrets = { gric }, transport = t, appSecrets = { app }, clock = { now }, jwtIssueBudget = budget)

    @Test fun c07RepeatedListReadsReusePerAccountAuth() = runBlocking {
        val tr = Fake()
        val g = api(tr)
        val first = g.ensureAuth("1001", "tok", "dev")
        assertTrue(first is LynkCoResult.Ok)
        repeat(9) { assertEquals("jwt-1", (g.ensureAuth("1001", "tok", "dev") as LynkCoResult.Ok).value) }
        assertEquals(1, tr.accessCode); assertEquals(1, tr.token)
    }

    @Test fun c07ConsecutiveListReadsDoNotExhaustBudget() = runBlocking {
        val tr = Fake()
        val g = api(tr)
        repeat(8) {
            val a = g.ensureAuth("1001", "tok", "dev") as LynkCoResult.Ok
            assertTrue(g.favoriteVehicles(a.value, "dev") is LynkCoResult.Ok)
        }
        assertEquals(1, tr.accessCode); assertEquals(1, tr.token)
    }

    @Test fun c07TransientFailureRetriedWithinRequestThenOk() = runBlocking {
        val tr = Fake().also { it.failToken = 1 }
        val r = api(tr).ensureAuth("1001", "tok", "dev")
        assertTrue(r is LynkCoResult.Ok)
        assertEquals(2, tr.token)   // 第 1 次 IOException→NETWORK → 同请求重试 1 次成功
        assertEquals(2, tr.accessCode)
    }

    @Test fun c07TransientExhaustedThenNextRequestRecovers() = runBlocking {
        val tr = Fake().also { it.failToken = 2 }
        val g = api(tr)
        val first = g.ensureAuth("1001", "tok", "dev")
        assertTrue(first is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.NETWORK, (first as LynkCoResult.Err).error.kind)
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Ok)
    }

    @Test fun c07AccountSwitchUsesSeparateAuth() = runBlocking {
        val tr = Fake()
        val g = api(tr)
        val a1 = g.ensureAuth("1001", "tok", "dev") as LynkCoResult.Ok
        val b1 = g.ensureAuth("1002", "tok", "dev") as LynkCoResult.Ok
        assertNotEquals(a1.value, b1.value)
        assertEquals(2, tr.token)
        val a2 = g.ensureAuth("1001", "tok", "dev") as LynkCoResult.Ok
        assertEquals(a1.value, a2.value); assertEquals(2, tr.token)
    }

    @Test fun c07JwtBudgetRecoversAfterWindow() = runBlocking {
        val tr = Fake()
        val g = GricApi(secrets = { gric }, transport = tr, appSecrets = { app }, clock = { now },
            jwtIssueBudget = 2, jwtWindowMs = 600_000L)
        assertTrue(g.getGricJwt("a", "d") is LynkCoResult.Ok)
        assertTrue(g.getGricJwt("a", "d") is LynkCoResult.Ok)
        val blocked = g.getGricJwt("a", "d")
        assertTrue(blocked is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.SERVICE, (blocked as LynkCoResult.Err).error.kind)
        now += 600_000L
        assertTrue(g.getGricJwt("a", "d") is LynkCoResult.Ok)
    }

    @Test fun c07ClearAuthForcesReauthorization() = runBlocking {
        val tr = Fake()
        val g = api(tr)
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Ok)
        g.clearAuth("1001")
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Ok)
        assertEquals(2, tr.token)
    }

    // ---- peer S2 5.5 修复后追加：预算按账号独立 + 失败不消耗预算 ----
    @Test fun c07PerAccountBudgetIsIndependent() = runBlocking {
        val tr = Fake()
        val g = api(tr, 2)
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Ok); g.clearAuth("1001")
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Ok); g.clearAuth("1001")
        val blocked = g.ensureAuth("1001", "tok", "dev")
        assertTrue(blocked is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.SERVICE, (blocked as LynkCoResult.Err).error.kind)
        assertTrue(g.ensureAuth("1002", "tok", "dev") is LynkCoResult.Ok)
    }

    @Test fun c07FailuresDoNotConsumeBudget() = runBlocking {
        val tr = Fake().also { it.failToken = 4 }
        val g = api(tr, 2)
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Err)
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Err)
        assertTrue(g.ensureAuth("1001", "tok", "dev") is LynkCoResult.Ok)
    }

}