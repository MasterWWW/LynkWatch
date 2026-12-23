package dev.lynkco.probe.core.security


import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object KeyStoreBox {
    private const val alias = "xlink-sdk"
    private const val provider = "AndroidKeyStore"
    private fun prefs(app: Context) = app.getSharedPreferences(alias, Context.MODE_PRIVATE)
    private fun existing() = KeyStore.getInstance(provider).apply { load(null) }.getKey(alias, null) as? SecretKey

    fun save(app: Context, value: String) {
        val key = existing() ?: KeyGenerator.getInstance("AES", provider).run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray())
        prefs(app).edit().putString("value", Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }

    fun load(app: Context): String? = runCatching {
        val bytes = Base64.decode(prefs(app).getString("value", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, existing() ?: return null, GCMParameterSpec(128, bytes, 0, 12))
        cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }.getOrNull()

    fun clear(app: Context) = prefs(app).edit().clear().apply()
}
