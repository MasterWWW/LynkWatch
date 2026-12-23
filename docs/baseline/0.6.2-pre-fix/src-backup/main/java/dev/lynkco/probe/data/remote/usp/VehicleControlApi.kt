package dev.lynkco.probe.data.remote.usp

import org.json.JSONArray
import org.json.JSONObject

enum class SeatSide(val code: Int) { DRIVER(1), PASSENGER(2) }
enum class WindowTarget(val code: Int) { ALL_WINDOWS(1), SUNROOF(2), CURTAIN(3), VENT(4) }
enum class FindMode(val code: Int) { HONK(1), FLASH(2), BOTH(3) }

enum class PhoneControlKind {
    AC_ON, AC_OFF, CLIMATE_SET, CABIN_VENT_ON, CABIN_VENT_OFF,
    WHEEL_HEAT_ON, WHEEL_HEAT_OFF, SEAT_HEAT_ON, SEAT_HEAT_OFF, SEAT_VENT_ON, SEAT_VENT_OFF,
    RAPID_COOL, RAPID_HEAT, DOOR_LOCK, DOOR_UNLOCK, TRUNK_OPEN,
    WINDOW_OPEN, WINDOW_CLOSE, FIND,
}

data class PhoneControlIntent(
    val kind: PhoneControlKind,
    val temperatureC: Double? = null,
    val level: Int? = null,
    val seat: SeatSide? = null,
    val window: WindowTarget? = null,
    val find: FindMode? = null,
)

data class BuiltControl(val path: String, val body: JSONObject, val notice: String? = null)

/**
 * 手机 USP 车控报文构造（第 6.5 节全量动作，离线契约验收；不包含任何真实发送入口）。
 * 参数逐项进入校验、确认内容和请求构造，非法参数返回明确错误码，绝不静默改值。
 */
object VehicleControlApi {
    const val CLIMATE_CONTROL = "/api/v1/uspAggregation/climateControl"
    const val TEMPERATURE_INTELLIGENT = "/api/v1/uspAggregation/temperature/intelligent"
    const val DOOR_CONTROL = "/api/v1/uspAggregation/doorControl"
    const val WINDOW_CONTROL = "/api/v1/uspAggregation/windowControl"
    const val SEARCH_LIGHT = "/api/v1/uspAggregation/searchVehicleLight"

    private fun err(code: String, hint: String) = UspResult.Err(UspError("车控报文", UspErrorKind.MISSING_FIELD, code, hint))

    private fun base(vin: String) = JSONObject().put("clientType", 2).put("platform", "2.0").put("vin", vin)

    fun validateTemperature(t: Double?): String? {
        if (t == null) return "TEMP_REQUIRED"
        if (!t.isFinite()) return "TEMP_INVALID"
        if (t < 16.0 || t > 30.0) return "TEMP_RANGE"
        val doubled = t * 2.0
        if (doubled != Math.floor(doubled)) return "TEMP_STEP"
        return null
    }

    fun formatTemp(t: Double): String = String.format(java.util.Locale.US, "%.1f", t)

    private fun extraForbidden(i: PhoneControlIntent, allowTemp: Boolean, allowLevel: Boolean, allowSeat: Boolean, allowWindow: Boolean, allowFind: Boolean): UspResult.Err? {
        if (!allowTemp && i.temperatureC != null) return err("FIELD_NOT_ALLOWED", "该动作不接受温度参数")
        if (!allowLevel && i.level != null) return err("FIELD_NOT_ALLOWED", "该动作不接受档位参数")
        if (!allowSeat && i.seat != null) return err("FIELD_NOT_ALLOWED", "该动作不接受座位参数")
        if (!allowWindow && i.window != null) return err("FIELD_NOT_ALLOWED", "该动作不接受车窗目标参数")
        if (!allowFind && i.find != null) return err("FIELD_NOT_ALLOWED", "该动作不接受寻车模式参数")
        return null
    }

    fun build(intent: PhoneControlIntent, vin: String): UspResult<BuiltControl> {
        if (vin.isBlank()) return err("VIN_REQUIRED", "未选择车辆")
        when (intent.kind) {
            PhoneControlKind.AC_ON, PhoneControlKind.CLIMATE_SET -> {
                extraForbidden(intent, true, false, false, false, false)?.let { return it }
                validateTemperature(intent.temperatureC)?.let { return err(it, "空调温度须 16–30℃、0.5 步进") }
                val b = base(vin).put("conditioner", 1).put("operation", 1)
                    .put("temp", formatTemp(intent.temperatureC!!)).put("duration", 900)
                return UspResult.Ok(BuiltControl(CLIMATE_CONTROL, b,
                    if (intent.kind == PhoneControlKind.CLIMATE_SET) "调温会开启空调，请确认" else null))
            }
            PhoneControlKind.AC_OFF -> {
                extraForbidden(intent, true, false, false, false, false)?.let { return it }
                val t = intent.temperatureC ?: 24.0
                validateTemperature(t)?.let { return err(it, "空调温度须 16–30℃、0.5 步进") }
                val b = base(vin).put("conditioner", 1).put("operation", 2)
                    .put("temp", formatTemp(t)).put("duration", 900)
                return UspResult.Ok(BuiltControl(CLIMATE_CONTROL, b))
            }
            PhoneControlKind.CABIN_VENT_ON, PhoneControlKind.CABIN_VENT_OFF -> {
                extraForbidden(intent, false, false, false, false, false)?.let { return it }
                val b = base(vin).put("operation", if (intent.kind == PhoneControlKind.CABIN_VENT_ON) 1 else 2)
                    .put("ventilationLevel", 2).put("ventilations", JSONArray().put(99)).put("duration", 60)
                return UspResult.Ok(BuiltControl(CLIMATE_CONTROL, b))
            }
            PhoneControlKind.WHEEL_HEAT_ON -> {
                extraForbidden(intent, false, true, false, false, false)?.let { return it }
                val lv = intent.level ?: return err("LEVEL_REQUIRED", "档位必填 1–3")
                if (lv !in 1..3) return err("LEVEL_RANGE", "档位 1–3")
                val b = base(vin).put("operation", 1).put("heatLevel", lv).put("heats", JSONArray().put(8)).put("duration", 900)
                return UspResult.Ok(BuiltControl(CLIMATE_CONTROL, b))
            }
            PhoneControlKind.WHEEL_HEAT_OFF -> {
                extraForbidden(intent, false, false, false, false, false)?.let { return it }
                val b = base(vin).put("operation", 2).put("heatLevel", 0).put("heats", JSONArray().put(8)).put("duration", 900)
                return UspResult.Ok(BuiltControl(CLIMATE_CONTROL, b))
            }
            PhoneControlKind.SEAT_HEAT_ON, PhoneControlKind.SEAT_VENT_ON -> {
                extraForbidden(intent, false, true, true, false, false)?.let { return it }
                val lv = intent.level ?: return err("LEVEL_REQUIRED", "档位必填 1–3")
                if (lv !in 1..3) return err("LEVEL_RANGE", "档位 1–3")
                val seat = intent.seat ?: return err("SEAT_REQUIRED", "主副驾二选一")
                val b = base(vin).put("operation", 1)
                if (intent.kind == PhoneControlKind.SEAT_HEAT_ON) {
                    b.put("heatLevel", lv).put("heats", JSONArray().put(seat.code))
                } else {
                    b.put("ventilationLevel", lv).put("ventilations", JSONArray().put(seat.code))
                }
                b.put("duration", 900)
                return UspResult.Ok(BuiltControl(CLIMATE_CONTROL, b))
            }
            PhoneControlKind.SEAT_HEAT_OFF, PhoneControlKind.SEAT_VENT_OFF -> {
                extraForbidden(intent, false, false, true, false, false)?.let { return it }
                val seat = intent.seat ?: return err("SEAT_REQUIRED", "主副驾二选一")
                val b = base(vin).put("operation", 2)
                if (intent.kind == PhoneControlKind.SEAT_HEAT_OFF) {
                    b.put("heatLevel", 0).put("heats", JSONArray().put(seat.code))
                } else {
                    b.put("ventilationLevel", 0).put("ventilations", JSONArray().put(seat.code))
                }
                b.put("duration", 900)
                return UspResult.Ok(BuiltControl(CLIMATE_CONTROL, b))
            }
            PhoneControlKind.RAPID_COOL, PhoneControlKind.RAPID_HEAT -> {
                extraForbidden(intent, false, false, false, false, false)?.let { return it }
                val b = JSONObject().put("clientType", 2).put("platform", "2.0").put("vin", vin)
                    .put("paa", 0).put("type", 3).put("duration", 90).put("paaAc", true)
                if (intent.kind == PhoneControlKind.RAPID_COOL) {
                    b.put("paaAcTemp", "15.5").put("paaSw", false).put("paaVlt", true)
                        .put("paaVltPos", 8).put("paaVltDuration", 60)
                        .put("paaVentilation", JSONArray().put(11).put(19)).put("paaVentilationValue", 3)
                } else {
                    b.put("paaAcTemp", "28.5").put("paaSw", true).put("paaVlt", false)
                        .put("paaHeat", JSONArray().put(11).put(19)).put("paaHeatValue", 3)
                }
                return UspResult.Ok(BuiltControl(TEMPERATURE_INTELLIGENT, b))
            }
            PhoneControlKind.DOOR_LOCK -> {
                extraForbidden(intent, false, false, false, false, false)?.let { return it }
                return UspResult.Ok(BuiltControl(DOOR_CONTROL, base(vin).put("positions", JSONArray().put(0)).put("operation", 2)))
            }
            PhoneControlKind.DOOR_UNLOCK -> {
                extraForbidden(intent, false, false, false, false, false)?.let { return it }
                return UspResult.Ok(BuiltControl(DOOR_CONTROL, base(vin).put("positions", JSONArray().put(0)).put("operation", 1)))
            }
            PhoneControlKind.TRUNK_OPEN -> {
                extraForbidden(intent, false, false, false, false, false)?.let { return it }
                return UspResult.Ok(BuiltControl(DOOR_CONTROL, base(vin).put("targets", JSONArray().put(1)).put("operation", 1)))
            }
            PhoneControlKind.WINDOW_OPEN, PhoneControlKind.WINDOW_CLOSE -> {
                extraForbidden(intent, false, false, false, true, false)?.let { return it }
                val target = intent.window ?: return err("WINDOW_REQUIRED", "车窗目标必填")
                val open = intent.kind == PhoneControlKind.WINDOW_OPEN
                val b = base(vin).put("position", JSONArray().put(target.code)).put("operation", if (open) 1 else 2)
                if (target == WindowTarget.ALL_WINDOWS) b.put("percent", if (open) 100 else 0)
                return UspResult.Ok(BuiltControl(WINDOW_CONTROL, b))
            }
            PhoneControlKind.FIND -> {
                extraForbidden(intent, false, false, false, false, true)?.let { return it }
                val mode = intent.find ?: return err("FIND_REQUIRED", "寻车模式必填")
                return UspResult.Ok(BuiltControl(SEARCH_LIGHT, base(vin).put("operation", mode.code)))
            }
        }
    }
}
