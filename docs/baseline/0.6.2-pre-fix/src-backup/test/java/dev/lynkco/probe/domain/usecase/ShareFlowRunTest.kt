package dev.lynkco.probe.domain.usecase

import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.network.HttpTransport
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.data.remote.lynkco.LynkCoTaskApi
import dev.lynkco.probe.domain.model.ShareState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareFlowRunTest {
    private val secrets = LynkCoSecrets("k", "s", "c", "lc")

    private class Q(val replies: MutableList<String>) : HttpTransport {
        val seen = ArrayList<HttpRequest>()
        var i = 0
        override fun execute(request: HttpRequest): HttpResponse {
            seen += request
            val body = replies.getOrElse(i) { "{}" }
            i++
            return HttpResponse(200, body)
        }
    }

    @Test fun reportsAndConfirmsEnergyIncreaseAfterFiveSeconds() = runBlocking {
        val q = Q(mutableListOf(
            "{\"code\":\"200\",\"data\":{\"point\":10}}",
            "{\"code\":\"200\",\"data\":[{\"articleId\":\"42\",\"contentType\":\"文章\"}]}",
            "{\"code\":\"200\",\"data\":\"sc-1\"}",
            "{\"code\":\"200\"}",
            "{\"code\":\"200\",\"data\":{\"point\":12}}",
        ))
        val delays = ArrayList<Long>()
        val out = ShareFlow.run(LynkCoTaskApi({ secrets }, q), "d", "t", sleep = { delays += it })
        assertEquals(ShareState.CONFIRMED, out.state)
        assertEquals(2, out.diff)
        assertEquals(listOf(5000L), delays)
        assertTrue(q.seen.any { it.url.contains("shareReporting") })
    }

    @Test fun missingCodeDoesNotReport() = runBlocking {
        val q = Q(mutableListOf(
            "{\"code\":\"200\",\"data\":{\"point\":10}}",
            "{\"code\":\"200\",\"data\":[{\"articleId\":\"42\",\"contentType\":\"文章\"}]}",
            "{\"code\":\"500\"}",
        ))
        val out = ShareFlow.run(LynkCoTaskApi({ secrets }, q), "d", "t", sleep = { })
        assertEquals(ShareState.FAILED, out.state)
        assertTrue(out.message.contains("未取得分享码"))
        assertTrue(q.seen.none { it.url.contains("shareReporting") })
    }

    @Test fun reportFailureStaysFailed() = runBlocking {
        val q = Q(mutableListOf(
            "{\"code\":\"200\",\"data\":{\"point\":10}}",
            "{\"code\":\"200\",\"data\":[{\"articleId\":\"42\",\"contentType\":\"文章\"}]}",
            "{\"code\":\"200\",\"data\":\"sc-1\"}",
            "{\"code\":\"400\"}",
        ))
        val out = ShareFlow.run(LynkCoTaskApi({ secrets }, q), "d", "t", sleep = { })
        assertEquals(ShareState.FAILED, out.state)
    }
}