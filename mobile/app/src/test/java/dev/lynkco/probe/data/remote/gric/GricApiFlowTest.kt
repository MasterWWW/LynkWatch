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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B02：用「生产 GricApi + 假传输层」走完整授权链路（不是替换整个 VehicleGateway）。
 * 授权 access-code → GRIC JWT → 车辆列表 → 车辆详情 → 车辆状态；外加缺配置停止、401/403、JWT 换取上限。
 * 合成响应只用于离线验证，不代表真实接口结果。
 */
class GricApiFlowTest {
    private val gric = GricSecrets(
        gricSecret = "fixture-gric-secret",
        lynkcoAppsecret = "fixture-appsecret",
        vehicleAesKey = "x".repeat(16),
        vehicleAesIv = "y".repeat(16),
    )
    private val app = LynkCoSecrets(appKey = "fixture-key", appSecret = "fixture-secret", appCode = "fixture-code", loginAppCode = "fixture-login-code")

    private class Router : HttpTransport {
        val calls = ArrayList<HttpRequest>()
        var forceStatus = 200
        override fun execute(request: HttpRequest): HttpResponse {
            calls += request
            if (forceStatus != 200) return HttpResponse(forceStatus, "{}")
            val body = when {
                request.url.contains("access-code") -> """{"data":{"accessCode":"ac-1"}}"""
                request.url.contains("favorite-vehicles") -> """{"code":0,"data":[{"vin":"LSVAA4187N2188881","seriesCode":"S1","plateNo":"沪A11111","modelName":"X300","defaultCarFlag":true}]}"""
                request.url.contains("vehicle-detail") -> """{"code":"0","data":{}}"""
                request.url.contains("status/latest") -> """{"data":{"batteryPercent":75,"electricRange":320}}"""
                request.method == "POST" -> """{"code":"0","data":{"accessToken":"jwt-1"}}"""
                else -> """{}"""
            }
            return HttpResponse(200, body)
        }
    }

    @Test fun fullAuthorizationChainWithProductionGatewayAndFakeTransport() = runBlocking {
        val tr = Router()
        val api = GricApi(secrets = { gric }, transport = tr, appSecrets = { app })
        val ac = api.getAccessCode("synthetic-token")
        assertTrue("accessCode: " + ac, ac is LynkCoResult.Ok)
        val jwt = api.getGricJwt((ac as LynkCoResult.Ok).value, "dev-1")
        assertTrue("jwt: " + jwt, jwt is LynkCoResult.Ok)
        val list = api.favoriteVehicles((jwt as LynkCoResult.Ok).value, "dev-1")
        assertTrue("list: " + list, list is LynkCoResult.Ok)
        val cars = (list as LynkCoResult.Ok).value
        assertEquals(1, cars.size); assertEquals("LSVAA4187N2188881", cars[0].vin)
        val detail = api.vehicleDetail(jwt.value, cars[0], "dev-1")
        assertTrue("detail: " + detail, detail is LynkCoResult.Ok)
        val st = api.vehicleStatusLatest(jwt.value, cars[0], "dev-1")
        assertTrue("status: " + st, st is LynkCoResult.Ok)
        assertEquals(5, tr.calls.size)
        // 第一步的请求头必须带已配置的 appsecret/token 以及 x-ca- 签名（不再用空密钥）
        val first = tr.calls[0]
        assertEquals("bearer" + "synthetic-token".let { if (it.startsWith("bearer")) it else it }, first.headers["token"])
        assertEquals("fixture-appsecret", first.headers["appsecret"])
        assertEquals("fixture-key", first.headers["x-ca-key"])
        assertTrue(first.headers["x-ca-signature"]?.isNotBlank() == true)
        assertTrue(first.headers["x-ca-signature-headers"] == "x-ca-nonce,x-ca-timestamp,x-ca-key")
        // GRIC 请求都有 x-signature
        assertTrue(tr.calls.drop(1).all { it.headers["x-signature"]?.isNotBlank() == true })
    }

    @Test fun missingLynkcoAppsecretStopsBeforeTransport() = runBlocking {
        val tr = Router()
        val api = GricApi(secrets = { GricSecrets(gricSecret = "x") }, transport = tr, appSecrets = { app })
        val out = api.getAccessCode("tok")
        assertTrue(out is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.INPUT, (out as LynkCoResult.Err).error.kind)
        assertEquals(0, tr.calls.size)
    }

    @Test fun http401IsClassifiedAsAccountNotService() = runBlocking {
        val tr = Router().also { it.forceStatus = 401 }
        val api = GricApi(secrets = { gric }, transport = tr, appSecrets = { app })
        val out = api.getAccessCode("tok")
        assertTrue(out is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.ACCOUNT, (out as LynkCoResult.Err).error.kind)
    }

    @Test fun jwtIssueBudgetIsLimited() = runBlocking {
        val tr = Router()
        val api = GricApi(secrets = { gric }, transport = tr, appSecrets = { app }, jwtIssueBudget = 2)
        assertTrue(api.getGricJwt("a", "d") is LynkCoResult.Ok)
        assertTrue(api.getGricJwt("a", "d") is LynkCoResult.Ok)
        val third = api.getGricJwt("a", "d")
        assertTrue(third is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.SERVICE, (third as LynkCoResult.Err).error.kind)
    }
}