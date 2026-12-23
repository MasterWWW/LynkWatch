package dev.lynkco.probe.data.local

import android.content.Context
import dev.lynkco.probe.core.security.LynkCoCrypto
import org.json.JSONObject

/**
 * 手机选车记忆：按账号隔离、Keystore 加密保存的 vehicleKey（sha256(vin) 前 12 位，非 VIN 明文）。
 * 实际 VIN 只来自最新授权列表内存对象，严禁从旧账号或历史文件恢复。
 */
class VehicleKeyStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-vehicle-key", Context.MODE_PRIVATE)

    fun load(): Map<String, String> = runCatching {
        val raw = prefs.getString("keys", null) ?: return@runCatching emptyMap()
        val text = LynkCoCrypto.decrypt(ALIAS, raw) ?: return@runCatching emptyMap()
        val o = JSONObject(text)
        val out = HashMap<String, String>()
        for (k in o.keys()) out[k] = o.optString(k)
        out
    }.getOrDefault(emptyMap())

    fun get(accountId: String): String? = load()[accountId]

    fun put(accountId: String, vehicleKey: String): Boolean = runCatching {
        val all = load().toMutableMap().apply { put(accountId, vehicleKey) }
        save(all)
    }.getOrDefault(false)

    fun remove(accountId: String): Boolean = runCatching {
        val all = load().toMutableMap().apply { remove(accountId) }
        save(all)
    }.getOrDefault(false)

    fun clear() { prefs.edit().clear().apply() }

    private fun save(all: Map<String, String>): Boolean {
        val o = JSONObject()
        all.forEach { (k, v) -> o.put(k, v) }
        return runCatching { prefs.edit().putString("keys", LynkCoCrypto.encrypt(ALIAS, o.toString())).commit() }.getOrDefault(false)
    }

    private companion object { const val ALIAS = "lynkco-vehicle-key-key" }
}

