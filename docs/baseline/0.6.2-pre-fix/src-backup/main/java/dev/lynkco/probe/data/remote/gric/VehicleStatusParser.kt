package dev.lynkco.probe.data.remote.gric
import dev.lynkco.probe.domain.model.VehicleStatus


import org.json.JSONArray
import org.json.JSONObject

object VehicleStatusParser {
    private const val MAX_KM = 1500

    // 真机 2026-12-20 实测（4.2.9 响应）：electricVehicleStatus.chargeLevel=93.8（%）、
    // electricVehicleStatus.distanceToEmptyOnBatteryOnly=94（km）、basic.combinedDistanceToEmpty=487、
    // basic.distanceToEmpty=393（燃油）、runningStatus.fuelLevelPct=42、drivingSafetyStatus.centralLockingStatus=1、
    // drivingSafetyStatus.trunkLockStatus=1、updateTime（ms）。
    private val BATTERY = setOf("batterypct", "batterypercent", "powerpercent", "electricitypercent", "soc", "batterylevel", "chargelevel")

    /** 有显式 km 单位的候选（不做米->公里换算）。 */
    private val RANGE_ELECTRIC_KM = setOf("electricrangekm", "pureelectricrangekm", "electricmileagekm")
    /** 未带单位后缀的 electric 候选（历史约定：按量级归一）。 */
    private val RANGE_ELECTRIC = setOf("electricrange", "pureelectricrange", "electricmileage", "pureelectricmileage", "distancetoemptyonbatteryonly")
    private val RANGE_OTHER_KM = setOf("rangekm", "comprehensiverangekm", "drivingrangekm", "totalrangekm")
    private val RANGE_OTHER = setOf("comprehensiverange", "drivingrange", "endurancemileage", "totalrange", "combineddistanceToempty".lowercase())

    // 真机响应同时有 fuelLevel(25.6)/fuelLevelPct(42) → 不能再用模糊的 fuellevel 候选（会先命中 25.6）；
    private val FUEL_PCT = setOf("fuelpercent", "oilpercent", "fuelpct", "fuellevelpct")
    private val FUEL_RANGE_KM = setOf("fuelrangekm", "oilrangekm")
    private val FUEL_RANGE = setOf("fuelrange", "oilrange", "fuelmileage", "distancetoempty")
    private val CHARGING = setOf("charging", "ischarging", "chargestatus")
    private val DOORS_LOCKED = setOf("doorslocked", "doorlockstatus", "lockstatus", "centrallockingstatus")
    private val WINDOWS_CLOSED = setOf("windowsclosed", "windowstatus")
    private val TRUNK_LOCKED = setOf("trunklocked", "trunkstatus", "trunklockstatus")
    private val SAMPLED_AT = setOf("sampledat", "collecttime", "sampletime", "datatime", "timestamp", "reporttime", "updatetime")

    private data class RawRange(val name: String, val value: Double, val explicitUnit: Boolean)

    fun parse(raw: String, queriedAt: Long): VehicleStatus {
        if (raw.length > 64_000) return VehicleStatus(queriedAt = queriedAt, issues = listOf("响应超过 64KB 已拒绝"), hasSnapshot = false)
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: return VehicleStatus(queriedAt = queriedAt, issues = listOf("响应不是 JSON 对象"), hasSnapshot = false)
        val issues = mutableListOf<String>()
        fun number(names: Set<String>): Pair<String, Double>? {
            val found = find(root, names, 0) ?: return null
            // 真机响应里数值是字符串（"93.8" / "94"）→ Number 与数字字符串都接受。
            val d = when (val v = found.second) {
                is Number -> v.toDouble()
                is String -> v.trim().toDoubleOrNull()
                else -> null
            } ?: return null
            return found.first to d
        }
        fun pct(names: Set<String>, label: String): Int? {
            val (name, v) = number(names) ?: return null
            val x = if (v > 0 && v < 1) v * 100 else v
            if (x < 0 || x > 100) { issues += "$label 越界: $name=$v"; return null }
            return Math.round(x).toInt()
        }
        /** [explicitUnit] 为 true（字段名带 Km 后缀）时不按量级换算；否则沿用历史量级归一。 */
        fun km(name: String, v: Double, explicitUnit: Boolean, label: String): Int? {
            val x = if (!explicitUnit && v > 2000) v / 1000.0 else v
            if (x < 0 || x > MAX_KM) { issues += "$label 越界: $name=$v"; return null }
            return Math.round(x).toInt()
        }
        fun rangeOf(kmNames: Set<String>, plainNames: Set<String>): RawRange? {
            number(kmNames)?.let { (n, v) -> return RawRange(n, v, true) }
            number(plainNames)?.let { (n, v) -> return RawRange(n, v, false) }
            return null
        }
        val e = rangeOf(RANGE_ELECTRIC_KM, RANGE_ELECTRIC)
        val c = rangeOf(RANGE_OTHER_KM, RANGE_OTHER)
        val picked = e ?: c
        val rangeKm: Int? = if (picked == null) null else km(picked.name, picked.value, picked.explicitUnit, "续航")
        val rangeKind: String? = when { e != null -> "electric"; c != null -> "comprehensive"; else -> null }
        val f = rangeOf(FUEL_RANGE_KM, FUEL_RANGE)
        val fuelRangeKm: Int? = if (f == null) null else km(f.name, f.value, f.explicitUnit, "燃油续航")
        val sampledRaw = number(SAMPLED_AT)?.second
        val sampledAt = sampledRaw?.let { if (it < 10_000_000_000.0) (it * 1000).toLong() else it.toLong() }
        val batteryPct = pct(BATTERY, "动力电量")
        val fuelPct = pct(FUEL_PCT, "油量")
        val charging = boolField(root, CHARGING)
        val doorsLocked = boolField(root, DOORS_LOCKED)
        val windowsClosed = boolField(root, WINDOWS_CLOSED)
        val trunkLocked = boolField(root, TRUNK_LOCKED)
        // C04：至少有一个「状态字段」非空才算拿到了快照；单独 sampledAt 不算状态快照；
        // 有 issues 说明字段在但越界 → 仍是快照（保留 issues 提示，不误报 EMPTY_SNAPSHOT）。
        val hasSnapshot = listOf(batteryPct, rangeKm, fuelPct, fuelRangeKm, charging, doorsLocked, windowsClosed, trunkLocked)
            .any { it != null } || issues.isNotEmpty()
        return VehicleStatus(
            batteryPct = batteryPct,
            rangeKm = rangeKm,
            rangeKind = rangeKind,
            fuelPct = fuelPct,
            fuelRangeKm = fuelRangeKm,
            charging = charging,
            doorsLocked = doorsLocked,
            windowsClosed = windowsClosed,
            trunkLocked = trunkLocked,
            sampledAt = sampledAt,
            queriedAt = queriedAt,
            issues = issues,
            hasSnapshot = hasSnapshot,
        )
    }

    /**
     * C03：返回响应里出现的 vin（若有）——用于核对「返回数据属于已选车辆」。
     * 响应不带 vin 时返回 null（无法核实；请求头 x-vehicle-identifier 已绑定已选车辆）。
     */
    fun vinOf(raw: String): String? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val found = find(root, setOf("vin"), 0) ?: return null
        return found.second.toString().trim().takeIf { it.isNotBlank() }
    }

    /** B09：布尔字段按原始 JSON 值判定（Boolean / 1·0 / "true"·"false"），不能先过 Number 筛选。 */
    private fun boolField(root: JSONObject, names: Set<String>): Boolean? {
        val found = find(root, names, 0) ?: return null
        return when (val v = found.second) {
            is Boolean -> v
            is Number -> when (v.toDouble()) { 1.0 -> true; 0.0 -> false; else -> null }
            is String -> when (v.trim().lowercase()) { "1", "true" -> true; "0", "false" -> false; else -> null }
            else -> null
        }
    }

    private fun find(node: Any?, names: Set<String>, depth: Int): Pair<String, Any>? {
        if (node == null || depth > 8) return null
        if (node is JSONObject) {
            for (k in node.keys()) if (k.lowercase() in names) {
                val v = node.opt(k)
                if (v != null && v != JSONObject.NULL) return k to v
            }
            for (k in node.keys()) { val r = find(node.opt(k), names, depth + 1); if (r != null) return r }
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) { val r = find(node.opt(i), names, depth + 1); if (r != null) return r }
        }
        return null
    }
}