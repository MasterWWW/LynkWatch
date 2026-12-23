package dev.lynkco.probe.domain.model

import org.json.JSONObject

data class TyreStatus(val pressureKpa: Double? = null, val tempC: Double? = null, val warning: Int? = null)

/** 手机 USP 车况富字段（第 6.6 节）。空值一律 null；合法 0 保留；异常记入 issues。 */
data class VehicleStatusRich(
    val vin: String? = null,
    val chargeLevelPct: Double? = null,
    val electricRangeKm: Double? = null,
    val fuelRangeKm: Double? = null,
    val fuelLevelPct: Double? = null,
    val interiorTempC: Double? = null,
    val exteriorTempC: Double? = null,
    val humidityPct: Double? = null,
    val tyreFl: TyreStatus? = null,
    val tyreFr: TyreStatus? = null,
    val tyreRl: TyreStatus? = null,
    val tyreRr: TyreStatus? = null,
    val distanceToServiceKm: Double? = null,
    val daysToService: Int? = null,
    val engineHrsToService: Double? = null,
    val serviceWarningStatus: Int? = null,
    val odometerKm: Double? = null,
    val engineOilLevelStatus: Int? = null,
    val coolantLevelStatus: Int? = null,
    val brakeFluidLevelStatus: Int? = null,
    val washerFluidLevelStatus: Int? = null,
    val interiorPm25: Double? = null,
    val exteriorPm25: Double? = null,
    val centralLockingStatus: Int? = null,
    val doorLockDriver: Int? = null,
    val doorLockPassenger: Int? = null,
    val doorLockDriverRear: Int? = null,
    val doorLockPassengerRear: Int? = null,
    val doorOpenDriver: Int? = null,
    val doorOpenPassenger: Int? = null,
    val doorOpenDriverRear: Int? = null,
    val doorOpenPassengerRear: Int? = null,
    val winPosDriver: Int? = null,
    val winPosPassenger: Int? = null,
    val winPosDriverRear: Int? = null,
    val winPosPassengerRear: Int? = null,
    val sunroofPos: Int? = null,
    val curtainPos: Int? = null,
    val trunkOpenStatus: Int? = null,
    val trunkLockStatus: Int? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val marsCoordinates: Boolean? = null,
    val posCanBeTrusted: Boolean? = null,
    val carLocatorStatUploadEn: Boolean? = null,
    val locationStale: Boolean = false,
    val usageMode: Int? = null,
    val preClimateActive: Boolean? = null,
    val airBlowerActive: Boolean? = null,
    val defrostActive: Boolean? = null,
    val steeringWheelHeatStatus: Int? = null,
    val driverSeatHeatStatus: Int? = null,
    val passengerSeatHeatStatus: Int? = null,
    val rapidCoolingActive: Boolean? = null,
    val rapidWarmingActive: Boolean? = null,
    val sampledAt: Long? = null,
    val queriedAt: Long = 0L,
    val issues: List<String> = emptyList(),
    val hasSnapshot: Boolean = false,
)

/**
 * usp-api.js queryVehicleState 的富字段映射（6.6）。字段枚举不可跨字段套用；
 * 越界、未知枚举与异常单位只记 issue 并置 null，不把未知推断成正常。
 */
object VehicleStatusRichParser {
    private const val MAX_TEMP = 80.0
    private const val MIN_TEMP = -50.0
    private const val MAX_TYRE_KPA = 600.0
    private const val MAX_PM25 = 1000.0

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }

    private class Ctx(val data: JSONObject) {
        val issues = mutableListOf<String>()
        fun obj(key: String): JSONObject? = data.optJSONObject(key)
        fun n(o: JSONObject?, key: String): Double? {
            if (o == null || !o.has(key) || o.isNull(key)) return null
            val v = o.opt(key)
            val d = num(v)
            if (d == null) { issues += "$key 不是数字"; return null }
            if (!d.isFinite()) { issues += "$key 非有限值"; return null }
            return d
        }
        fun int(o: JSONObject?, key: String): Int? = n(o, key)?.toInt()
        fun bool(o: JSONObject?, key: String): Boolean? {
            if (o == null || !o.has(key) || o.isNull(key)) return null
            return when (val v = o.opt(key)) {
                is Boolean -> v
                is Number -> when (v.toInt()) { 1 -> true; 0 -> false; else -> null }
                is String -> when (v.trim().lowercase()) { "1", "true" -> true; "0", "false" -> false; else -> null }
                else -> null
            }
        }
        fun pct(o: JSONObject?, key: String): Double? {
            val d = n(o, key) ?: return null
            if (d < 0.0 || d > 100.0) { issues += "$key 越界: $d"; return null }
            return d
        }
        fun temp(o: JSONObject?, key: String): Double? {
            val d = n(o, key) ?: return null
            if (d < MIN_TEMP || d > MAX_TEMP) { issues += "$key 越界: $d"; return null }
            return d
        }
    }

    fun parse(data: JSONObject, queriedAt: Long, vinFromRequest: String? = null): VehicleStatusRich {
        if (data.length() == 0) return VehicleStatusRich(queriedAt = queriedAt, hasSnapshot = false)
        val c = Ctx(data)
        val b = c.obj("basicVehicleStatus")
        val cs = c.obj("vehicleClimateStatus")
        val env = c.obj("vehicleEnvironmentStatus")
        val ty = c.obj("vehicleTyreStatus")
        val mt = c.obj("vehicleMaintainStatus")
        val eng = c.obj("vehicleEngineStatus")
        val dc = c.obj("vehicleDoorCoverStatus")
        val win = c.obj("vehicleWindowStatus")
        val run = c.obj("vehicleRunningStatus")
        val loc = c.obj("vehicleLocationStatus")

        fun tyre(p: String, t: String, w: String): TyreStatus? {
            if (ty == null) return null
            var pressure = c.n(ty, p)
            if (pressure != null && (pressure < 0 || pressure > MAX_TYRE_KPA)) { c.issues += "$p 越界: $pressure"; pressure = null }
            val temp = c.temp(ty, t)
            val warn = c.int(ty, w)
            if (pressure == null && temp == null && warn == null) return null
            return TyreStatus(pressure, temp, warn)
        }

        val oil = c.int(mt, "engineOilLevelStatus")?.let { if (it in setOf(0, 1, 2, 3, 4, 7)) it else { c.issues += "engineOilLevelStatus 未知枚举: $it"; null } }
        val odometer = c.n(run, "odometer") ?: c.n(b, "odometer")
        val sampled = c.n(data, "updateTime")?.let { if (it < 10_000_000_000.0) (it * 1000).toLong() else it.toLong() }
        val lat = c.n(loc, "latitude")
        val lng = c.n(loc, "longitude")
        val trusted = c.bool(loc, "posCanBeTrusted")
        val upload = c.bool(loc, "carLocatorStatUploadEn")
        val stale = (trusted == false) || (upload == false) || (sampled != null && queriedAt - sampled > 30 * 60_000L)

        // 错车 VIN：响应带 vin 时必须与请求一致；不一致不判成功、不写缓存。
        val dataVin = data.optString("vin").takeIf { it.isNotBlank() }
        val vinMismatch = dataVin != null && vinFromRequest != null && dataVin != vinFromRequest
        if (vinMismatch) c.issues += "vin 与请求车辆不符: " + dataVin

        val rich = VehicleStatusRich(
            vin = dataVin ?: vinFromRequest,
            chargeLevelPct = c.pct(b, "chargeLevelPct"),
            electricRangeKm = c.n(b, "distanceToEmptyOnBatteryOnly")?.also { if (it < 0 || it > 1500) { c.issues += "distanceToEmptyOnBatteryOnly 越界: $it" } }?.takeIf { it in 0.0..1500.0 },
            fuelRangeKm = c.n(b, "distanceToEmpty")?.also { if (it < 0 || it > 1500) { c.issues += "distanceToEmpty 越界: $it" } }?.takeIf { it in 0.0..1500.0 },
            fuelLevelPct = c.pct(b, "fuelLevelPct"),
            interiorTempC = c.temp(env, "interiorTemp"),
            exteriorTempC = c.temp(env, "exteriorTemp"),
            humidityPct = c.pct(env, "relHumSts"),
            tyreFl = tyre("tyreStatusDriver", "tyreTempDriver", "tyrePreWarningDriver"),
            tyreFr = tyre("tyreStatusPassenger", "tyreTempPassenger", "tyrePreWarningPassenger"),
            tyreRl = tyre("tyreStatusDriverRear", "tyreTempDriverRear", "tyrePreWarningDriverRear"),
            tyreRr = tyre("tyreStatusPassengerRear", "tyreTempPassengerRear", "tyrePreWarningPassengerRear"),
            distanceToServiceKm = c.n(mt, "distanceToService"),
            daysToService = c.int(mt, "daysToService"),
            engineHrsToService = c.n(mt, "engineHrsToService"),
            serviceWarningStatus = c.int(mt, "serviceWarningStatus"),
            odometerKm = odometer,
            engineOilLevelStatus = oil,
            coolantLevelStatus = c.int(eng, "engineCoolantLevelStatus"),
            brakeFluidLevelStatus = c.int(eng, "brakeFluidLevelStatus"),
            washerFluidLevelStatus = c.int(eng, "washerFluidLevelStatus"),
            interiorPm25 = c.n(env, "interiorPM25")?.takeIf { it in 0.0..MAX_PM25 },
            exteriorPm25 = c.n(env, "exteriorPM25")?.takeIf { it in 0.0..MAX_PM25 },
            centralLockingStatus = c.int(dc, "centralLockingStatus"),
            doorLockDriver = c.int(dc, "doorLockStatusDriver"),
            doorLockPassenger = c.int(dc, "doorLockStatusPassenger"),
            doorLockDriverRear = c.int(dc, "doorLockStatusDriverRear"),
            doorLockPassengerRear = c.int(dc, "doorLockStatusPassengerRear"),
            doorOpenDriver = c.int(dc, "doorOpenStatusDriver"),
            doorOpenPassenger = c.int(dc, "doorOpenStatusPassenger"),
            doorOpenDriverRear = c.int(dc, "doorOpenStatusDriverRear"),
            doorOpenPassengerRear = c.int(dc, "doorOpenStatusPassengerRear"),
            winPosDriver = c.int(win, "winPosDriver"),
            winPosPassenger = c.int(win, "winPosPassenger"),
            winPosDriverRear = c.int(win, "winPosDriverRear"),
            winPosPassengerRear = c.int(win, "winPosPassengerRear"),
            sunroofPos = c.int(win, "sunroofPos"),
            curtainPos = c.int(win, "curtainPos"),
            trunkOpenStatus = c.int(dc, "trunkOpenStatus"),
            trunkLockStatus = c.int(dc, "trunkLockStatus"),
            latitude = lat, longitude = lng, altitude = c.n(loc, "altitude"),
            marsCoordinates = c.bool(loc, "marsCoordinates"),
            posCanBeTrusted = trusted, carLocatorStatUploadEn = upload, locationStale = stale,
            usageMode = c.int(b, "usageMode"),
            preClimateActive = c.bool(b, "preClimateActive"),
            airBlowerActive = c.bool(cs, "airBlowerActive"),
            defrostActive = c.bool(cs, "defrostActive"),
            steeringWheelHeatStatus = c.int(cs, "steerWhlHeatgAvlSts"),
            driverSeatHeatStatus = c.int(cs, "drvHeatSts"),
            passengerSeatHeatStatus = c.int(cs, "passHeatingSts"),
            rapidCoolingActive = c.bool(cs, "rapidCoolingActive"),
            rapidWarmingActive = c.bool(cs, "rapidWarmingActive"),
            sampledAt = sampled,
            queriedAt = queriedAt,
            issues = c.issues.toList(),
        )
        // 只有可识别的合法字段非空才算拿到快照；仅含非法字段（issues）或错车不得判成功。
        val recognizable = listOf(
            rich.chargeLevelPct, rich.electricRangeKm, rich.fuelRangeKm, rich.fuelLevelPct,
            rich.interiorTempC, rich.exteriorTempC, rich.humidityPct,
            rich.odometerKm, rich.centralLockingStatus,
            rich.doorLockDriver, rich.doorLockPassenger, rich.doorLockDriverRear, rich.doorLockPassengerRear,
            rich.doorOpenDriver, rich.doorOpenPassenger, rich.doorOpenDriverRear, rich.doorOpenPassengerRear,
            rich.winPosDriver, rich.winPosPassenger, rich.winPosDriverRear, rich.winPosPassengerRear,
            rich.sunroofPos, rich.curtainPos, rich.trunkOpenStatus, rich.trunkLockStatus,
            rich.tyreFl, rich.tyreFr, rich.tyreRl, rich.tyreRr,
            rich.distanceToServiceKm, rich.daysToService, rich.engineHrsToService, rich.serviceWarningStatus,
            rich.engineOilLevelStatus, rich.coolantLevelStatus, rich.brakeFluidLevelStatus, rich.washerFluidLevelStatus,
            rich.interiorPm25, rich.exteriorPm25,
            rich.latitude, rich.longitude,
            rich.usageMode, rich.preClimateActive,
            rich.airBlowerActive, rich.defrostActive, rich.steeringWheelHeatStatus,
            rich.driverSeatHeatStatus, rich.passengerSeatHeatStatus, rich.rapidCoolingActive, rich.rapidWarmingActive,
        ).any { it != null }
        return rich.copy(hasSnapshot = recognizable && !vinMismatch)
    }

    fun parseEnvelope(raw: String, queriedAt: Long): VehicleStatusRich? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val data = root.optJSONObject("data") ?: return null
        return parse(data, queriedAt)
    }
}
