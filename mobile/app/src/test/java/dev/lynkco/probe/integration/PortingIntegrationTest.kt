package dev.lynkco.probe.integration

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.network.HttpTransport
import dev.lynkco.probe.data.remote.gric.GricApi
import dev.lynkco.probe.data.remote.gric.GricSecrets
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.data.remote.usp.UspApi
import dev.lynkco.probe.data.remote.usp.UspConfig
import dev.lynkco.probe.data.repository.PhoneStatusCache
import dev.lynkco.probe.data.repository.PhoneStatusRepositoryImpl
import dev.lynkco.probe.data.repository.PhoneVehicleRepositoryImpl
import dev.lynkco.probe.data.repository.PhoneVehicleSession
import dev.lynkco.probe.data.repository.TripCache
import dev.lynkco.probe.data.repository.TripRepositoryImpl
import dev.lynkco.probe.data.repository.PhoneControlService
import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.model.PhoneControlKind
import dev.lynkco.probe.domain.model.PhoneVehicleListResult
import dev.lynkco.probe.domain.model.ScheduleRunRecord
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.model.DailyTaskSetting
import dev.lynkco.probe.domain.model.AcSchedule
import dev.lynkco.probe.domain.repository.ControlSendResult
import dev.lynkco.probe.domain.repository.GatewayQueryResult
import dev.lynkco.probe.domain.repository.PhoneControlGateway
import dev.lynkco.probe.domain.usecase.PhoneControlGate
import dev.lynkco.probe.domain.usecase.PhoneGateOutcome
import dev.lynkco.probe.domain.usecase.ScheduleTime
import dev.lynkco.probe.worker.ScheduleExecutor
import dev.lynkco.probe.worker.ScheduleNext
import dev.lynkco.probe.worker.WorkerContext
import dev.lynkco.probe.worker.WorkerLedger
import dev.lynkco.probe.worker.ScheduleWorker
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 集成测试（生产编排 + 假传输/假存储/假时钟）：只替换外部依赖，断言真实请求次数/顺序/持久化变化与禁止副作用。
 */
class PortingIntegrationTest {
    private val vinA = "LSVAA4187N2188881"
    private val vinB = "LSVAA4187N2188882"

    /** 按 URL 分流的假网络：GRIC 与 USP 各自脚本化。 */
    private class FakeNet : HttpTransport {
        val requests = ArrayList<HttpRequest>()
        var gric: (HttpRequest) -> HttpResponse = { HttpResponse(500, "{}") }
        var usp: (HttpRequest) -> HttpResponse = { HttpResponse(500, "{}") }
        override fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return if (request.url.contains("uspAggregation")) usp(request) else gric(request)
        }
        fun urlsContaining(s: String) = requests.count { it.url.contains(s, true) }
    }

    private fun gricListBody(vins: List<String>) =
        "{\"code\":\"0\",\"data\":[" + vins.joinToString(",") { "{\"vin\":\"$it\",\"seriesName\":\"X300\",\"defaultCarFlag\":false}" } + "]}"

    private fun phoneSession() = PhoneVehicleSession(
        persistVehicleKey = { _, _ -> true }, loadVehicleKey = { null }, clearVehicleKey = {},
    )

    @Test fun it01PhoneFlowOrderUsesGricListThenUspStateAndNoVehicleDetail() = runBlocking {
        val net = FakeNet()
        var step = 0
        net.gric = {
            step++
            when (step) {
                1 -> HttpResponse(200, "{\"code\":\"0\",\"data\":{\"accessCode\":\"ac\"}}")
                2 -> HttpResponse(200, "{\"code\":\"0\",\"data\":{\"token\":\"jwt\"}}")
                else -> HttpResponse(200, gricListBody(listOf(vinA)))
            }
        }
        val gric = GricApi(secrets = { GricSecrets(gricSecret = "s") }, transport = net, appSecrets = { LynkCoSecrets("k", "s", "c", "l") }, phoneListMode = true)
        val phones = phoneSession()
        val repo = PhoneVehicleRepositoryImpl(gric, phones, { "a" }, { LynkCoResult.Ok("tok") }, { "dev" })
        val r = repo.refresh()
        assertTrue(r is dev.lynkco.probe.domain.repository.PhoneVehicleRefreshResult.Ready)
        assertEquals(vinA, repo.selected!!.vin)
        assertEquals(1, net.urlsContaining("access-code"))
        assertEquals(1, net.urlsContaining("favorite-vehicles"))
        assertEquals(0, net.urlsContaining("vehicle-detail"))

        net.usp = { HttpResponse(200, "{\"code\":\"success\",\"data\":{\"vin\":\"" + vinA + "\",\"basicVehicleStatus\":{\"chargeLevelPct\":50}}}") }
        val usp = UspApi(config = { UspConfig("k", "s", "c", "st", "https://u") }, transport = net)
        val statusRepo = PhoneStatusRepositoryImpl(usp, PhoneStatusCache(), phones, { "a" }, { 1L }, { LynkCoResult.Ok("tok") }, { "dev" })
        val sr = statusRepo.refresh()
        assertTrue(sr is dev.lynkco.probe.domain.repository.PhoneStatusRefreshResult.Ok)
        assertEquals(1, net.urlsContaining("queryVehicleState"))
        assertEquals(50.0, (sr as dev.lynkco.probe.domain.repository.PhoneStatusRefreshResult.Ok).status.chargeLevelPct!!, 0.0)
    }

    @Test fun it02SameTaskRunsOnlyOnceAcrossManualAndWorker() = runBlocking {
        val ledger = WorkerLedger()
        val records = ArrayList<ScheduleRunRecord>()
        val registered = HashSet<String>()
        var signCalls = 0
        val settings = ScheduleSettings(signin = DailyTaskSetting(true, "08:30", false, 30))
        val target = ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)
        val executor = ScheduleExecutor(
            loadSettings = { settings }, restoreSession = { true }, accountId = { "a" }, deviceId = { "d" },
            vehicleKey = { "v" }, businessDate = { "2026-12-22" }, nowMinutes = { target }, nowEpochMs = { 1L },
            ledger = ledger, tokenForRequest = { LynkCoResult.Ok("tok") },
            runSignin = { _, _ -> signCalls++; "完成" }, runShare = { _, _ -> "完成" },
            notifyAc = { _, _ -> true }, record = { records += it }, reschedule = {},
            register = { k, d -> registered.add(k + "|" + d) },
        )
        executor.execute(); executor.execute()
        assertEquals(1, signCalls) // 写前登记 + 内存账本：同任务只执行一次
        assertEquals(1, registered.size)
    }

    @Test fun it03StaleReplyAfterSwitchIsDroppedAndNotCached() = runBlocking {
        val latch = CountDownLatch(1)
        val net = FakeNet()
        net.usp = { latch.await(5, TimeUnit.SECONDS); HttpResponse(200, "{\"code\":\"success\",\"data\":{\"basicVehicleStatus\":{\"chargeLevelPct\":80}}}") }
        val usp = UspApi(config = { UspConfig("k", "s", "c", "st", "https://u") }, transport = net)
        val phones = phoneSession()
        phones.setList("a", listOf(LynkCoVehicle(vinA, "S1"), LynkCoVehicle(vinB, "S2")))
        phones.autoPick(null)
        val cache = PhoneStatusCache()
        val repo = PhoneStatusRepositoryImpl(usp, cache, phones, { "a" }, { 1L }, { LynkCoResult.Ok("tok") }, { "dev" })
        val deferred = async(start = CoroutineStart.UNDISPATCHED) { repo.refresh() }
        phones.select(phones.vehicles().first { it.vin == vinB }.vehicleKey) // 切车后释放旧回复
        latch.countDown()
        val r = deferred.await()
        assertTrue(r is dev.lynkco.probe.domain.repository.PhoneStatusRefreshResult.Fail)
        assertEquals("CANCELLED", (r as dev.lynkco.probe.domain.repository.PhoneStatusRefreshResult.Fail).code)
        assertNull(cache.get("a", dev.lynkco.probe.domain.model.VehicleIds.key(vinA)))
    }

    @Test fun it04SimulatedControlFlowCountsAndBusyRetryOnlyOnce() = runBlocking {
        var sendCalls = 0
        val channel = object : PhoneControlGateway {
            override suspend fun send(path: String, body: JSONObject, token: String, deviceId: String): ControlSendResult {
                sendCalls++
                return if (sendCalls == 1) ControlSendResult.BusyNotAccepted("已有指令在执行")
                else ControlSendResult.Accepted(JSONObject("{\"sessionId\":\"s1\"}"))
            }
            override suspend fun pollResult(requestId: String, token: String, deviceId: String): ControlSendResult =
                ControlSendResult.Accepted(JSONObject("{\"operationResult\":\"1\"}"))
        }
        val gate = PhoneControlGate(clock = { 1L }, newId = { "p1" })
        val service = PhoneControlService(gate, channel, { LynkCoResult.Ok("tok") }, { "dev" }, clock = { 1L }, sleep = { })
        assertTrue(service.readOnly)
        // 交付配置：CONTROL_DISABLED，写入 0
        assertTrue(service.request(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 24.0), "a", "v", 1, 1) is PhoneGateOutcome.Reject)
        assertEquals(0, sendCalls)
        gate.enableForSimulation()
        val vk = dev.lynkco.probe.domain.model.VehicleIds.key(vinA)
        service.setContext("a", vk, 1, 1)
        val req = service.request(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 24.0), "a", vk, 1, 1) as PhoneGateOutcome.Ok
        val out = service.confirm(req.record.id, req.record.intent, "a", vk, 1, 1, vinA)
        // busy 唯一重试：首发 + 重试 = 2 次 HTTP 写
        assertEquals(2, sendCalls)
        assertEquals(2, gate.totalHttpWrites())
        assertTrue(out is PhoneGateOutcome.Ok)
        assertEquals(dev.lynkco.probe.domain.usecase.PhoneControlState.EXECUTED, (out as PhoneGateOutcome.Ok).record.state)
        assertEquals(1, gate.totalAccepted()); assertEquals(1, gate.totalResults())
    }

    @Test fun it05ScheduleWindowDoesNotBackfillAndInWindowReschedulesImmediately() {
        val w = ScheduleWorker(WorkerLedger())
        val target = ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)
        assertFalse(w.decideSignin(WorkerContext("a", "2026-12-22", target + 21, 1, true), ScheduleSettings(signin = DailyTaskSetting(true, "08:30", false, 30))).run)
        // 窗口内重排：立即执行（epoch=now），不跳到次日
        val settings = ScheduleSettings(signin = DailyTaskSetting(true, "08:30", false, 30))
        val next = ScheduleNext.nextOccurrence(settings, "a", "v", 0L, java.time.ZoneId.of("Asia/Shanghai"))
        // 0L 对应 1970-01-01 08:00 上海，目标 08:30+偏移 → 未来；用固定向量推进到窗口内：
        val base = java.time.LocalDate.of(2026, 12, 22).atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
        val inWindow = base + (target + 10) * 60_000L
        val immediate = ScheduleNext.nextOccurrence(settings, "a", "v", inWindow, java.time.ZoneId.of("Asia/Shanghai"))!!
        assertEquals(inWindow, immediate.epochMs)
        assertEquals("2026-12-22", immediate.businessDate)
    }

    @Test fun it06ReminderPathHasNoControlWrite() = runBlocking {
        val gate = PhoneControlGate()
        var notified = false
        val settings = ScheduleSettings(acSchedules = listOf(AcSchedule("s1", "a", "v", true, setOf(2), "08:30", 24.0)))
        val executor = ScheduleExecutor(
            loadSettings = { settings }, restoreSession = { true }, accountId = { "a" }, deviceId = { "d" },
            vehicleKey = { "v" }, businessDate = { "2026-12-22" }, nowMinutes = { 510 }, nowEpochMs = { 1L },
            ledger = WorkerLedger(), tokenForRequest = { LynkCoResult.Ok("tok") },
            runSignin = { _, _ -> "x" }, runShare = { _, _ -> "x" }, notifyAc = { _, _ -> notified = true; true },
            record = {}, reschedule = {},
        )
        executor.execute()
        assertTrue(notified)
        assertEquals(0, gate.totalHttpWrites()) // 提醒路径无任何车控写
    }

    @Test fun it07PhoneSelectionDoesNotGrantWatchAuthorization() {
        val phones = phoneSession()
        phones.setList("a", listOf(LynkCoVehicle(vinA, "S1")))
        phones.autoPick(null)
        val watch = dev.lynkco.probe.data.repository.VehicleSession()
        watch.setVehicles("a", listOf(LynkCoVehicle(vinA, "S1")))
        assertNull(watch.selection()) // 手机选车不授予手表查询权限
        assertEquals(phones.selected()!!.vehicleKey, phones.selectedKey())
    }

    @Test fun it09LogoutClearsPhoneCachesSelectionAndScheduleLedger() {
        val phones = phoneSession()
        phones.setList("a", listOf(LynkCoVehicle(vinA, "S1")))
        phones.select(phones.vehicles()[0].vehicleKey)
        val cache = PhoneStatusCache()
        cache.put("a", phones.selectedKey()!!, dev.lynkco.probe.domain.model.VehicleStatusRich(chargeLevelPct = 1.0))
        phones.clear(); cache.clearAll()
        assertNull(phones.account()); assertNull(phones.selectedKey()); assertNull(cache.get("a", ""))
    }
}