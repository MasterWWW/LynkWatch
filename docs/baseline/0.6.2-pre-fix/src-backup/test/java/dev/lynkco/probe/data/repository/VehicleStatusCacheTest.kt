package dev.lynkco.probe.data.repository

import dev.lynkco.probe.domain.model.VehicleStatusRich
import dev.lynkco.probe.domain.model.VehicleStatusRichParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VehicleStatusCacheTest {
    @Test fun cacheIsIsolatedByAccountAndVehicle() {
        val c = PhoneStatusCache()
        val s = VehicleStatusRich(chargeLevelPct = 50.0)
        c.put("a", "v", s)
        assertNotNull(c.get("a", "v")); assertNull(c.get("b", "v")); assertNull(c.get("a", "w"))
        c.clearAccount("a"); assertNull(c.get("a", "v"))
    }

    @Test fun clearVehicleOnRevokeAndSwitch() {
        val c = PhoneStatusCache()
        c.put("a", "v", VehicleStatusRich(chargeLevelPct = 50.0))
        c.clearVehicle("a", "v"); assertNull(c.get("a", "v"))
    }

    @Test fun sampledAtAndQueriedAtAreDifferentConcepts() {
        val r = VehicleStatusRichParser.parse(JSONObject("{\"basicVehicleStatus\":{\"chargeLevelPct\":50},\"updateTime\":1700000000000}"), 1700000300000L)
        assertEquals(1700000000000L, r.sampledAt); assertEquals(1700000300000L, r.queriedAt)
        val noSample = VehicleStatusRichParser.parse(JSONObject("{\"basicVehicleStatus\":{\"chargeLevelPct\":50}}"), 7L)
        assertNull(noSample.sampledAt)
    }

    @Test fun phoneCacheDoesNotShareWithWatchStatus() {
        val phone = PhoneStatusCache()
        phone.put("a", "v", VehicleStatusRich(chargeLevelPct = 1.0))
        val watch = dev.lynkco.probe.data.repository.VehicleSession()
        watch.rememberStatus(VehicleSelection("a", "v", "c", 1L),
            dev.lynkco.probe.domain.model.VehicleStatus(batteryPct = 99))
        assertEquals(99, watch.cachedStatus("a", "v")?.batteryPct)
        assertEquals(1.0, phone.get("a", "v")!!.chargeLevelPct!!, 0.0)
    }
}
