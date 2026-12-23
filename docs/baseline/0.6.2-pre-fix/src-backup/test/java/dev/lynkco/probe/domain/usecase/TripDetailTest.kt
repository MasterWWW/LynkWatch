package dev.lynkco.probe.domain.usecase

import dev.lynkco.probe.domain.model.TripDetailResult
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripDetailTest {
    private fun arr(vararg pts: String): JSONArray = JSONArray("[" + pts.joinToString(",") + "]")

    @Test fun emptyTrackIsEmptyNotFailure() {
        assertEquals(TripDetailResult.EMPTY, TripDetail.convertPoints(JSONArray()).result)
        assertEquals(TripDetailResult.EMPTY, TripDetail.convertPoints(null).result)
    }
    @Test fun invalidPointsAreSkippedAndCounted() {
        val a = arr("{\"latitude\":\"abc\",\"longitude\":120}", "{\"latitude\":91,\"longitude\":120}",
            "{\"latitude\":39.90923,\"longitude\":116.397428}")
        val d = TripDetail.convertPoints(a)
        assertEquals(1, d.points.size); assertEquals(2, d.invalidPointCount); assertEquals(TripDetailResult.OK, d.result)
    }
    @Test fun originalOrderIsKeptEvenIfTimestampsUnordered() {
        val a = arr("{\"latitude\":30.1,\"longitude\":120.1,\"updateTime\":200}",
            "{\"latitude\":30.2,\"longitude\":120.2,\"updateTime\":100}")
        val d = TripDetail.convertPoints(a)
        assertEquals(30.1, d.points[0].latitude, 0.0); assertEquals(30.2, d.points[1].latitude, 0.0)
    }
    @Test fun gcj02ConversionMatchesIndependentVector() {
        val a = arr("{\"latitude\":39.90923,\"longitude\":116.397428}")
        val p = TripDetail.convertPoints(a).points[0]
        assertEquals(39.9106335, p.gcjLat!!, 0.00001); assertEquals(116.4036716, p.gcjLng!!, 0.00001)
        assertEquals(39.90923, p.latitude, 0.0) // original untouched
    }
    @Test fun parseDetailUsesPointPositionAndId() {
        val j = JSONObject("{\"data\":{\"id\":\"1200000000000000001\",\"pointPosition\":[{\"latitude\":30.1,\"longitude\":120.1}]}}")
        val d = TripDetail.parseDetail(j)
        assertEquals("1200000000000000001", d.id); assertEquals(1, d.points.size)
        assertEquals(TripDetailResult.QUERY_FAILED, TripDetail.parseDetail(JSONObject("{}")).result)
    }
    @Test fun tenMinuteCacheExpiresExactly() {
        var now = 0L
        val c = dev.lynkco.probe.data.repository.TripCache({ now }, 10 * 60_000L)
        c.put("a|v|list|1", "x")
        now = 599_999; assertTrue(c.get("a|v|list|1") == "x")
        now = 600_000; assertTrue(c.get("a|v|list|1") == null)
    }
}
