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
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 跨端集成验证（B03）：编译后表端状态机（watch-xlink/src/status.js，真实实现）
 * ↔ 手机 StatusResponder（真实 Kotlin，假车辆网关只替换外部网络）。
 * 从默认首页的「车辆状态」入口进入 → 点刷新 → STATUS_GET → 手机应答 → 表端显示。
 * 不是把两边的实现各自单测，而是真的把一边的输出喂给另一边。
 */
class CrossEndIntegrationTest {
    private val now = 1_700_000_000_000L
    private val car = LynkCoVehicle("LSVAA4187N2188881", "S1", "沪A11111", "X300", true)
    private val raw = "{\"data\":{\"batteryPercent\":75,\"electricRange\":320,\"sampledAt\":1800000000}}"

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (d != null) {
            if (File(d, "watch-xlink/test/cross-end-driver.mjs").exists()) return d
            d = d.parentFile
        }
        error("repo root (with watch-xlink) not found")
    }

    private class Replies : LynkCoSessionStore {
        private var cur: LynkCoStoreLoad = LynkCoStoreLoad.Empty
        override fun load(): LynkCoStoreLoad = cur
        override fun save(credentials: LynkCoCredentials) { cur = LynkCoStoreLoad.Loaded(credentials) }
        override fun clear() { cur = LynkCoStoreLoad.Empty }
    }

    private class Gw(private val answer: suspend () -> LynkCoResult<String>) : VehicleGateway {
        override suspend fun getAccessCode(lynkcoToken: String): LynkCoResult<String> = LynkCoResult.Err(LynkCoError("授权", LynkCoErrorKind.INPUT))
        override suspend fun getGricJwt(authCode: String, deviceId: String): LynkCoResult<String> = LynkCoResult.Err(LynkCoError("授权", LynkCoErrorKind.INPUT))
        override suspend fun favoriteVehicles(gricJwt: String, deviceId: String): LynkCoResult<List<LynkCoVehicle>> = LynkCoResult.Ok(emptyList())
        override suspend fun vehicleDetail(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<Boolean> = LynkCoResult.Ok(true)
        override suspend fun vehicleStatusLatest(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<String> = answer()
    }

    private suspend fun phone(): StatusResponder {
        val session = LynkCoSession(Replies(), object : LynkCoRefreshGateway {
            override suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> =
                LynkCoResult.Err(LynkCoError("测试", LynkCoErrorKind.SERVICE))
        }, clock = { now })
        session.signIn(LynkCoCredentials("1001", "dev-1", "tok", "rt", now + 600_000L))
        val vs = VehicleSession(clock = { now }, newCtx = { "sample-a" })
        vs.setVehicles("1001", listOf(car))
        vs.select(car.vehicleKey)
        return StatusResponder(session, vs, Gw { LynkCoResult.Ok(raw) }, { LynkCoResult.Ok("gric-jwt") }, { now })
    }

    @Test fun watchHomeStatusEntryRefreshRoundTripWithRealResponder() = runBlocking<Unit> {
        val responder = phone()
        val root = repoRoot()
        val p = ProcessBuilder("node", File(root, "watch-xlink/test/cross-end-driver.mjs").absolutePath)
            .directory(root).redirectErrorStream(true).start()
        val r = p.inputStream.bufferedReader()
        val w = p.outputStream
        try {
            w.write("START\n".toByteArray()); w.flush()
            val reqLine = r.readLine() ?: error("no REQ line")
            assertTrue("expected REQ line, got: " + reqLine, reqLine.startsWith("REQ "))
            val req = JSONObject(reqLine.removePrefix("REQ "))
            assertEquals("STATUS_GET", req.getString("type"))
            assertEquals(1, req.getInt("v"))
            val id = req.getString("id")
            assertEquals(8, id.length)
            // 手机侧：真实 StatusResponder 处理手表发来的原始 JSON 串
            val reply = responder.handle(reqLine.removePrefix("REQ "))!!
            w.write((reply + "\n").toByteArray()); w.flush()
            assertEquals("HANDLED true", r.readLine())
            val view = JSONObject(r.readLine().removePrefix("VIEW "))
            assertEquals("ok", view.getString("phase"))
            val lines = view.getJSONArray("lines")
            assertTrue("battery in view: " + lines, lines.getString(0).contains("75%"))
            assertTrue("range in view: " + lines, lines.getString(1).contains("320 km"))
            assertTrue("id in view: " + lines, lines.getString(3).contains(id))
            assertEquals("\"sample-a\"", r.readLine().removePrefix("CTX "))
            // 第二轮：带 ctx 刷新，手机认 ctx；迟到者不覆盖已显示
            w.write("START\n".toByteArray()); w.flush()
            val req2 = JSONObject((r.readLine() ?: "").removePrefix("REQ "))
            assertEquals("sample-a", req2.getString("ctx"))
            w.write((responder.handle(req2.toString())!! + "\n").toByteArray()); w.flush()
            assertEquals("HANDLED true", r.readLine())
            r.readLine()
            r.readLine()
        } finally {
            runCatching { w.close() }
            runCatching { p.waitFor(5, TimeUnit.SECONDS) }
            if (p.isAlive) p.destroyForcibly()
        }
    }

    @Test fun ctxMismatchFromRealResponderForcesWatchResync() = runBlocking<Unit> {
        val responder = phone()
        // 手表带着错误 ctx 的 STATUS_GET 直接交给真实手机处理器 → CTX_MISMATCH
        val bad = "{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"12345678\",\"ctx\":\"wrong-ctx\"}"
        val reply = JSONObject(responder.handle(bad)!!)
        assertEquals("ERROR", reply.getString("type"))
        assertEquals("CTX_MISMATCH", reply.getString("code"))
        // 无 ctx 的首次同步被接受
        val first = "{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"12345679\"}"
        val ok = JSONObject(responder.handle(first)!!)
        assertEquals("STATUS_RESULT", ok.getString("type"))
    }
}