package dev.lynkco.probe.domain.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleStatusRichTest {
    private fun full(): JSONObject = JSONObject(
        "{\"vin\":\"LSVAA4187N2188881\",\"updateTime\":1700000000000," +
        "\"basicVehicleStatus\":{\"chargeLevelPct\":93.8,\"distanceToEmptyOnBatteryOnly\":94,\"distanceToEmpty\":393," +
        "\"fuelLevelPct\":42,\"usageMode\":2,\"preClimateActive\":true,\"odometer\":12345}," +
        "\"vehicleClimateStatus\":{\"airBlowerActive\":false,\"defrostActive\":true,\"steerWhlHeatgAvlSts\":1,\"drvHeatSts\":2,\"passHeatingSts\":0," +
        "\"rapidCoolingActive\":false,\"rapidWarmingActive\":true}," +
        "\"vehicleEnvironmentStatus\":{\"interiorTemp\":22.5,\"exteriorTemp\":-3.5,\"relHumSts\":40,\"interiorPM25\":35,\"exteriorPM25\":80}," +
        "\"vehicleTyreStatus\":{\"tyreStatusDriver\":230,\"tyreTempDriver\":30,\"tyrePreWarningDriver\":0," +
        "\"tyreStatusPassenger\":231,\"tyreTempPassenger\":31,\"tyrePreWarningPassenger\":1," +
        "\"tyreStatusDriverRear\":232,\"tyreTempDriverRear\":32,\"tyrePreWarningDriverRear\":7," +
        "\"tyreStatusPassengerRear\":233,\"tyreTempPassengerRear\":33,\"tyrePreWarningPassengerRear\":2}," +
        "\"vehicleMaintainStatus\":{\"distanceToService\":9000,\"daysToService\":100,\"engineHrsToService\":50,\"serviceWarningStatus\":0,\"engineOilLevelStatus\":1}," +
        "\"vehicleEngineStatus\":{\"engineCoolantLevelStatus\":0,\"brakeFluidLevelStatus\":0,\"washerFluidLevelStatus\":7}," +
        "\"vehicleDoorCoverStatus\":{\"centralLockingStatus\":1,\"doorLockStatusDriver\":2,\"doorLockStatusPassenger\":2," +
        "\"trunkOpenStatus\":0,\"trunkLockStatus\":2,\"doorOpenStatusDriver\":0}," +
        "\"vehicleWindowStatus\":{\"winPosDriver\":0,\"sunroofPos\":0,\"curtainPos\":0}," +
        "\"vehicleLocationStatus\":{\"latitude\":\"30.123456\",\"longitude\":\"120.123456\",\"altitude\":10," +
        "\"marsCoordinates\":false,\"posCanBeTrusted\":true,\"carLocatorStatUploadEn\":true}," +
        "\"vehicleRunningStatus\":{\"odometer\":999}}"
    )

    @Test fun fullSampleMapsAllFields() {
        val r = VehicleStatusRichParser.parse(full(), 1700000500000L)
        assertEquals(93.8, r.chargeLevelPct!!, 0.001)
        assertEquals(94.0, r.electricRangeKm!!, 0.001); assertEquals(393.0, r.fuelRangeKm!!, 0.001)
        assertEquals(42.0, r.fuelLevelPct!!, 0.001)
        assertEquals(22.5, r.interiorTempC!!, 0.001); assertEquals(-3.5, r.exteriorTempC!!, 0.001)
        assertEquals(40.0, r.humidityPct!!, 0.001)
        assertEquals(230.0, r.tyreFl!!.pressureKpa!!, 0.001); assertEquals(231.0, r.tyreFr!!.pressureKpa!!, 0.001)
        assertEquals(232.0, r.tyreRl!!.pressureKpa!!, 0.001); assertEquals(233.0, r.tyreRr!!.pressureKpa!!, 0.001)
        assertEquals(9000.0, r.distanceToServiceKm!!, 0.001); assertEquals(1, r.engineOilLevelStatus)
        assertEquals(35.0, r.interiorPm25!!, 0.001); assertEquals(80.0, r.exteriorPm25!!, 0.001)
        assertEquals(1, r.centralLockingStatus); assertEquals(30.123456, r.latitude!!, 0.000001)
        assertEquals(false, r.airBlowerActive); assertEquals(true, r.defrostActive); assertEquals(2, r.driverSeatHeatStatus)
        assertEquals(999.0, r.odometerKm!!, 0.001); assertEquals(1700000000000L, r.sampledAt)
        assertEquals(1700000500000L, r.queriedAt); assertTrue(r.hasSnapshot)
    }

    @Test fun emptyAndMinimalSamples() {
        assertFalse(VehicleStatusRichParser.parse(JSONObject(), 1L).hasSnapshot)
        val zero = VehicleStatusRichParser.parse(JSONObject("{\"basicVehicleStatus\":{\"chargeLevelPct\":0}}"), 2L)
        assertTrue(zero.hasSnapshot); assertEquals(0.0, zero.chargeLevelPct!!, 0.0)
        val nums = VehicleStatusRichParser.parse(JSONObject("{\"basicVehicleStatus\":{\"chargeLevelPct\":\"55.5\"}}"), 2L)
        assertEquals(55.5, nums.chargeLevelPct!!, 0.001)
    }

    @Test fun outOfRangeAndUnknownEnumGoToIssuesNotNormal() {
        val r = VehicleStatusRichParser.parse(JSONObject("{\"basicVehicleStatus\":{\"chargeLevelPct\":120}," +
            "\"vehicleMaintainStatus\":{\"engineOilLevelStatus\":5}}"), 5L)
        assertNull(r.chargeLevelPct); assertTrue(r.issues.any { it.contains("chargeLevelPct") })
        assertTrue(r.issues.any { it.contains("engineOilLevelStatus") })
    }

    @Test fun odometerFallsBackToBasicWhenRunningMissing() {
        val r = VehicleStatusRichParser.parse(JSONObject("{\"basicVehicleStatus\":{\"odometer\":123}}"), 5L)
        assertEquals(123.0, r.odometerKm!!, 0.001)
    }

    @Test fun onlyIllegalFieldsHaveNoSnapshot() {
        // 仅含非法字段（越界/未知枚举）不得判定成功、不得写缓存。
        val r = VehicleStatusRichParser.parse(JSONObject("{\"basicVehicleStatus\":{\"chargeLevelPct\":120}," +
            "\"vehicleMaintainStatus\":{\"engineOilLevelStatus\":5}}"), 5L)
        assertFalse(r.hasSnapshot)
        assertTrue(r.issues.isNotEmpty())
    }

    @Test fun mismatchedVinHasNoSnapshot() {
        val r = VehicleStatusRichParser.parse(JSONObject("{\"vin\":\"LSVAA4187N2188882\"," +
            "\"basicVehicleStatus\":{\"chargeLevelPct\":50}}"), 5L, vinFromRequest = "LSVAA4187N2188881")
        assertFalse(r.hasSnapshot)
        assertTrue(r.issues.any { it.contains("vin") })
    }

    @Test fun untrustedOrStaleLocationIsFlagged() {
        val r = VehicleStatusRichParser.parse(JSONObject("{\"vehicleLocationStatus\":{\"latitude\":30.1,\"longitude\":120.2," +
            "\"posCanBeTrusted\":false,\"carLocatorStatUploadEn\":true}}"), 5L)
        assertNotNull(r.latitude); assertTrue(r.locationStale)
    }
}
