package dev.lynkco.probe.data.watch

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
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class RspStore : LynkCoSessionStore {
    private var cur: LynkCoStoreLoad = LynkCoStoreLoad.Empty
    override fun load(): LynkCoStoreLoad = cur
    override fun save(credentials: LynkCoCredentials) { cur = LynkCoStoreLoad.Loaded(credentials) }
    override fun clear() { cur = LynkCoStoreLoad.Empty }
}

private class RspRefresh : LynkCoRefreshGateway {
    override suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> =
        LynkCoResult.Err(LynkCoError("测试", LynkCoErrorKind.SERVICE, hint = "unused"))
}

private class FakeVehicleGateway : VehicleGateway {
    var statusCalls = 0
    var statusAnswer: suspend (LynkCoVehicle) -> LynkCoResult<String> = { LynkCoResult.Err(LynkCoError("车辆状态", LynkCoErrorKind.NETWORK, hint = "offline")) }
    override suspend fun getAccessCode(lynkcoToken: String): LynkCoResult<String> = LynkCoResult.Err(LynkCoError("授权", LynkCoErrorKind.INPUT))
    override suspend fun getGricJwt(authCode: String, deviceId: String): LynkCoResult<String> = LynkCoResult.Err(LynkCoError("授权", LynkCoErrorKind.INPUT))
    override suspend fun favoriteVehicles(gricJwt: String, deviceId: String): LynkCoResult<List<LynkCoVehicle>> = LynkCoResult.Ok(emptyList())
    override suspend fun vehicleDetail(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<Boolean> = LynkCoResult.Ok(true)
    override suspend fun vehicleStatusLatest(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<String> {
        statusCalls++
        return statusAnswer(vehicle)
    }
}

class StatusResponderTest {
    private val now = 1_700_000_000_000L
    private val car = LynkCoVehicle("LSVAA4187N2188881", "S1", "沪A11111", "X300", true)
    private val raw = "{\"data\":{\"batteryPercent\":75,\"electricRange\":320,\"sampledAt\":1800000000}}"
    private val get = "{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"demo-001\"}"

    private fun ready() = runBlocking {
        val session = LynkCoSession(RspStore(), RspRefresh(), clock = { now })
        session.signIn(LynkCoCredentials("1001", "dev-1", "tok", "rt", now + 600_000L))
        val vehicles = VehicleSession(clock = { now }, newCtx = { "sample-a" })
        vehicles.setVehicles("1001", listOf(car))
        vehicles.select(car.vehicleKey)
        val gw = FakeVehicleGateway()
        val responder = StatusResponder(session, vehicles, gw, { LynkCoResult.Ok("gric-jwt") }, { now })
        Triple(session, vehicles, responder)
    }

    @Test fun returnsCloudStatusResult() = runBlocking {
        val (_, _, responder) = ready()
        val gw = FakeVehicleGateway()
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        val s = LynkCoSession(RspStore(), RspRefresh(), clock = { now })
        s.signIn(LynkCoCredentials("1001", "dev-1", "tok", "rt", now + 600_000L))
        val vs = VehicleSession(clock = { now }, newCtx = { "sample-a" }).also { it.setVehicles("1001", listOf(car)); it.select(car.vehicleKey) }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("STATUS_RESULT", o.getString("type")); assertEquals("cloud", o.getString("source"))
        assertEquals("sample-a", o.getString("ctx")); assertEquals(75, o.getInt("batteryPct"))
        assertEquals(320, o.getInt("rangeKm")); assertEquals("electric", o.getString("rangeKind"))
    }

    @Test fun notLoggedInGivesLoginRequired() = runBlocking {
        val session = LynkCoSession(RspStore(), RspRefresh(), clock = { now })
        val vs = VehicleSession(clock = { now })
        val r = StatusResponder(session, vs, FakeVehicleGateway(), { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("ERROR", o.getString("type")); assertEquals("account", o.getString("stage")); assertEquals("LOGIN_REQUIRED", o.getString("code"))
    }

    @Test fun noVehicleGivesVehicleRequired() = runBlocking {
        val session = LynkCoSession(RspStore(), RspRefresh(), clock = { now })
        session.signIn(LynkCoCredentials("1001", "dev-1", "tok", "rt", now + 600_000L))
        val vs = VehicleSession(clock = { now }); vs.setVehicles("1001", listOf(car))
        val r = StatusResponder(session, vs, FakeVehicleGateway(), { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("vehicle", o.getString("stage")); assertEquals("VEHICLE_REQUIRED", o.getString("code"))
    }

    @Test fun ctxMismatchClearsCacheAndAsksSync() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway().apply { statusAnswer = { LynkCoResult.Ok(raw) } }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        r.handle(get)!!
        val mismatch = "{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"demo-002\",\"ctx\":\"wrong-ctx\"}"
        val o = JSONObject(r.handle(mismatch)!!)
        assertEquals("ctx", o.getString("stage")); assertEquals("CTX_MISMATCH", o.getString("code"))
        assertNull(vs.cachedStatus("1001", car.vehicleKey))
    }

    @Test fun failureWithCacheReturnsCacheSource() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway().apply { statusAnswer = { LynkCoResult.Ok(raw) } }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        r.handle(get)!!
        gw.statusAnswer = { LynkCoResult.Err(LynkCoError("车辆状态", LynkCoErrorKind.NETWORK, hint = "offline")) }
        val o = JSONObject(r.handle("{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"demo-003\"}")!!)
        assertEquals("STATUS_RESULT", o.getString("type")); assertEquals("cache", o.getString("source"))
        assertEquals(75, o.getInt("batteryPct"))
    }

    @Test fun failureWithoutCacheGivesNetworkError() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway() // defaults to NETWORK error
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("network", o.getString("stage")); assertEquals("NETWORK", o.getString("code"))
    }

    @Test fun accountSwitchDuringFetchCancelsResult() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway().apply {
            statusAnswer = { s.signIn(LynkCoCredentials("2002", "dev-1", "tok2", "rt2", now + 600_000L)); LynkCoResult.Ok(raw) }
        }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("ERROR", o.getString("type")); assertEquals("CANCELLED", o.getString("code"))
    }

    @Test fun nonStatusMessageIsIgnored() = runBlocking {
        val (_, _, responder) = ready()
        assertNull(responder.handle("{\"type\":\"PING\",\"id\":\"12345678\"}"))
        val bad = JSONObject(responder.handle("{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"a b\"}")!!)
        assertEquals("ERROR", bad.getString("type")); assertEquals("protocol", bad.getString("stage"))
    }

    // ---- 最终复审 FINAL-android.patch 的 7 项反例（原样纳入正式回归）----
    private fun auditApi(transport: HttpTransport) = GricApi({
        GricSecrets(gricSecret = "fixture", lynkcoAppsecret = "fixture", vehicleAesKey = "x".repeat(16), vehicleAesIv = "y".repeat(16))
    }, transport)

    @Test fun auditAccessTransportReached() = runBlocking {
        var calls = 0
        val api = auditApi(object : HttpTransport {
            override fun execute(request: HttpRequest): HttpResponse {
                calls++
                return HttpResponse(200, """{"data":{"accessCode":"fixture"}}""")
            }
        })
        val result = api.getAccessCode("synthetic")
        assertEquals("kind=" + (result as? LynkCoResult.Err)?.error?.kind, 1, calls)
    }

    @Test fun auditRejectBusinessFailure() = runBlocking {
        var calls = 0
        val api = auditApi(object : HttpTransport {
            override fun execute(request: HttpRequest): HttpResponse {
                calls++
                return HttpResponse(200, """{"success":false,"code":403,"data":null}""")
            }
        })
        val out = api.vehicleStatusLatest("synthetic", car, "device")
        assertEquals(1, calls)
        assertTrue("business rejection returned as Ok", out is LynkCoResult.Err)
    }

    @Test fun auditDeniedMustNotUseCache() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway()
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("fixture") }, { now })
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        assertEquals("cloud", JSONObject(r.handle(get)!!).getString("source"))
        gw.statusAnswer = { LynkCoResult.Err(LynkCoError("test", LynkCoErrorKind.ACCOUNT)) }
        val denied = JSONObject(r.handle(get.replace("001", "002"))!!)
        assertEquals("ERROR", denied.getString("type"))
    }

    @Test fun auditVehicleClearedAtParse() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway()
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("fixture") }, { vs.clearAll(); now })
        val out = JSONObject(r.handle(get)!!)
        val leaked = vs.cachedStatus("1001", car.vehicleKey) != null
        assertEquals("cacheRewritten=" + leaked, "ERROR", out.getString("type"))
        assertTrue(!leaked)
    }

    @Test fun auditOldRefreshFailureAfterSwitch() = runBlocking {
        lateinit var s: LynkCoSession
        val gw = object : LynkCoRefreshGateway {
            override suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> {
                s.signIn(LynkCoCredentials("2002", "dev", "new", "new", now + 600000))
                return LynkCoResult.Err(LynkCoError("test", LynkCoErrorKind.NETWORK))
            }
        }
        s = LynkCoSession(RspStore(), gw, clock = { now })
        s.signIn(LynkCoCredentials("1001", "dev", "old", "old", now - 1))
        val out = s.authorized<Int> { LynkCoResult.Ok(1) }
        assertEquals(LynkCoErrorKind.CANCELLED, (out as LynkCoResult.Err).error.kind)
    }

    @Test fun auditControlAfterConfirmSwitch() {
        val gate = ControlGate()
        gate.enableControl()
        gate.setContext("A", "1")
        val id = (gate.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!.id
        gate.confirm(id, "A", "1", ControlAction.LOCK, null)
        gate.setContext("A", "2")
        assertTrue(gate.confirm(id, "A", "2", ControlAction.LOCK, null) is ControlOutcome.Reject)
        assertEquals(1, gate.dispatchCount)
    }

    @Test fun auditPendingResultIsNotLost() {
        val gate = ControlGate()
        gate.enableControl()
        gate.setContext("A", "1")
        val id = (gate.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!.id
        gate.confirm(id, "A", "1", ControlAction.LOCK, null)
        gate.request(ControlIntent(ControlAction.UNLOCK))
        assertTrue("first receipt lost", gate.onAccepted(id))
    }

    // ---- B01：请求中 / 解析中 / 回包排队中 三个切换点 ----
    private val car2 = LynkCoVehicle("LSVAA4187N2188882", "S2", "沪A22222", "X300")

    @Test fun b01ClearDuringFetchCancelsResult() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway().apply { statusAnswer = { vs.clearAll(); LynkCoResult.Ok(raw) } }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("ERROR", o.getString("type")); assertEquals("CANCELLED", o.getString("code"))
        assertNull(vs.cachedStatus("1001", car.vehicleKey))
    }

    @Test fun b01SwitchVehicleDuringFetchCancelsResult() = runBlocking {
        val (s, vs, _) = ready()
        vs.setVehicles("1001", listOf(car, car2))
        val gw = FakeVehicleGateway().apply { statusAnswer = { vs.select(car2.vehicleKey); LynkCoResult.Ok(raw) } }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("ERROR", o.getString("type")); assertEquals("CANCELLED", o.getString("code"))
        assertNull(vs.cachedStatus("1001", car.vehicleKey))
    }

    @Test fun b01ReplyQueuedThenClearedBecomesInvalid() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway().apply { statusAnswer = { LynkCoResult.Ok(raw) } }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val reply = r.handleReply(get)!!
        assertTrue(r.stillValid(reply))
        vs.clearAll()
        assertFalse("queued reply must be invalid after clearAll", r.stillValid(reply))
    }

    @Test fun b01ReplyQueuedThenSwitchBecomesInvalid() = runBlocking {
        val (s, vs, _) = ready()
        vs.setVehicles("1001", listOf(car, car2))
        val gw = FakeVehicleGateway().apply { statusAnswer = { LynkCoResult.Ok(raw) } }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val reply = r.handleReply(get)!!
        vs.select(car2.vehicleKey)
        assertFalse(r.stillValid(reply))
    }

    @Test fun b01RemovingSelectedVehicleFromListRevokesSelection() {
        val vs = VehicleSession(clock = { now }, newCtx = { "ctx-1" })
        vs.setVehicles("1001", listOf(car, car2))
        val sel = vs.select(car.vehicleKey)!!
        vs.rememberStatus(sel, VehicleStatus(batteryPct = 50, queriedAt = 1))
        vs.setVehicles("1001", listOf(car2)) // 列表里移除了当前选中的车
        assertNull(vs.selection())
        assertNull(vs.cachedStatus("1001", car.vehicleKey))
    }

    // ---- 第二轮复审 FINAL-02-android.patch 的 8 项反例（原样纳入正式回归）----

    @Test fun final2DenialBetweenFetchAndCommit() = runBlocking {
        val (session, vehicles, _) = ready()
        val gateway = FakeVehicleGateway()
        val bridge = StatusResponder(session,vehicles,gateway,{ LynkCoResult.Ok("fixture") },{now})
        gateway.statusAnswer = {
            gateway.statusAnswer = { LynkCoResult.Err(LynkCoError("test",LynkCoErrorKind.ACCOUNT)) }
            val denied = bridge.handleReply(get.replace("001","002"))!!
            assertEquals("ERROR",JSONObject(denied.json).getString("type"))
            LynkCoResult.Ok(raw)
        }
        val late = bridge.handleReply(get)!!
        assertTrue(!bridge.stillValid(late) || JSONObject(late.json).getString("type")=="ERROR")
        gateway.statusAnswer = { LynkCoResult.Err(LynkCoError("test",LynkCoErrorKind.NETWORK)) }
        val offline = bridge.handleReply(get.replace("001","003"))!!
        val o = JSONObject(offline.json)
        assertTrue("post-denial source=" + o.optString("source"), !bridge.stillValid(offline) || o.getString("type")=="ERROR")
    }

    @Test fun final2EmptyStatusCannotReplaceSnapshot() = runBlocking {
        val api = auditApi(object:HttpTransport {
            override fun execute(request:HttpRequest) = HttpResponse(200,"""{"success":true,"data":null}""")
        })
        val (s,v,_) = ready()
        val bridge = StatusResponder(s,v,api,{LynkCoResult.Ok("fixture")},{now})
        val o = JSONObject(bridge.handleReply(get)!!.json)
        assertEquals("source=" + o.optString("source"),"ERROR",o.getString("type"))
    }

    @Test fun final2MissingVehicleBindingStopsBeforeTransport() = runBlocking {
        var calls = 0
        val api = GricApi({GricSecrets(gricSecret="fixture")}, object:HttpTransport {
            override fun execute(request:HttpRequest):HttpResponse {
                calls++
                return HttpResponse(200,raw)
            }
        })
        api.vehicleStatusLatest("fixture",car,"device")
        assertEquals(0,calls)
    }

    @Test fun final2PythonBodyVehicleList() = runBlocking {
        val api = auditApi(object:HttpTransport {
            override fun execute(request:HttpRequest) = HttpResponse(200,
                """{"code":0,"data":[{"vin":"SYNTHETIC","seriesCode":"S1"}]}""")
        })
        val out = api.favoriteVehicles("fixture","device")
        assertEquals("list size",1,(out as? LynkCoResult.Ok)?.value?.size ?: 0)
    }

    @Test fun final2NegativeRange() {
        assertNull(VehicleStatusParser.parse("""{"data":{"rangeKm":-0.5}}""",now).rangeKm)
    }

    @Test fun final2OrdinaryNetworkFallbackStillWorks() = runBlocking {
        val (s,v,_) = ready()
        val gw = FakeVehicleGateway()
        val r = StatusResponder(s,v,gw,{LynkCoResult.Ok("fixture")},{now})
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        val first = r.handleReply(get)!!
        assertTrue(r.stillValid(first))
        gw.statusAnswer = { LynkCoResult.Err(LynkCoError("test",LynkCoErrorKind.NETWORK)) }
        val second = r.handleReply(get.replace("001","002"))!!
        assertTrue(r.stillValid(second))
        assertEquals("cache",JSONObject(second.json).getString("source"))
    }

    // ---- BATCH-fix-02 追加：C01 重新授权后可再提交 / C03 归属 / C04 UNKNOWN 不当临时故障 ----

    @Test fun c01AfterDenialReselectAndSuccessCanCommitAgain() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway()
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        assertEquals("cloud", JSONObject(r.handle(get)!!).getString("source"))
        gw.statusAnswer = { LynkCoResult.Err(LynkCoError("t", LynkCoErrorKind.ACCOUNT)) }
        assertEquals("ERROR", JSONObject(r.handle(get.replace("001", "002"))!!).getString("type"))
        assertNull(vs.selection())
        assertNull(vs.cachedStatus("1001", car.vehicleKey))
        vs.select(car.vehicleKey)
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        val o = JSONObject(r.handle(get.replace("001", "003"))!!)
        assertEquals("STATUS_RESULT", o.getString("type")); assertEquals("cloud", o.getString("source"))
    }

    @Test fun c03StatusResponseWithForeignVinIsRejected() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway()
        gw.statusAnswer = { LynkCoResult.Ok("{\"data\":{\"vin\":\"OTHER-VIN\",\"batteryPercent\":75}}") }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        val o = JSONObject(r.handle(get)!!)
        assertEquals("ERROR", o.getString("type")); assertEquals("VEHICLE_MISMATCH", o.getString("code"))
        assertNull(vs.cachedStatus("1001", car.vehicleKey))
    }

    @Test fun c03StatusResponseWithMatchingVinIsAccepted() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway()
        gw.statusAnswer = { LynkCoResult.Ok("{\"data\":{\"vin\":\"" + car.vin + "\",\"batteryPercent\":75}}") }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        assertEquals("STATUS_RESULT", JSONObject(r.handle(get)!!).getString("type"))
    }

    @Test fun c04UnknownErrorIsNotCacheable() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway()
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        r.handle(get)!!
        gw.statusAnswer = { LynkCoResult.Err(LynkCoError("t", LynkCoErrorKind.UNKNOWN)) }
        val o = JSONObject(r.handle(get.replace("001", "002"))!!)
        assertEquals("ERROR", o.getString("type"))
    }

    @Test fun c04EmptySnapshotDoesNotOverwriteExistingCache() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway()
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        gw.statusAnswer = { LynkCoResult.Ok(raw) }
        r.handle(get)!!
        gw.statusAnswer = { LynkCoResult.Ok("""{"success":true,"data":null}""") }
        val o = JSONObject(r.handle(get.replace("001", "002"))!!)
        assertEquals("ERROR", o.getString("type"))
        assertEquals(75, vs.cachedStatus("1001", car.vehicleKey)!!.batteryPct)
    }

    // ---- peer S2 5.2 修复后追加：jwt 层 ACCOUNT 也撤权 ----
    @Test fun c01JwtAccountDenialClearsSelectionAndCache() = runBlocking {
        val (s, vs, _) = ready()
        val gw = FakeVehicleGateway().apply { statusAnswer = { LynkCoResult.Ok(raw) } }
        val r = StatusResponder(s, vs, gw, { LynkCoResult.Ok("jwt") }, { now })
        assertEquals("cloud", JSONObject(r.handle(get)!!).getString("source"))
        assertTrue(vs.cachedStatus("1001", car.vehicleKey) != null)
        val r2 = StatusResponder(s, vs, gw, { LynkCoResult.Err(LynkCoError("t", LynkCoErrorKind.ACCOUNT)) }, { now })
        val o = JSONObject(r2.handle(get.replace("001", "002"))!!)
        assertEquals("ERROR", o.getString("type"))
        assertNull(vs.selection())
        assertNull(vs.cachedStatus("1001", car.vehicleKey))
    }

}