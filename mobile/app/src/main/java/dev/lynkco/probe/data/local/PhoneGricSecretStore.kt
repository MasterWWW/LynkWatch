package dev.lynkco.probe.data.local

import android.content.Context
import dev.lynkco.probe.core.security.LynkCoCrypto
import dev.lynkco.probe.data.remote.gric.GricSecrets
import org.json.JSONObject

/**
 * 手机 GRIC 列表配置：与手表 GRIC 配置（lynkco-gric）完全独立的加密存储。
 * 手机只存列表授权所需字段（gricSecret 与可分发参数），不存 vehicleAesKey/vehicleAesIv/lynkcoAppsecret。
 */
class PhoneGricSecretStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-phone-gric", Context.MODE_PRIVATE)

    fun load(): GricSecrets? = runCatching {
        val raw = prefs.getString("gric", null) ?: return@runCatching null
        val text = LynkCoCrypto.decrypt(ALIAS, raw) ?: return@runCatching null
        val o = JSONObject(text)
        val g = GricSecrets(
            gricSecret = o.optString("gricSecret"),
            appId = o.optString("appId", "GEELYCNCH001M0001"),
            appVersion = o.optString("appVersion", "4.2.6"),
            tenantId = o.optString("tenantId", "LYNKCO"),
            salesPlatform = o.optString("salesPlatform", "LYNKCO"),
            tspPlatform = o.optString("tspPlatform", "2"),
            vehicleBrand = o.optString("vehicleBrand", "LYNKCO"),
            lynkcoAppsecret = "", vehicleAesKey = "", vehicleAesIv = "",
        )
        if (g.gricSecret.isNotBlank()) g else null
    }.getOrNull()

    fun save(value: GricSecrets) {
        val o = JSONObject().put("gricSecret", value.gricSecret)
            .put("appId", value.appId).put("appVersion", value.appVersion).put("tenantId", value.tenantId)
            .put("salesPlatform", value.salesPlatform).put("tspPlatform", value.tspPlatform).put("vehicleBrand", value.vehicleBrand)
        prefs.edit().putString("gric", LynkCoCrypto.encrypt(ALIAS, o.toString())).apply()
    }

    fun clear() { prefs.edit().clear().apply() }

    private companion object { const val ALIAS = "lynkco-phone-gric-key" }
}

