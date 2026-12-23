package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.domain.model.LynkCoVehicle


data class VehiclePick(val vehicle: LynkCoVehicle, val reason: String)

/**
 * 手机选车三層優先（6.1.1）：上次同账号选择仍在列表 → 首辆带默认标志的有效车 → 首辆有效车。
 * 不请求 vehicleDetail；选择只接受当前列表成员。
 */
object VehicleSelectionPolicy {
    fun pick(list: List<LynkCoVehicle>, lastVehicleKey: String?): VehiclePick? {
        if (list.isEmpty()) return null
        if (lastVehicleKey != null) list.firstOrNull { it.vehicleKey == lastVehicleKey }?.let { return VehiclePick(it, "last") }
        list.firstOrNull { it.isDefault }?.let { return VehiclePick(it, "default") }
        return VehiclePick(list.first(), "first")
    }

    fun isMember(list: List<LynkCoVehicle>, vehicleKey: String): Boolean = list.any { it.vehicleKey == vehicleKey }

    fun selectable(list: List<LynkCoVehicle>, vehicleKey: String): LynkCoVehicle? = list.firstOrNull { it.vehicleKey == vehicleKey }
}
