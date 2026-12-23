package dev.lynkco.probe.data.local

import android.content.Context
import dev.lynkco.probe.core.security.LynkCoCrypto

/**
 * 计划配置与执行摘要的持久化：私有 SharedPreferences + Keystore AES-GCM 加密。
 * 配置含账号/车辆等个人数据，受保护；损坏不可解密时由上层报「计划数据损坏」。
 */
class ScheduleStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-schedule", Context.MODE_PRIVATE)

    fun loadRaw(): String? {
        val raw = prefs.getString("settings", null) ?: return null
        return LynkCoCrypto.decrypt(ALIAS, raw)
    }

    fun saveRaw(raw: String): Boolean = runCatching {
        prefs.edit().putString("settings", LynkCoCrypto.encrypt(ALIAS, raw)).commit()
    }.getOrDefault(false)

    fun loadRunsRaw(): String? {
        val raw = prefs.getString("runs", null) ?: return null
        return LynkCoCrypto.decrypt(ALIAS, raw)
    }

    fun saveRunsRaw(raw: String): Boolean = runCatching {
        prefs.edit().putString("runs", LynkCoCrypto.encrypt(ALIAS, raw)).commit()
    }.getOrDefault(false)

    fun clear() { prefs.edit().clear().commit() }

    private companion object { const val ALIAS = "lynkco-schedule-key" }
}