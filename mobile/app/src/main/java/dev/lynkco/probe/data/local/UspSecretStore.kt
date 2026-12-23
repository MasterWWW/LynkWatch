package dev.lynkco.probe.data.local

import android.content.Context
import dev.lynkco.probe.core.security.LynkCoCrypto
import dev.lynkco.probe.data.remote.usp.UspConfig
import org.json.JSONObject

/** 手机 USP 签名配置：本机 Keystore 加密存储；缺失/损坏时 USP 明确不可用，禁止切 GRIC。 */
class UspSecretStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-usp", Context.MODE_PRIVATE)

    fun load(): UspConfig? = runCatching {
        val raw = prefs.getString("usp", null) ?: return@runCatching null
        val text = LynkCoCrypto.decrypt(ALIAS, raw) ?: return@runCatching null
        val o = JSONObject(text)
        val c = UspConfig(
            appKey = o.optString("appKey"),
            appSecret = o.optString("appSecret"),
            appCode = o.optString("appCode"),
            stage = o.optString("stage"),
            baseUrl = o.optString("baseUrl"),
        )
        if (c.complete) c else null
    }.getOrNull()

    fun save(value: UspConfig) {
        val o = JSONObject().put("appKey", value.appKey).put("appSecret", value.appSecret)
            .put("appCode", value.appCode).put("stage", value.stage).put("baseUrl", value.baseUrl)
        prefs.edit().putString("usp", LynkCoCrypto.encrypt(ALIAS, o.toString())).apply()
    }

    fun clear() { prefs.edit().clear().apply() }

    private companion object { const val ALIAS = "lynkco-usp-key" }
}

