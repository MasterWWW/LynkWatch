package dev.lynkco.probe.data.remote.usp

import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.network.HttpTransport
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UspApiTest {
    private class Q(var body: String = "{\"code\":\"success\",\"data\":{\"x\":1}}", var status: Int = 200) : HttpTransport {
        val seen = ArrayList<HttpRequest>()
        override fun execute(request: HttpRequest): HttpResponse { seen += request; return HttpResponse(status, body) }
    }
    private val cfg = UspConfig("k", "s", "appcode", "stage", "https://usp.test")
    private fun api(q: HttpTransport) = UspApi(config = { cfg }, transport = q, clock = { 1700000000000L }, nonce = { "n-1" })

    @Test fun queryVehicleStateBuildsExactBodyAndPath() = runBlocking {
        val q = Q()
        val r = api(q).queryVehicleState("LSVAA4187N2188881", "tok", "dev")
        assertTrue(r is UspResult.Ok)
        val req = q.seen[0]
        assertEquals("https://usp.test/api/v1/uspAggregation/queryVehicleState", req.url)
        assertEquals("POST", req.method)
        val b = JSONObject(String(req.body!!))
        assertEquals(2, b.getInt("clientType")); assertEquals("local", b.getString("statusType"))
        assertEquals("LSVAA4187N2188881", b.getString("vin"))
        assertEquals("all", b.getJSONArray("dataTypeList").getString(0))
        assertEquals("tok", req.headers["token"]); assertEquals("appcode", req.headers["x-ca-appcode"])
        assertTrue(req.headers["x-ca-signature"]!!.length > 20)
    }

    @Test fun missingVinTokenAndConfigFailBeforeTransport() = runBlocking {
        val q = Q()
        assertTrue(api(q).queryVehicleState("", "tok", "d") is UspResult.Err)
        assertTrue(api(q).queryVehicleState("LSVAA4187N2188881", "", "d") is UspResult.Err)
        val bad = UspApi(config = { null }, transport = q)
        assertTrue(bad.queryVehicleState("LSVAA4187N2188881", "tok", "d") is UspResult.Err)
        assertEquals(0, q.seen.size)
    }

    @Test fun responseLayersAreClassified() = runBlocking {
        assertTrue(api(Q(body = "oops")).queryVehicleState("LSVAA4187N2188881", "t", "d") is UspResult.Err)
        assertTrue(api(Q(body = "{\"code\":\"x\"}")).queryVehicleState("LSVAA4187N2188881", "t", "d") is UspResult.Err)
        assertTrue(api(Q(status = 401)).queryVehicleState("LSVAA4187N2188881", "t", "d") is UspResult.Err)
    }

    @Test fun tripAndResultPathsUseCorrectParams() = runBlocking {
        val q = Q()
        api(q).queryLogList("LSVAA4187N2188881", 1000L, 2000L, 1, 10, "t", "d")
        val b = JSONObject(String(q.seen[0].body!!))
        assertEquals(1, b.getInt("version")); assertEquals(10, b.getInt("pageSize")); assertEquals(1, b.getInt("pageIndex"))
        assertEquals(1000L, b.getLong("startDateTime")); assertEquals(2000L, b.getLong("endDateTime"))
        assertTrue(q.seen[0].url.endsWith("queryLogList"))
        api(q).queryLogDetail("LSVAA4187N2188881", "1200000000000000001", "t", "d")
        assertTrue(q.seen[1].url.endsWith("queryLogDetail"))
        assertEquals("1200000000000000001", JSONObject(String(q.seen[1].body!!)).getString("id"))
        api(q).controlVehicleResult("sid-1", "t", "d")
        assertEquals("sid-1", JSONObject(String(q.seen[2].body!!)).getString("requestId"))
        assertTrue(api(q).queryLogList("LSVAA4187N2188881", 0, 1, 1, 51, "t", "d") is UspResult.Err)
    }
}
