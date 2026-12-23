package dev.lynkco.probe.integration

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.network.HttpTransport
import dev.lynkco.probe.data.remote.gric.GricApi
import dev.lynkco.probe.data.remote.gric.GricSecrets
import dev.lynkco.probe.data.remote.gric.PhoneVehicleListResult
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.data.remote.usp.UspApi
import dev.lynkco.probe.data.remote.usp.UspConfig
import dev.lynkco.probe.data.remote.usp.UspResult
import dev.lynkco.probe.data.repository.PhoneVehicleSession
import dev.lynkco.probe.data.repository.PhoneStatusCache
import dev.lynkco.probe.data.repository.VehicleSession
import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.model.VehicleStatus
import dev.lynkco.probe.domain.model.VehicleStatusRich
import dev.lynkco.probe.domain.usecase.RequestNature
import dev.lynkco.probe.domain.usecase.RequestPolicy
import dev.lynkco.probe.domain.usecase.VehicleSelectionPolicy
import dev.lynkco.probe.worker.WorkerContext
import dev.lynkco.probe.worker.WorkerLedger
import dev.lynkco.probe.worker.ScheduleWorker
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.model.DailyTaskSetting
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortingIntegrationTest {
    private class Q(val bodies: MutableList<String>) : HttpTransport {
        val urls = ArrayList<String>()
        var i = 0
        override fun execute(request: HttpRequest): HttpResponse { urls += request.url; return HttpResponse(200, bodies.getOrElse(i++) { "{}" }) }
    }

    @Test fun it01PhoneFlowOrderUsesGricListThenUspState() = runBlocking {
        val q = Q(mutableListOf(
            "{\"code\":\"0\",\"data\":{\"accessCode\":\"ac\"}}",
            "{\"code\":\"0\",\"data\":{\"token\":\"jwt\"}}",
            "{\"code\":\"0\",\"data\":[{\"vin\":\"LSVAA4187N2188881\",\"seriesName\":\"X300\",\"defaultCarFlag\":true}]}"))
        val gric = GricApi(secrets = { GricSecrets("s", lynkcoAppsecret = "") }, transport = q,
            appSecrets = { LynkCoSecrets("k", "s", "c", "l") }, phoneListMode = true)
        val ac = gric.getAccessCode("tok") as LynkCoResult.Ok
        val jwt = gric.getGricJwt(ac.value, "dev") as LynkCoResult.Ok
        val listed = gric.phoneFavoriteVehicles(jwt.value, "dev") as LynkCoResult.Ok
        val veh = (listed.value as PhoneVehicleListResult.Ok).vehicles
        val pick = VehicleSelectionPolicy.pick(veh, null)!!.vehicle
        assertTrue(q.urls[0].contains("access-code")); assertTrue(q.urls[2].contains("favorite-vehicles"))
        val uq = Q(mutableListOf("{\"code\":\"success\",\"data\":{\"basicVehicleStatus\":{\"chargeLevelPct\":50}}}"))
        val usp = UspApi(config = { UspConfig("k", "s", "c", "st", "https://u") }, transport = uq)
        assertTrue(usp.queryVehicleState(pick.vin, "tok", "dev") is UspResult.Ok)
        assertTrue(uq.urls[0].contains("uspAggregation/queryVehicleState"))
        assertEquals(0, q.urls.count { it.contains("vehicle-detail", true) })
    }

    @Test fun it03StaleReplyAfterSwitchIsDropped() {
        val vs = VehicleSession(clock = { 1L }, newCtx = { "ctx" })
        val a = LynkCoVehicle("LSVAA4187N2188881", "S1"); val b = LynkCoVehicle("LSVAA4187N2188881", "S1")
        vs.setVehicles("acct", listOf(a)); vs.select(a.vehicleKey)
        val snap = vs.snapshot(1L)!!
        vs.setVehicles("acct", listOf(LynkCoVehicle("LSVAA4187N2188881", "S2")))
        assertFalse(vs.stillCurrent(snap, 1L))
        assertFalse(vs.commitStatus(snap, 1L, VehicleStatus(batteryPct = 1)))
    }

    @Test fun it07PhoneSelectionDoesNotGrantWatchAuthorization() {
        val phone = PhoneVehicleSession()
        phone.setList("a", listOf(LynkCoVehicle("LSVAA4187N2188881", "S1")))
        phone.select(phone.vehicles()[0].vehicleKey)
        val watch = VehicleSession()
        watch.setVehicles("a", listOf(LynkCoVehicle("LSVAA4187N2188881", "S1")))
        assertNull(watch.selection())
        assertEquals(phone.selected()!!.vehicleKey, phone.selectedKey())
    }

    @Test fun it09LogoutClearsPhoneCachesAndSelection() {
        val phone = PhoneVehicleSession(); phone.setList("a", listOf(LynkCoVehicle("LSVAA4187N2188881", "S1")))
        phone.select(phone.vehicles()[0].vehicleKey)
        val cache = PhoneStatusCache(); cache.put("a", phone.selectedKey()!!, VehicleStatusRich(chargeLevelPct = 1.0))
        phone.clear(); cache.clearAll()
        assertNull(phone.account()); assertNull(cache.get("a", "")); assertNull(phone.selectedKey())
    }

    @Test fun it02SameTaskOnlyOnceAndWritePolicySeparated() {
        assertEquals(0, RequestPolicy.accountRetryBudget(RequestNature.WRITE))
        assertEquals(1, RequestPolicy.accountRetryBudget(RequestNature.READ))
        val ledger = WorkerLedger(); val w = ScheduleWorker(ledger)
        val s = ScheduleSettings(signin = DailyTaskSetting(true, "08:30", false, 30))
        val t = dev.lynkco.probe.domain.usecase.ScheduleTime.targetMinutes("08:30", "2026-12-22", "signin", 30)
        val ctx = WorkerContext("a", "2026-12-22", t, 1, true)
        val d = w.decideSignin(ctx, s); assertTrue(d.run); ledger.markProcessed(d.taskKey!!, "ok")
        assertFalse(w.decideSignin(ctx, s).run)
    }

    @Test fun it04SimulatedControlFlowIsOfflineOnly() {
        val g = dev.lynkco.probe.domain.usecase.PhoneControlGate(clock = { 1L }, newId = { "p1" })
        assertEquals("CONTROL_DISABLED", (g.request(dev.lynkco.probe.data.remote.usp.PhoneControlIntent(
            dev.lynkco.probe.data.remote.usp.PhoneControlKind.AC_ON, temperatureC = 24.0), "a", "v", 1, 1)
            as dev.lynkco.probe.domain.usecase.PhoneGateOutcome.Reject).code)
        assertFalse(g.enabled)
    }

    @Test fun it05ScheduleWindowDoesNotBackfillYesterday() {
        val w = ScheduleWorker(WorkerLedger())
        val ctx = WorkerContext("a", "2026-12-22", 30, 1, true) // 00:30, way before 08:30
        val s = ScheduleSettings(signin = DailyTaskSetting(true, "08:30", false, 30))
        assertFalse(w.decideSignin(ctx, s).run)
    }

    @Test fun it06ReminderPathHasNoControlWrite() {
        val w = ScheduleWorker(WorkerLedger())
        val d = w.decideAcReminders(WorkerContext("a", "2026-12-22", 510, 1, true, "v"),
            ScheduleSettings(acSchedules = listOf(dev.lynkco.probe.domain.model.AcSchedule("s", "a", "v", true, setOf(2), "08:30", 24.0))))
        assertTrue(d.any { it.action == "AC_REMIND" })
        assertEquals(0, w.decideAcReminders(WorkerContext("a", "2026-12-22", 510, 1, false, "v"), ScheduleSettings(acSchedules = listOf(dev.lynkco.probe.domain.model.AcSchedule("s", "a", "v", true, setOf(2), "08:30", 24.0)))).count { it.run })
    }
}
