package dev.lynkco.probe.data.local

import android.content.Context
import dev.lynkco.probe.domain.model.SettingsState
import dev.lynkco.probe.domain.model.SettingsStateRules
import org.json.JSONArray
import org.json.JSONObject

/** 个性化设置（标题/卡片排序）持久化：非敏感，按账号隔离；退出清理。 */
class SettingsStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-settings", Context.MODE_PRIVATE)

    fun load(accountId: String?): SettingsState {
        val key = "settings-" + (accountId ?: "guest")
        val raw = prefs.getString(key, null) ?: return SettingsState(accountId = accountId)
        return try {
            val o = JSONObject(raw)
            val order = ArrayList<String>()
            val arr = o.optJSONArray("cardOrder") ?: JSONArray()
            for (i in 0 until arr.length()) order += arr.getString(i)
            SettingsState(accountId, o.optString("title", "领克助手"), if (order.isEmpty()) SettingsState.DEFAULT_CARD_ORDER else order, o.optInt("version", 1))
        } catch (e: Exception) { SettingsState(accountId = accountId) }
    }

    fun save(s: SettingsState): Boolean = runCatching {
        val n = SettingsStateRules.normalize(s)
        val o = JSONObject().put("accountId", n.accountId ?: "").put("title", n.title)
            .put("cardOrder", JSONArray(n.cardOrder)).put("version", n.version)
        prefs.edit().putString("settings-" + (n.accountId ?: "guest"), o.toString()).apply()
        true
    }.getOrDefault(false)

    fun clear(accountId: String?) {
        prefs.edit().remove("settings-" + (accountId ?: "guest")).apply()
    }
}