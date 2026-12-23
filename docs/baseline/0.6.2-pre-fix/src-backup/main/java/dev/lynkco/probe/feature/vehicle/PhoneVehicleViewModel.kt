package dev.lynkco.probe.feature.vehicle

import dev.lynkco.probe.domain.model.LynkCoVehicle

class PhoneVehicleViewModel(private val vehicles: List<LynkCoVehicle>, private val selectedKey: String?) {
    fun selected(): LynkCoVehicle? = vehicles.firstOrNull { it.vehicleKey == selectedKey }
    fun count(): Int = vehicles.size
}
