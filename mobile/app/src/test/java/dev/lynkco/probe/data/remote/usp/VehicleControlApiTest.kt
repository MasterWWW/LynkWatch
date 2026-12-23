package dev.lynkco.probe.data.remote.usp

import dev.lynkco.probe.domain.model.FindMode
import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.model.PhoneControlKind
import dev.lynkco.probe.domain.model.SeatSide
import dev.lynkco.probe.domain.model.WindowTarget
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleControlApiTest {
    private val vin = "LSVAA4187N2188881"
    private fun build(i: PhoneControlIntent): UspResult<BuiltControl> = VehicleControlApi.build(i, vin)
    private fun ok(i: PhoneControlIntent): JSONObject = (build(i) as UspResult.Ok).value.body

    @Test fun acOnOffTemperatureFormat() {
        val b = ok(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 16.5))
        assertEquals(1, b.getInt("conditioner")); assertEquals(1, b.getInt("operation"))
        assertEquals("16.5", b.getString("temp")); assertEquals(900, b.getInt("duration"))
        assertEquals(2, ok(PhoneControlIntent(PhoneControlKind.AC_OFF, temperatureC = 24.0)).getInt("operation"))
        assertEquals("16.0", ok(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 16.0)).getString("temp"))
        assertEquals("30.0", ok(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 30.0)).getString("temp"))
    }

    @Test fun temperatureBoundsAndStepRejected() {
        for (t in listOf(15.5, 30.5, 23.24, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertTrue(build(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = t)) is UspResult.Err)
        }
        assertTrue(build(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = null)) is UspResult.Err)
    }

    @Test fun cabinVentAndWheelHeat() {
        val v = ok(PhoneControlIntent(PhoneControlKind.CABIN_VENT_ON))
        assertEquals(2, v.getInt("ventilationLevel")); assertEquals(99, v.getJSONArray("ventilations").getInt(0)); assertEquals(60, v.getInt("duration"))
        val w = ok(PhoneControlIntent(PhoneControlKind.WHEEL_HEAT_ON, level = 3))
        assertEquals(8, w.getJSONArray("heats").getInt(0)); assertEquals(3, w.getInt("heatLevel")); assertEquals(1, w.getInt("operation"))
        val off = ok(PhoneControlIntent(PhoneControlKind.WHEEL_HEAT_OFF))
        assertEquals(0, off.getInt("heatLevel")); assertEquals(2, off.getInt("operation"))
    }

    @Test fun seatHeatAndVentDistinguishFieldsAndPositions() {
        val h = ok(PhoneControlIntent(PhoneControlKind.SEAT_HEAT_ON, level = 2, seat = SeatSide.PASSENGER))
        assertEquals(2, h.getJSONArray("heats").getInt(0)); assertEquals(2, h.getInt("heatLevel"))
        assertTrue(!h.has("ventilations"))
        val v = ok(PhoneControlIntent(PhoneControlKind.SEAT_VENT_ON, level = 1, seat = SeatSide.DRIVER))
        assertEquals(1, v.getJSONArray("ventilations").getInt(0)); assertEquals(1, v.getInt("ventilationLevel"))
        assertTrue(build(PhoneControlIntent(PhoneControlKind.SEAT_VENT_ON, level = 1, seat = null)) is UspResult.Err)
    }

    @Test fun rapidBodiesAreExactFixedCombination() {
        val cool = ok(PhoneControlIntent(PhoneControlKind.RAPID_COOL))
        assertEquals("15.5", cool.getString("paaAcTemp")); assertEquals(3, cool.getInt("type")); assertEquals(90, cool.getInt("duration"))
        assertEquals(11, cool.getJSONArray("paaVentilation").getInt(0)); assertEquals(19, cool.getJSONArray("paaVentilation").getInt(1))
        assertEquals(3, cool.getInt("paaVentilationValue")); assertTrue(cool.getBoolean("paaVlt"))
        val heat = ok(PhoneControlIntent(PhoneControlKind.RAPID_HEAT))
        assertEquals("28.5", heat.getString("paaAcTemp")); assertTrue(heat.getBoolean("paaSw")); assertTrue(!heat.getBoolean("paaVlt"))
        assertEquals(11, heat.getJSONArray("paaHeat").getInt(0))
    }

    @Test fun doorWindowFindBodies() {
        val lock = ok(PhoneControlIntent(PhoneControlKind.DOOR_LOCK)); assertEquals(2, lock.getInt("operation")); assertEquals(0, lock.getJSONArray("positions").getInt(0))
        assertEquals(1, ok(PhoneControlIntent(PhoneControlKind.DOOR_UNLOCK)).getInt("operation"))
        assertEquals(1, ok(PhoneControlIntent(PhoneControlKind.TRUNK_OPEN)).getJSONArray("targets").getInt(0))
        val w = ok(PhoneControlIntent(PhoneControlKind.WINDOW_OPEN, window = WindowTarget.ALL_WINDOWS))
        assertEquals(1, w.getJSONArray("position").getInt(0)); assertEquals(100, w.getInt("percent"))
        val wc = ok(PhoneControlIntent(PhoneControlKind.WINDOW_CLOSE, window = WindowTarget.ALL_WINDOWS)); assertEquals(0, wc.getInt("percent"))
        val roof = ok(PhoneControlIntent(PhoneControlKind.WINDOW_OPEN, window = WindowTarget.SUNROOF)); assertTrue(!roof.has("percent")); assertEquals(2, roof.getJSONArray("position").getInt(0))
        assertEquals(1, ok(PhoneControlIntent(PhoneControlKind.FIND, find = FindMode.HONK)).getInt("operation"))
        assertEquals(3, ok(PhoneControlIntent(PhoneControlKind.FIND, find = FindMode.BOTH)).getInt("operation"))
    }

    @Test fun forbiddenExtraFieldsAreRejected() {
        assertTrue(build(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 24.0, level = 2)) is UspResult.Err)
        assertTrue(build(PhoneControlIntent(PhoneControlKind.DOOR_LOCK, seat = SeatSide.DRIVER)) is UspResult.Err)
        assertTrue(build(PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 24.0)).let { it is UspResult.Ok })
        assertNull(VehicleControlApi.build(PhoneControlIntent(PhoneControlKind.WINDOW_OPEN, window = null), vin).let { null })
    }
}
