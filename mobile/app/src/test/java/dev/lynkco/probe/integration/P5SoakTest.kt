package dev.lynkco.probe.integration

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
import org.junit.Assert.assertTrue
import org.junit.Test

private class SoakStore : LynkCoSessionStore {
    private var cur: LynkCoStoreLoad = LynkCoStoreLoad.Empty
    override fun load(): LynkCoStoreLoad = cur
    override fun save(credentials: LynkCoCredentials) { cur = LynkCoStoreLoad.Loaded(credentials) }
    override fun clear() { cur = LynkCoStoreLoad.Empty }
}

private class SoakRefresh : LynkCoRefreshGateway {
    override suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> =
        LynkCoResult.Err(LynkCoError("测试", LynkCoErrorKind.SERVICE))
}

private class SoakVehicleGateway : VehicleGateway {
    var calls = 0
    override suspend fun getAccessCode(lynkcoToken: String): LynkCoResult<String> = LynkCoResult.Err(LynkCoError("x", LynkCoErrorKind.INPUT))
    override suspend fun getGricJwt(authCode: String, deviceId: String): LynkCoResult<String> = LynkCoResult.Err(LynkCoError("x", LynkCoErrorKind.INPUT))
    override suspend fun favoriteVehicles(gricJwt: String, deviceId: String): LynkCoResult<List<LynkCoVehicle>> = LynkCoResult.Ok(emptyList())
    override suspend fun vehicleDetail(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<Boolean> = LynkCoResult.Ok(true)
    override suspend fun vehicleStatusLatest(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<String> {
        calls++
        return LynkCoResult.Ok("{\"data\":{\"batteryPercent\":" + (calls % 101) + ",\"electricRange\":210}}")
    }
}

/** P5-2：模拟车辆服务下 20 次连续有效往返（合成数据，非真机）。 */
class P5SoakTest {
    @Test fun twentySequentialStatusRoundTrips() = runBlocking {
        val now = 1_700_000_000_000L
        val session = LynkCoSession(SoakStore(), SoakRefresh(), clock = { now })
        session.signIn(LynkCoCredentials("1001", "dev-1", "tok", "rt", now + 600_000L))
        val car = LynkCoVehicle("LSVAA4187N2188881", "S1", "沪A11111", "X300", true)
        val vs = VehicleSession(clock = { now }, newCtx = { "sample-a" })
        vs.setVehicles("1001", listOf(car)); vs.select(car.vehicleKey)
        val gw = SoakVehicleGateway()
        val r = StatusResponder(session, vs, gw, { LynkCoResult.Ok("jwt") }, { now })

        val ids = mutableSetOf<String>()
        val times = mutableListOf<Long>()
        var success = 0
        repeat(20) { i ->
            val id = "soak-" + (1000 + i)
            ids += id
            val t0 = System.nanoTime()
            val out = r.handle("{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"$id\"}")
            times += System.nanoTime() - t0
            val o = JSONObject(out!!)
            if (o.getString("type") == "STATUS_RESULT" && o.getString("source") == "cloud") success++
            assertEquals((i + 1) % 101, o.getInt("batteryPct"))
            assertEquals("sample-a", o.getString("ctx"))
        }
        assertEquals(20, success)
        assertEquals(20, ids.size)
        assertEquals(20, gw.calls)
        val sorted = times.sorted()
        val median = sorted[sorted.size / 2] / 1_000_000.0
        val max = sorted.last() / 1_000_000.0
        println("P5-SOAK success=20/20 medianMs=" + median + " maxMs=" + max)
        assertTrue(max < 10_000.0)
    }
}
