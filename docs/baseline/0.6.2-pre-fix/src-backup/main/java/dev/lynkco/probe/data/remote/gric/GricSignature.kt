package dev.lynkco.probe.data.remote.gric


import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 吉利 GRIC 网关 X-SIGNATURE v2.1（对照 LynkCoHelper/geely_gric.py 的 build_gric_signature）。
 * STS 行序：accept-language、authorization、全部 x-*（按名升序，不含 x-signature）、
 * Base64(MD5(body))（body 非空）、query 原样（非空）、METHOD、path；
 连接，无尾随换行。
 */
object GricSignature {
    fun build(
        method: String,
        path: String,
        headers: Map<String, String>,
        body: String = "",
        query: String = "",
        secret: String,
    ): String {
        val lines = mutableListOf<String>()
        for (name in listOf("accept-language", "authorization")) {
            val value = headers[name]
            if (!value.isNullOrEmpty()) lines += name + ":" + value
        }
        headers.keys
            .filter { it.startsWith("x-") && it != "x-signature" && !headers[it].isNullOrEmpty() }
            .sorted()
            .forEach { lines += it + ":" + headers[it] }
        if (body.isNotEmpty()) {
            val md5 = MessageDigest.getInstance("MD5").digest(body.toByteArray(Charsets.UTF_8))
            lines += Base64.getEncoder().encodeToString(md5)
        }
        if (query.isNotEmpty()) lines += query
        lines += method.uppercase()
        lines += path
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return Base64.getEncoder().encodeToString(mac.doFinal(lines.joinToString("\n").toByteArray(Charsets.UTF_8)))
    }
}
