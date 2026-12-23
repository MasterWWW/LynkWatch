package dev.lynkco.probe.data.remote.lynkco

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.network.HttpTransport
import dev.lynkco.probe.domain.usecase.CheckinFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LynkCoTaskApiTest {
    private val secrets = LynkCoSecrets("k", "s", "c", "lc")

    private class Q(val replies: MutableList<String>, val statuses: MutableList<Int> = mutableListOf()) : HttpTransport {
        val seen = ArrayList<HttpRequest>()
        var i = 0
        override fun execute(request: HttpRequest): HttpResponse {
            seen += request
            val body = replies.getOrElse(i) { "{}" }
            val st = statuses.getOrElse(i) { 200 }
            i++
            return HttpResponse(st, body)
        }
    }

    @Test fun signedStatusAcceptsNumberAndStringOne() = runBlocking {
        for (v in listOf("1", "\"1\"")) {
            val q = Q(mutableListOf("{\"code\":\"200\",\"data\":{\"signStatus\":$v}}",
                "{\"code\":\"200\",\"data\":{\"continueDays\":5}}"))
            val r = LynkCoTaskApi({ secrets }, q).querySignInfo("d", "t") as LynkCoResult.Ok
            assertTrue(r.value.signedToday); assertEquals(5, r.value.continueDays)
        }
    }

    @Test fun signedTodayDoesNotPostSign() = runBlocking {
        val q = Q(mutableListOf("{\"code\":\"200\",\"data\":{\"signStatus\":1}}", "{\"code\":\"200\",\"data\":{}}"))
        val api = LynkCoTaskApi({ secrets }, q)
        val info = (api.querySignInfo("d", "t") as LynkCoResult.Ok).value
        assertTrue(info.signedToday)
        assertTrue(q.seen.none { it.url.contains("sign/upgrade") })
    }

    @Test fun unsignedSignsOnlyOnceAndReadsEnergyAfterThreeSeconds() = runBlocking {
        val q = Q(mutableListOf(
            "{\"code\":\"200\",\"data\":{\"signStatus\":0}}", "{\"code\":\"200\",\"data\":{\"continueDays\":2}}",
            "{\"code\":\"200\",\"data\":{\"point\":10}}",
            "{\"code\":\"200\",\"data\":{\"rewardEnergyNumber\":2}}",
            "{\"code\":\"200\",\"data\":{\"point\":12}}"))
        val delays = ArrayList<Long>()
        val flow = CheckinFlow(LynkCoTaskApi({ secrets }, q), sleep = { delays += it })
        val out = flow.run("d", "t")
        assertTrue(out.ok); assertEquals(2, out.diff); assertEquals(2, out.reward)
        assertEquals(listOf(3000L), delays)
        assertEquals(1, q.seen.count { it.url.contains("sign/upgrade") })
    }

    @Test fun querySignInfoFailureDoesNotSign() = runBlocking {
        val q = Q(mutableListOf("not-json"))
        val flow = CheckinFlow(LynkCoTaskApi({ secrets }, q))
        val out = flow.run("d", "t")
        assertTrue(!out.ok)
        assertTrue(q.seen.none { it.url.contains("sign/upgrade") })
    }

    @Test fun energyReadsPointAndArticleLoopFindsFifthPage() = runBlocking {
        val replies = mutableListOf("{\"code\":\"200\",\"data\":{\"point\":7}}")
        for (i in 1..4) replies += "{\"code\":\"200\",\"data\":[]}"
        replies += "{\"code\":\"200\",\"data\":[{\"articleId\":\"55\",\"contentType\":\"文章\"}]}"
        val q = Q(replies)
        val api = LynkCoTaskApi({ secrets }, q)
        assertEquals(7, (api.getEnergy("d", "t") as LynkCoResult.Ok).value)
        val art = api.getLatestArticle("d", "t") as LynkCoResult.Ok
        assertEquals("55", art.value?.articleId)
        assertEquals(5, q.seen.count { it.url.contains("square/index2") })
    }

    @Test fun shareCodeUsesHeadersAndReports() = runBlocking {
        val q = Q(mutableListOf("{\"code\":\"200\",\"data\":\"sc-1\"}", "{\"code\":\"200\"}"))
        val api = LynkCoTaskApi({ secrets }, q)
        val c = api.getShareCode("d", "t", "42") as LynkCoResult.Ok
        assertEquals("sc-1", c.value)
        assertEquals("1", q.seen[0].headers["risk_type"]); assertTrue(q.seen[0].headers.containsKey("risk_request_info"))
        val rep = api.shareReporting("d", "t", "sc-1", "42")
        assertTrue(rep is LynkCoResult.Ok)
        assertTrue(q.seen[1].url.contains("shareCode=sc-1"))
        assertTrue(q.seen[1].headers["Origin"] == "https://h5.lynkco.com")
    }
}
