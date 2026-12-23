package dev.lynkco.probe.data.local
import dev.lynkco.probe.data.remote.gric.GricSecrets
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.data.repository.LynkCoCredentials
import dev.lynkco.probe.core.security.LynkCoCrypto
import dev.lynkco.probe.data.repository.LynkCoStoreLoad
import dev.lynkco.probe.data.repository.LynkCoSessionStore


import android.content.Context
import org.json.JSONObject

/**
 * 领克账号会话的持久化。与 P0 的 vivo/BlueXlink KeyStoreBox（alias xlink-sdk）完全分开，
 * 退出领克账号不会动 vivo 配置。
 */
class AndroidLynkCoSessionStore(private val app: Context) : LynkCoSessionStore {
    private val prefs get() = app.getSharedPreferences("lynkco-session", Context.MODE_PRIVATE)

    override fun load(): LynkCoStoreLoad = try {
        val raw = prefs.getString("credentials", null) ?: return LynkCoStoreLoad.Empty
        val text = LynkCoCrypto.decrypt(ALIAS, raw) ?: return LynkCoStoreLoad.Unavailable("凭据无法解密")
        val o = JSONObject(text)
        LynkCoStoreLoad.Loaded(
            LynkCoCredentials(
                accountId = o.getString("accountId"),
                deviceId = o.getString("deviceId"),
                token = o.getString("token"),
                refreshToken = o.getString("refreshToken"),
                tokenExpireAt = o.optLong("tokenExpireAt", 0L),
                refreshExpireAt = o.optLong("refreshExpireAt", 0L),
            ),
        )
    } catch (e: Exception) {
        LynkCoStoreLoad.Unavailable(e.javaClass.simpleName)
    }

    override fun save(credentials: LynkCoCredentials) {
        val o = JSONObject()
            .put("accountId", credentials.accountId)
            .put("deviceId", credentials.deviceId)
            .put("token", credentials.token)
            .put("refreshToken", credentials.refreshToken)
            .put("tokenExpireAt", credentials.tokenExpireAt)
            .put("refreshExpireAt", credentials.refreshExpireAt)
        prefs.edit().putString("credentials", LynkCoCrypto.encrypt(ALIAS, o.toString())).apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val ALIAS = "lynkco-session-key"
    }
}

/** 领克 App 的四个应用级签名密钥：用户在本机输入，加密保存；不属于账号会话，退出登录不清。 */
class AndroidLynkCoSecretStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-signing", Context.MODE_PRIVATE)

    fun load(): LynkCoSecrets? = runCatching {
        val raw = prefs.getString("secrets", null) ?: return@runCatching null
        val text = LynkCoCrypto.decrypt(ALIAS, raw) ?: return@runCatching null
        val o = JSONObject(text)
        LynkCoSecrets(
            appKey = o.optString("appKey"),
            appSecret = o.optString("appSecret"),
            appCode = o.optString("appCode"),
            loginAppCode = o.optString("loginAppCode"),
        )
    }.getOrNull()

    fun save(secrets: LynkCoSecrets) {
        val o = JSONObject()
            .put("appKey", secrets.appKey)
            .put("appSecret", secrets.appSecret)
            .put("appCode", secrets.appCode)
            .put("loginAppCode", secrets.loginAppCode)
        prefs.edit().putString("secrets", LynkCoCrypto.encrypt(ALIAS, o.toString())).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val ALIAS = "lynkco-signing-key"
    }
}

/** GRIC 配置（gricSecret / lynkcoAppsecret / vehicleAesKey / vehicleAesIv）：本机加密保存，重启保留。 */
class AndroidGricSecretStore(private val app: Context) {
    private val prefs get() = app.getSharedPreferences("lynkco-gric", Context.MODE_PRIVATE)

    fun load(): GricSecrets? = runCatching {
        val raw = prefs.getString("gric", null) ?: return@runCatching null
        val text = LynkCoCrypto.decrypt(ALIAS, raw) ?: return@runCatching null
        val o = JSONObject(text)
        val g = GricSecrets(
            gricSecret = o.optString("gricSecret"),
            lynkcoAppsecret = o.optString("lynkcoAppsecret"),
            vehicleAesKey = o.optString("vehicleAesKey"),
            vehicleAesIv = o.optString("vehicleAesIv"),
        )
        if (g.complete) g else null
    }.getOrNull()

    fun save(value: GricSecrets) {
        val o = JSONObject()
            .put("gricSecret", value.gricSecret)
            .put("lynkcoAppsecret", value.lynkcoAppsecret)
            .put("vehicleAesKey", value.vehicleAesKey)
            .put("vehicleAesIv", value.vehicleAesIv)
        prefs.edit().putString("gric", LynkCoCrypto.encrypt(ALIAS, o.toString())).apply()
    }

    fun clear() { prefs.edit().clear().apply() }

    private companion object { const val ALIAS = "lynkco-gric-key" }
}
