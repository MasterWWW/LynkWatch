package dev.lynkco.probe.data.remote.gric
import dev.lynkco.probe.domain.model.LynkCoVehicle

import org.json.JSONObject

sealed interface PhoneVehicleListResult {
    data class Ok(val vehicles: List<LynkCoVehicle>, val invalidCount: Int = 0) : PhoneVehicleListResult
    data object Empty : PhoneVehicleListResult
    data object NoValidVehicles : PhoneVehicleListResult
    data class FormatError(val reason: String) : PhoneVehicleListResult
    data class PermissionDenied(val code: String) : PhoneVehicleListResult
    data class TemporaryError(val message: String) : PhoneVehicleListResult
}

/** 手机 GRIC 列表解析（6.1.1）：大寫+17 位校驗+排除 I/O/Q，按返回顺序去重，保留默认标志与车型字段。 */
object PhoneVehicleListParser {
    private val VIN = Regex("^[A-HJ-NPR-Z0-9]{17}$")

    fun normalizeVin(raw: String?): String? {
        val v = raw?.trim()?.uppercase() ?: return null
        return v.takeIf { VIN.matches(it) }
    }

    fun parse(root: JSONObject?): PhoneVehicleListResult {
        if (root == null) return PhoneVehicleListResult.FormatError("响应不是 JSON 对象")
        val code = root.optString("code", "")
        if (code == "401" || code == "403" || root.optString("message").contains("权限")) {
            return PhoneVehicleListResult.PermissionDenied(code.ifBlank { "401" })
        }
        val arr = root.optJSONArray("data") ?: return PhoneVehicleListResult.FormatError("缺少 data 数组")
        if (arr.length() == 0) return PhoneVehicleListResult.Empty
        val seen = HashSet<String>()
        val out = ArrayList<LynkCoVehicle>()
        var invalid = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val vin = normalizeVin(o.optString("vin")) ?: run { invalid++; null } ?: continue
            if (!seen.add(vin)) continue
            out += LynkCoVehicle(
                vin = vin,
                seriesCode = o.optString("seriesCode").ifBlank { o.optString("modelCode") },
                plateNo = o.optString("plateNo").takeIf { it.isNotBlank() },
                modelName = o.optString("seriesName").ifBlank { o.optString("modelName") }.ifBlank { o.optString("modelCode") },
                isDefault = o.optBoolean("defaultCarFlag", false),
                modelCode = o.optString("modelCode"),
                seriesName = o.optString("seriesName"),
            )
        }
        if (out.isEmpty()) return PhoneVehicleListResult.NoValidVehicles
        return PhoneVehicleListResult.Ok(out, invalid)
    }
}
