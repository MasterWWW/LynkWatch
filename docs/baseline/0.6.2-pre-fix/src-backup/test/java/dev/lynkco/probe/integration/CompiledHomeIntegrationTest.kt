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
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * BATCH-fix-02（C05 / 第二轮复审要求）：用「编译后的手表首页」执行跨端集成测试，连续刷新 ≥20 次。
 * 编译产物 watch-xlink/build/watch-round/Home/index.js（blueos-pack build 生成）由
 * watch-xlink/test/compiled-home-driver.mjs 在 Node VM 中执行（模拟 SDK 传输），
 * 手机侧是真实 StatusResponder + 生产 GricApi（假 HTTP 计数）。
 *
 * 缺编译产物时整类跳过：编译首页验证是独立集成任务，不成为常规 Android 单测的依赖。
 */
class CompiledHomeIntegrationTest {
    private val now = 1_700_000_000_000L
    private val car = LynkCoVehicle("LSVAA4187N2188881", "S1", "沪A11111", "X300", true)

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (d != null) {
            if (File(d, "watch-xlink/test/compiled-home-driver.mjs").exists()) return d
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

    private suspend fun phone(transport: HttpTransport): StatusResponder {
        val session = LynkCoSession(Replies(), object : LynkCoRefreshGateway {
            override suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> =
                LynkCoResult.Err(LynkCoError("测试", LynkCoErrorKind.SERVICE))
        }, clock = { now })
        session.signIn(LynkCoCredentials("1001", "dev-1", "tok", "rt", now + 600_000L))
        val vs = VehicleSession(clock = { now }, newCtx = { "sample-a" })
        vs.setVehicles("1001", listOf(car))
        vs.select(car.vehicleKey)
        val api = GricApi(
            secrets = { GricSecrets(gricSecret = "fixture", lynkcoAppsecret = "fixture", vehicleAesKey = "x".repeat(16), vehicleAesIv = "y".repeat(16)) },
            transport = transport,
        )
        return StatusResponder(session, vs, api, { LynkCoResult.Ok("jwt") }, { now })
    }

    @Test fun compiledHomeTwentyConsecutiveRefreshes() = runBlocking<Unit> {
        val root = repoRoot()
        val home = File(root, "watch-xlink/build/watch-round/Home/index.js")
        assumeTrue("watch build output missing (run blueos-pack build first)", home.exists())
        var n = 0
        val transport = object : HttpTransport {
            override fun execute(request: HttpRequest): HttpResponse {
                n++
                return HttpResponse(200, "{\"code\":0,\"data\":{\"batteryPercent\":" + n + ",\"rangeKm\":320}}")
            }
        }
        val responder = phone(transport)
        val p = ProcessBuilder("node", File(root, "watch-xlink/test/compiled-home-driver.mjs").absolutePath)
            .directory(root).redirectErrorStream(true).start()
        val r = p.inputStream.bufferedReader()
        val w = p.outputStream.bufferedWriter()
        val ids = mutableSetOf<String>()
        val times = mutableListOf<Long>()
        try {
            repeat(20) { i ->
                val start = System.nanoTime()
                w.write("START\n"); w.flush()
                val reqLine = r.readLine() ?: error("no REQ line at " + i)
                assertTrue("expected REQ line: " + reqLine, reqLine.startsWith("REQ "))
                val req = JSONObject(reqLine.removePrefix("REQ "))
                assertEquals("STATUS_GET", req.getString("type"))
                assertEquals(1, req.getInt("v"))
                val id = req.getString("id")
                assertTrue("duplicate id " + id, ids.add(id))
                if (i > 0) assertEquals("sample-a", req.getString("ctx"))
                val reply = responder.handleReply(req.toString())!!
                assertTrue(responder.stillValid(reply))
                w.write(reply.json + "\n"); w.flush()
                assertEquals("HANDLED true", r.readLine())
                val view = JSONObject(r.readLine().removePrefix("VIEW "))
                assertEquals("ok", view.getString("phase"))
                val lines = view.getJSONArray("lines")
                assertEquals("电量 " + (i + 1) + "%", lines.getString(0))
                assertTrue(lines.getString(1).contains("320 km"))
                assertTrue(lines.getString(3).contains(id))
                assertEquals("CTX \"sample-a\"", r.readLine())
                times += System.nanoTime() - start
            }
            w.close()
            assertEquals(20, n)
            val sorted = times.sorted()
            println("compiled-home 20/20 medianMs=" + ((sorted[9] + sorted[10]) / 2e6) + " maxMs=" + sorted.last() / 1e6)
        } finally {
            runCatching { w.close() }
            runCatching { p.waitFor(5, TimeUnit.SECONDS) }
            if (p.isAlive) p.destroyForcibly()
        }
    }

    /** C05 生命周期探针：旧连接迟到 onClose 不得破坏新请求；24 小时后不再显示旧值（有限期限）。 */
    @Test fun compiledHomeLifecycleProbePasses() {
        val root = repoRoot()
        val home = File(root, "watch-xlink/build/watch-round/Home/index.js")
        assumeTrue("watch build output missing (run blueos-pack build first)", home.exists())
        val p = ProcessBuilder("node", File(root, "watch-xlink/test/compiled-home-driver.mjs").absolutePath, "--probe")
            .directory(root).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        println(out)
        assertEquals("probe exit code (output: " + out + ")", 0, code)
    }
}
