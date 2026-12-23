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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleModelsTest {
    private val now = 1_700_000_000_000L

    @Test fun parsesBatteryAndElectricRange() {
        val s = VehicleStatusParser.parse("{\"code\":0,\"data\":{\"batteryPercent\":75,\"electricRange\":320,\"sampledAt\":1800000000}}", now)
        assertEquals(75, s.batteryPct)
        assertEquals(320, s.rangeKm)
        assertEquals("electric", s.rangeKind)
        assertEquals(1800000000000L, s.sampledAt)
        assertEquals(now, s.queriedAt)
        assertTrue(s.issues.isEmpty())
    }

    @Test fun acceptsZeroAndHundredPercent() {
        assertEquals(0, VehicleStatusParser.parse("{\"data\":{\"batteryPct\":0}}", now).batteryPct)
        assertEquals(100, VehicleStatusParser.parse("{\"data\":{\"batteryPct\":100}}", now).batteryPct)
    }

    @Test fun missingFieldsStayNullNotZero() {
        val s = VehicleStatusParser.parse("{\"data\":{}}", now)
        assertNull(s.batteryPct); assertNull(s.rangeKm); assertNull(s.rangeKind); assertNull(s.sampledAt)
    }

    @Test fun rejectsOutOfRangeUnits() {
        val s = VehicleStatusParser.parse("{\"data\":{\"batteryPercent\":150,\"electricRange\":-5}}", now)
        assertNull(s.batteryPct); assertNull(s.rangeKm)
        assertEquals(2, s.issues.size)
    }

    @Test fun fractionBatteryIsNormalizedAndMetersToKm() {
        val s = VehicleStatusParser.parse("{\"data\":{\"batteryPercent\":0.5,\"electricRange\":210000}}", now)
        assertEquals(50, s.batteryPct)
        assertEquals(210, s.rangeKm)
    }

    @Test fun comprehensiveRangeKindWhenOnlyRangeKm() {
        val s = VehicleStatusParser.parse("{\"data\":{\"rangeKm\":210}}", now)
        assertEquals(210, s.rangeKm)
        assertEquals("comprehensive", s.rangeKind)
    }

    @Test fun malformedJsonDoesNotThrow() {
        val s = VehicleStatusParser.parse("not-json", now)
        assertNull(s.batteryPct)
        assertTrue(s.issues.isNotEmpty())
        assertNull(VehicleStatusParser.parse("{\"data\":{}}", now).batteryPct)
    }

    @Test fun vehicleKeyIsStableAndNotRawVin() {
        val vin = "LSVAA4187N2188888"
        val k = VehicleIds.key(vin)
        assertEquals(12, k.length)
        assertFalse(k.contains(vin))
        assertEquals(k, VehicleIds.key(vin))
        val car = LynkCoVehicle(vin, "S1", plateNo = "沪A12345", modelName = "X300")
        assertEquals(k, car.vehicleKey)
        assertFalse(car.vehicleKey.contains(vin))
    }

    @Test fun boolFieldsFromNumber() {
        val s = VehicleStatusParser.parse("{\"data\":{\"charging\":1,\"doorsLocked\":0}}", now)
        assertEquals(true, s.charging)
        assertEquals(false, s.doorsLocked)
    }

    // ---- B09：字段名带单位后缀的按字段单位，不按量级猜；布尔按 JSON 值 ----
    @Test fun explicitKmSuffixIsNotTreatedAsMeters() {
        val s = VehicleStatusParser.parse("{\"data\":{\"rangeKm\":2500}}", now)
        assertNull(s.rangeKm)                       // 不显示为 3 km
        assertTrue(s.issues.isNotEmpty())            // 越界 -> 未提供 + 字段异常
        val ok = VehicleStatusParser.parse("{\"data\":{\"rangeKm\":600}}", now)
        assertEquals(600, ok.rangeKm)
        assertEquals("comprehensive", ok.rangeKind)
    }

    @Test fun explicitElectricRangeKmKeepsUnit() {
        val s = VehicleStatusParser.parse("{\"data\":{\"electricRangeKm\":450}}", now)
        assertEquals(450, s.rangeKm); assertEquals("electric", s.rangeKind)
    }

    @Test fun booleanJsonValuesAreNotLost() {
        val s = VehicleStatusParser.parse("{\"data\":{\"charging\":true,\"doorsLocked\":false,\"windowsClosed\":true}}", now)
        assertEquals(true, s.charging)
        assertEquals(false, s.doorsLocked)
        assertEquals(true, s.windowsClosed)
        assertTrue(s.issues.isEmpty())
    }
    // ---- BATCH-fix-02：C08 原始精度边界 + C04 空快照标志 ----
    @Test fun c08ZeroIsValidAndBoundariesUseRawPrecision() {
        val zero = VehicleStatusParser.parse("{\"data\":{\"rangeKm\":0}}", now)
        assertEquals(0, zero.rangeKm); assertTrue(zero.issues.isEmpty())
        assertEquals(1500, VehicleStatusParser.parse("{\"data\":{\"rangeKm\":1500}}", now).rangeKm)
        val over = VehicleStatusParser.parse("{\"data\":{\"rangeKm\":1500.5}}", now)
        assertNull(over.rangeKm); assertTrue(over.issues.isNotEmpty())
        assertEquals(124, VehicleStatusParser.parse("{\"data\":{\"rangeKm\":123.6}}", now).rangeKm)
    }

    @Test fun c08NegativePlainRangeUsesRawPrecision() {
        val s = VehicleStatusParser.parse("{\"data\":{\"electricRange\":-0.5}}", now)
        assertNull(s.rangeKm); assertTrue(s.issues.isNotEmpty())
    }

    @Test fun c04HasSnapshotDistinguishesEmptyFromPartial() {
        assertFalse(VehicleStatusParser.parse("{\"success\":true,\"data\":null}", now).hasSnapshot)
        assertFalse(VehicleStatusParser.parse("{\"data\":{}}", now).hasSnapshot)
        assertTrue(VehicleStatusParser.parse("{\"data\":{\"batteryPercent\":75}}", now).hasSnapshot)
    }


    // ---- peer S2 5.3 修复后追加 ----
    @Test fun c04SampledAtAloneIsNotAStatusSnapshot() {
        assertFalse(VehicleStatusParser.parse("{\"data\":{\"sampledAt\":1800000000}}", now).hasSnapshot)
    }

    @Test fun c04OutOfRangeFieldStillCountsAsSnapshotWithIssues() {
        val s = VehicleStatusParser.parse("{\"data\":{\"batteryPercent\":150}}", now)
        assertTrue(s.hasSnapshot); assertTrue(s.issues.isNotEmpty())
    }


    // ---- BATCH-fix-06：真机 4.2.9 status/latest 真实字段（脱敏合成值）----
    @Test fun c09RealResponseShapeIsParsed() {
        val raw = """{"code":"0","data":{"electricVehicleStatus":{"chargeLevel":"93.8","distanceToEmptyOnBatteryOnly":"94"},"basic":{"combinedDistanceToEmpty":"487","distanceToEmpty":"393"},"runningStatus":{"fuelLevelPct":"42"},"drivingSafetyStatus":{"centralLockingStatus":"1","trunkLockStatus":"1"},"updateTime":1797760268720}}"""
        val s = VehicleStatusParser.parse(raw, now)
        assertEquals(94, s.batteryPct); assertEquals(94, s.rangeKm); assertEquals("electric", s.rangeKind)
        assertEquals(42, s.fuelPct); assertEquals(393, s.fuelRangeKm)
        assertEquals(true, s.doorsLocked); assertEquals(true, s.trunkLocked)
        assertEquals(1797760268720L, s.sampledAt); assertTrue(s.hasSnapshot)
    }

}