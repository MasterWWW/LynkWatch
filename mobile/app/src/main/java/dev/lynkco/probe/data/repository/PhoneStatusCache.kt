package dev.lynkco.probe.data.repository
import dev.lynkco.probe.domain.model.VehicleStatusRich


/** 手机 USP 车况缓存：按账号+车辆隔离，与手表 GRIC 缓存完全分开；不共用同一份对象。 */
class PhoneStatusCache(private val clock: () -> Long = System::currentTimeMillis) {
    private val map = HashMap<String, VehicleStatusRich>()

    private fun k(account: String, vehicleKey: String) = account + "|" + vehicleKey
    fun put(account: String, vehicleKey: String, status: VehicleStatusRich) { map[k(account, vehicleKey)] = status }
    fun get(account: String, vehicleKey: String): VehicleStatusRich? = map[k(account, vehicleKey)]
    fun clearVehicle(account: String, vehicleKey: String) { map.remove(k(account, vehicleKey)) }
    fun clearAccount(account: String) { map.keys.removeIf { it.startsWith(account + "|") } }
    fun clearAll() { map.clear() }
    fun size(): Int = map.size
}
