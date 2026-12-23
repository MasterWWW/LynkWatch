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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C02 / C03：车辆列表契约（HTTP 正文 data 直接是数组）与目标车辆绑定（缺配置 0 次传输）。
 * 全部为合成数据，不代表真实接口响应。
 */
class GricContractTest {
    private val car = LynkCoVehicle("LSVAA4187N2188881", "S1", "沪A11111", "X300", true)
    private val gric = GricSecrets(
        gricSecret = "fixture", lynkcoAppsecret = "fixture",
        vehicleAesKey = "x".repeat(16), vehicleAesIv = "y".repeat(16),
    )

    private class Fixed(private val status: Int, private val body: String) : HttpTransport {
        var calls = 0
        var last: HttpRequest? = null
        override fun execute(request: HttpRequest): HttpResponse { calls++; last = request; return HttpResponse(status, body) }
    }

    private fun api(t: HttpTransport, s: GricSecrets = gric) = GricApi(secrets = { s }, transport = t)

    // ---- C02：单层 data 数组（Python geely_gric.py 的 {status,data} 是本地包装，不是线上正文）----

    @Test fun c02SingleLayerDataArrayIsTheVehicleList() = runBlocking {
        val t = Fixed(200, """{"code":0,"data":[{"vin":"VIN-A","seriesCode":"S1"},{"vin":"VIN-B","seriesCode":"S2"}]}""")
        val out = api(t).favoriteVehicles("jwt", "dev")
        assertTrue(out is LynkCoResult.Ok)
        val list = (out as LynkCoResult.Ok).value
        assertEquals(2, list.size); assertEquals("VIN-A", list[0].vin)
    }

    @Test fun c02EmptyArrayIsOkAndEmpty() = runBlocking {
        val out = api(Fixed(200, """{"code":0,"data":[]}""")).favoriteVehicles("jwt", "dev")
        assertTrue(out is LynkCoResult.Ok); assertEquals(0, (out as LynkCoResult.Ok).value.size)
    }

    @Test fun c02NoPermissionIsAccountError() = runBlocking {
        val http = api(Fixed(403, "{}")).favoriteVehicles("jwt", "dev")
        assertEquals(LynkCoErrorKind.ACCOUNT, (http as LynkCoResult.Err).error.kind)
        val body = api(Fixed(200, """{"success":false,"code":403,"data":null}""")).favoriteVehicles("jwt", "dev")
        assertEquals(LynkCoErrorKind.ACCOUNT, (body as LynkCoResult.Err).error.kind)
    }

    @Test fun c02MalformedDataIsProtocolError() = runBlocking {
        val a = api(Fixed(200, """{"code":0,"data":"oops"}""")).favoriteVehicles("jwt", "dev")
        assertEquals(LynkCoErrorKind.PROTOCOL, (a as LynkCoResult.Err).error.kind)
        val b = api(Fixed(200, """{"code":0}""")).favoriteVehicles("jwt", "dev")
        assertEquals(LynkCoErrorKind.PROTOCOL, (b as LynkCoResult.Err).error.kind)
    }

    @Test fun c02DoubleLayerLocalShapeIsRejectedNotAccepted() = runBlocking {
        // 上一轮误把本地包装当正文（data.data）——现在必须拒绝这个结构。
        val t = Fixed(200, """{"code":0,"data":{"data":[{"vin":"VIN-A","seriesCode":"S1"}]}}""")
        val out = api(t).favoriteVehicles("jwt", "dev")
        assertTrue(out is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.PROTOCOL, (out as LynkCoResult.Err).error.kind)
    }

    // ---- C03：目标车辆绑定（缺配置 / 构建失败 → 0 次传输；成功时带 x-vehicle-identifier）----

    @Test fun c03VehicleDetailMissingBindingStopsBeforeTransport() = runBlocking {
        val t = Fixed(200, "{}")
        val out = api(t, GricSecrets(gricSecret = "fixture")).vehicleDetail("jwt", car, "dev")
        assertTrue(out is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.INPUT, (out as LynkCoResult.Err).error.kind)
        assertEquals(0, t.calls)
    }

    @Test fun c03VehicleStatusShortKeyStopsBeforeTransport() = runBlocking {
        val t = Fixed(200, "{}")
        val out = api(t, GricSecrets(gricSecret = "fixture", vehicleAesKey = "short")).vehicleStatusLatest("jwt", car, "dev")
        assertTrue(out is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.INPUT, (out as LynkCoResult.Err).error.kind)
        assertEquals(0, t.calls)
    }

    @Test fun c03VehicleStatusMissingVinStopsBeforeTransport() = runBlocking {
        val t = Fixed(200, "{}")
        val out = api(t).vehicleStatusLatest("jwt", LynkCoVehicle("", "S1"), "dev")
        assertTrue(out is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.INPUT, (out as LynkCoResult.Err).error.kind)
        assertEquals(0, t.calls)
    }

    @Test fun c03VehicleStatusWithBindingSendsVehicleIdentifier() = runBlocking {
        val t = Fixed(200, """{"code":0,"data":{"batteryPercent":75}}""")
        val out = api(t).vehicleStatusLatest("jwt", car, "dev")
        assertTrue(out is LynkCoResult.Ok)
        assertEquals(1, t.calls)
        assertNotNull(t.last!!.headers["x-vehicle-identifier"])
        assertTrue(t.last!!.headers["x-vehicle-identifier"]!!.isNotBlank())
    }

    @Test fun c03VehicleDetailWithBindingSendsVehicleIdentifier() = runBlocking {
        val t = Fixed(200, """{"code":0,"data":{}}""")
        val out = api(t).vehicleDetail("jwt", car, "dev")
        assertTrue(out is LynkCoResult.Ok)
        assertEquals(1, t.calls)
        assertTrue(t.last!!.headers["x-vehicle-identifier"]!!.isNotBlank())
    }

    @Test fun c09GricDeviceIdIsPaddedToGatewayMinimum() = runBlocking {
        val t = Fixed(200, "{\"code\":\"0\",\"data\":{\"token\":\"jwt-x\"}}")
        // deviceId 16 位（App 的实际值）会 400 00A02；GRIC 头里必须补齐到 ≥18 位
        api(t).getGricJwt("auth", "0123456789abcdef")
        val sent = t.last!!.headers["x-device-id"] ?: ""
        assertTrue("x-device-id too short: " + sent.length, sent.length >= 18)
    }
}