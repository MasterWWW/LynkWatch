package dev.lynkco.probe.domain.usecase

import dev.lynkco.probe.data.remote.gric.PhoneVehicleListParser
import dev.lynkco.probe.data.remote.gric.PhoneVehicleListResult
import dev.lynkco.probe.domain.model.LynkCoVehicle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleSelectionPolicyTest {
    private fun v(vin: String, def: Boolean = false) = LynkCoVehicle(vin, "S1", null, "X300", def)

    @Test fun priorityIsLastThenDefaultThenFirst() {
        val list = listOf(v("LSVAA4187N2188881"), v("LSVAA4187N2188882", true), v("LSVAA4187N2188883"))
        assertEquals("last", VehicleSelectionPolicy.pick(list, list[2].vehicleKey)?.reason)
        assertEquals("default", VehicleSelectionPolicy.pick(list, "nope")?.reason)
        assertEquals("default", VehicleSelectionPolicy.pick(list, null)?.reason)
    }

    @Test fun noDefaultPicksFirst() {
        val list = listOf(v("LSVAA4187N2188881"), v("LSVAA4187N2188882"))
        assertEquals(list[0].vehicleKey, VehicleSelectionPolicy.pick(list, null)?.vehicle?.vehicleKey)
    }

    @Test fun multipleDefaultsPickFirstDefaultInOrder() {
        val list = listOf(v("LSVAA4187N2188881"), v("LSVAA4187N2188882", true), v("LSVAA4187N2188883", true))
        assertEquals(list[1].vehicleKey, VehicleSelectionPolicy.pick(list, null)?.vehicle?.vehicleKey)
    }

    @Test fun removedLastFallsBackToDefault() {
        val list = listOf(v("LSVAA4187N2188882", true))
        assertEquals("default", VehicleSelectionPolicy.pick(list, "some-old-key")?.reason)
    }

    @Test fun emptyListGivesNull() { assertNull(VehicleSelectionPolicy.pick(emptyList(), null)) }

    @Test fun selectOnlyAcceptsCurrentListMember() {
        val list = listOf(v("LSVAA4187N2188881"))
        assertTrue(VehicleSelectionPolicy.isMember(list, list[0].vehicleKey))
        assertNull(VehicleSelectionPolicy.selectable(list, "not-in-list"))
    }

    @Test fun duplicateInvalidAndCaseAreNormalizedByParser() {
        assertEquals("LSVAA4187N2188881", PhoneVehicleListParser.normalizeVin("  lsvaa4187n2188881 "))
        assertNull(PhoneVehicleListParser.normalizeVin("LSVAA4187N218888O")) // O excluded
        assertNull(PhoneVehicleListParser.normalizeVin("SHORT"))
        val json = JSONObject("{\"data\":[{\"vin\":\"lsvaa4187n2188881\"},{\"vin\":\"LSVAA4187N2188881\"},{\"vin\":\"bad\"}]}")
        val r = PhoneVehicleListParser.parse(json) as PhoneVehicleListResult.Ok
        assertEquals(1, r.vehicles.size); assertEquals(1, r.invalidCount)
        assertEquals(PhoneVehicleListResult.Empty, PhoneVehicleListParser.parse(JSONObject("{\"data\":[]}")))
        assertEquals(PhoneVehicleListResult.NoValidVehicles, PhoneVehicleListParser.parse(JSONObject("{\"data\":[{\"vin\":\"bad\"}]}")))
    }
}
