package dev.lynkco.probe.data.remote.usp

import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** USP 网关（阿里云 API 网关风格）HmacSHA256 签名，对照 usp-api.js uspPost。 */
object UspSign {
    const val ACCEPT = "application/json"
    const val CONTENT_TYPE = "application/json; charset=UTF-8"
    const val SIGNATURE_METHOD = "HmacSHA256"
    const val SIGNATURE_HEADERS = "x-ca-key,x-ca-nonce,x-ca-timestamp"
    const val USER_AGENT = "CA_iOS_SDK_2.0"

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

    data class Stamp(val nonce: String, val timestampMs: Long) {
        val date: String get() = gmtDate(timestampMs)
    }

    fun stringToSign(
        accept: String, contentMd5: String, contentType: String, date: String,
        appKey: String, nonce: String, timestamp: String, path: String,
    ): String = buildString {
        append("POST\n")
        append(accept).append('\n')
        append(contentMd5).append('\n')
        append(contentType).append('\n')
        append(date).append('\n')
        append("x-ca-key:").append(appKey).append('\n')
        append("x-ca-nonce:").append(nonce).append('\n')
        append("x-ca-timestamp:").append(timestamp).append('\n')
        append(path)
    }

    /** 对实际发送的字节签名；调用方之后不得重新序列化 body。 */
    fun buildHeaders(
        path: String, body: ByteArray, appKey: String, appSecret: String, appCode: String,
        stage: String, token: String, deviceId: String, stamp: Stamp,
    ): LinkedHashMap<String, String> {
        val md5 = md5Base64(body)
        val sts = stringToSign(ACCEPT, md5, CONTENT_TYPE, stamp.date, appKey, stamp.nonce, stamp.timestampMs.toString(), path)
        val sig = hmacSha256Base64(appSecret, sts)
        val h = linkedMapOf(
            "Accept" to ACCEPT,
            "Content-Type" to CONTENT_TYPE,
            "Date" to stamp.date,
            "Content-MD5" to md5,
            "x-ca-key" to appKey,
            "x-ca-nonce" to stamp.nonce,
            "x-ca-timestamp" to stamp.timestampMs.toString(),
            "x-ca-signature-method" to SIGNATURE_METHOD,
            "x-ca-signature-headers" to SIGNATURE_HEADERS,
            "x-ca-signature" to sig,
            "x-ca-appcode" to appCode,
            "x-ca-stage" to stage,
            "ca_version" to "1",
            "token" to token,
        )
        h.putAll(nativeAppHeaders(deviceId))
        return h
    }

    fun nativeAppHeaders(deviceId: String): Map<String, String> = linkedMapOf(
        "User-Agent" to USER_AGENT,
        "appVersionCode" to "4.2.8",
        "appVersionName" to "40208072",
        "publicPlatform" to "iOS",
        "gl_dev_name" to "iPhone",
        "gl_dev_model" to "iPhone 15 Pro",
        "gl_dev_brand" to "Apple",
        "gl_dev_platform" to "iOS",
        "gl_os_version" to "27.0.1",
        "gl_app_version" to "4.2.8",
        "gl_app_build" to "40208072",
        "gl_dev_id" to deviceId,
    )
}
