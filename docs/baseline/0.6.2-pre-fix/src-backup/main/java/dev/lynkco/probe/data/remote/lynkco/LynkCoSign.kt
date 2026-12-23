package dev.lynkco.probe.data.remote.lynkco


import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 领克 App 原生网关签名，对照 LynkCoHelper/lynkco_common.py 的
 * build_native_signature / build_ios_signature 逐行复刻。纯 Kotlin，可离线单测。
 */
internal object LynkCoSign {
    const val APP_VERSION = "4.2.8"
    const val APP_BUILD = "40208072"
    const val IOS_DEVICE_NAME = "iPhone"
    const val IOS_DEVICE_MODEL = "iPhone 15 Pro"
    const val IOS_OS_VERSION = "27.0.1"
    const val NATIVE_APP_UA = "CA_iOS_SDK_2.0"
    const val TENANT_ID = "569001643002"
    const val IOS_SIGNATURE_HEADERS = "X-Ca-Key,X-Ca-Nonce,X-Ca-Signature-Method,X-Ca-Timestamp,X-Ca-Version,token"
    const val NATIVE_SIGNATURE_HEADERS = "x-ca-appcode,x-ca-nonce,x-ca-key,x-ca-timestamp"

    private val gmtFormat: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).withZone(ZoneOffset.UTC)

    fun gmtDate(epochMs: Long): String = gmtFormat.format(Instant.ofEpochMilli(epochMs))

    fun md5Base64(body: ByteArray): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("MD5").digest(body))

    fun hmacSha256Base64(secret: String, text: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return Base64.getEncoder().encodeToString(mac.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    fun stringToSign(
        method: String,
        accept: String,
        contentMd5: String,
        contentType: String,
        date: String,
        headerItems: List<Pair<String, String>>,
        path: String,
        query: Map<String, String>,
    ): String {
        val text = StringBuilder()
        text.append(method.uppercase(Locale.ROOT)).append('\n')
        text.append(accept).append('\n')
        text.append(contentMd5).append('\n')
        text.append(contentType).append('\n')
        text.append(date).append('\n')
        for ((name, value) in headerItems) text.append(name).append(':').append(value).append('\n')
        text.append(path)
        val sorted = query.filterValues { it.isNotEmpty() }.toSortedMap()
        if (sorted.isNotEmpty()) {
            text.append('?')
            text.append(sorted.entries.joinToString("&") { "${it.key}=${it.value}" })
        }
        return text.toString()
    }

    data class Stamp(val nonce: String, val timestampMs: Long)

    fun stamp(clock: () -> Long = System::currentTimeMillis): Stamp =
        Stamp(UUID.randomUUID().toString(), clock())

    fun nativeHeaders(
        appKey: String,
        appSecret: String,
        appCode: String,
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        accept: String,
        contentType: String,
        body: ByteArray? = null,
        stamp: Stamp,
        date: String = gmtDate(stamp.timestampMs),
    ): Map<String, String> {
        val contentMd5 = body?.let { md5Base64(it) } ?: ""
        val items = listOf(
            "x-ca-appcode" to appCode,
            "x-ca-key" to appKey,
            "x-ca-nonce" to stamp.nonce,
            "x-ca-timestamp" to stamp.timestampMs.toString(),
        )
        val signature = hmacSha256Base64(
            appSecret,
            stringToSign(method, accept, contentMd5, contentType, date, items, path, query),
        )
        val headers = linkedMapOf(
            "x-ca-appcode" to appCode,
            "x-ca-key" to appKey,
            "x-ca-nonce" to stamp.nonce,
            "x-ca-timestamp" to stamp.timestampMs.toString(),
            "x-ca-signature-headers" to NATIVE_SIGNATURE_HEADERS,
            "x-ca-signature" to signature,
            "date" to date,
            "accept" to accept,
            "content-type" to contentType,
        )
        if (contentMd5.isNotEmpty()) headers["content-md5"] = contentMd5
        return headers
    }

    fun iosHeaders(
        appKey: String,
        appSecret: String,
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        accept: String,
        contentType: String,
        body: ByteArray? = null,
        token: String = "",
        stamp: Stamp,
        date: String = gmtDate(stamp.timestampMs),
    ): Map<String, String> {
        val contentMd5 = body?.let { md5Base64(it) } ?: ""
        val items = listOf(
            "X-Ca-Key" to appKey,
            "X-Ca-Nonce" to stamp.nonce,
            "X-Ca-Signature-Method" to "HmacSHA256",
            "X-Ca-Timestamp" to stamp.timestampMs.toString(),
            "X-Ca-Version" to "1",
            "token" to token,
        )
        val signature = hmacSha256Base64(
            appSecret,
            stringToSign(method, accept, contentMd5, contentType, date, items, path, query),
        )
        val headers = linkedMapOf(
            "X-Ca-Key" to appKey,
            "X-Ca-Nonce" to stamp.nonce,
            "X-Ca-Signature-Method" to "HmacSHA256",
            "X-Ca-Timestamp" to stamp.timestampMs.toString(),
            "X-Ca-Version" to "1",
            "token" to token,
            "x-ca-signature-headers" to IOS_SIGNATURE_HEADERS,
            "x-ca-signature" to signature,
            "date" to date,
            "accept" to accept,
            "content-type" to contentType,
        )
        if (contentMd5.isNotEmpty()) headers["content-md5"] = contentMd5
        return headers
    }

    fun nativeAppHeaders(
        deviceId: String? = null,
        token: String? = null,
        accountId: String? = null,
    ): Map<String, String> {
        val headers = linkedMapOf(
            "User-Agent" to NATIVE_APP_UA,
            "appVersionCode" to APP_VERSION,
            "appVersionName" to APP_BUILD,
            "publicPlatform" to "iOS",
            "gl_dev_name" to IOS_DEVICE_NAME,
            "gl_dev_model" to IOS_DEVICE_MODEL,
            "gl_dev_brand" to "Apple",
            "gl_dev_platform" to "iOS",
            "gl_os_version" to IOS_OS_VERSION,
            "gl_app_version" to APP_VERSION,
            "gl_app_build" to APP_BUILD,
        )
        if (deviceId != null) headers["gl_dev_id"] = deviceId
        if (token != null) headers["svcsid"] = token
        if (accountId != null) headers["gl_user_id"] = accountId
        return headers
    }

    /**
     * B02：access-code 第一步的原生签名（对照 lynkco_common.build_native_signature 的
     * signature_headers_order="x-ca-nonce,x-ca-timestamp,x-ca-key" 用法：只签 x-ca-key/nonce/timestamp，
     * 不带 x-ca-appcode）。appKey/appSecret 来自本机已保存的 LynkCoSecrets。
     */
    fun nativeAccessCodeHeaders(
        appKey: String,
        appSecret: String,
        method: String,
        path: String,
        query: Map<String, String>,
        accept: String,
        contentType: String,
        stamp: Stamp,
        date: String = gmtDate(stamp.timestampMs),
    ): Map<String, String> {
        val items = listOf(
            "x-ca-key" to appKey,
            "x-ca-nonce" to stamp.nonce,
            "x-ca-timestamp" to stamp.timestampMs.toString(),
        )
        val signature = hmacSha256Base64(appSecret, stringToSign(method, accept, "", contentType, date, items, path, query))
        return linkedMapOf(
            "x-ca-key" to appKey,
            "x-ca-nonce" to stamp.nonce,
            "x-ca-timestamp" to stamp.timestampMs.toString(),
            "x-ca-signature-headers" to "x-ca-nonce,x-ca-timestamp,x-ca-key",
            "x-ca-signature" to signature,
            "date" to date,
            "accept" to accept,
            "content-type" to contentType,
        )
    }
}
