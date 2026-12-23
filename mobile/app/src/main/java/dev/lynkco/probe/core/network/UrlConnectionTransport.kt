package dev.lynkco.probe.core.network


import java.net.HttpURLConnection
import java.net.URL

/** 标准库 HttpURLConnection 的同步实现；调用方已经放到 Dispatchers.IO。 */
class UrlConnectionTransport : HttpTransport {
    override fun execute(request: HttpRequest): HttpResponse {
        val conn = URL(request.url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = request.method
            conn.connectTimeout = 8_000
            conn.readTimeout = 12_000
            conn.instanceFollowRedirects = false
            for ((name, value) in request.headers) conn.setRequestProperty(name, value)
            if (request.body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(request.body) }
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return HttpResponse(status, body)
        } finally {
            conn.disconnect()
        }
    }
}
