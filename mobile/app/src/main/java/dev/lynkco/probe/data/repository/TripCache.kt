package dev.lynkco.probe.data.repository

/** 行程缓存（仅内存）：按账号+车辆+区间/页码或行程 ID 隔离；自成功获取起满 10 分钟失效。 */
class TripCache(private val clock: () -> Long = System::currentTimeMillis, private val ttlMs: Long = 10 * 60_000L) {
    private data class Entry(val value: Any, val at: Long)
    private val map = HashMap<String, Entry>()

    fun put(key: String, value: Any) { map[key] = Entry(value, clock()) }
    fun get(key: String): Any? { val e = map[key] ?: return null; if (clock() - e.at >= ttlMs) { map.remove(key); return null }; return e.value }
    fun clear() { map.clear() }
    fun clearAccount(account: String) { map.keys.removeIf { it.startsWith(account + "|") } }
    fun clearVehicle(account: String, vehicleKey: String) { map.keys.removeIf { it.startsWith(account + "|" + vehicleKey + "|") } }
    fun size(): Int = map.size
    fun key(account: String, vehicleKey: String, kind: String, arg: String): String = account + "|" + vehicleKey + "|" + kind + "|" + arg
}
