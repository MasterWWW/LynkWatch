package dev.lynkco.probe.domain.usecase

import dev.lynkco.probe.domain.model.TripListPage
import dev.lynkco.probe.domain.model.TripWindow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPagingTest {
    @Test fun firstWindowIsFixedThirtyDays() {
        val (s, e) = TripWindow.firstWindow(1_000_000_000_000L)
        assertEquals(e - s, 30L * 24 * 3600 * 1000); assertEquals(1_000_000_000_000L, e)
    }
    @Test fun pageSizeNormalized() {
        assertEquals(10, TripPaging.normalizePageSize(0)); assertEquals(10, TripPaging.normalizePageSize(51))
        assertEquals(1, TripPaging.normalizePageSize(1)); assertEquals(50, TripPaging.normalizePageSize(50))
        assertEquals(1, TripPaging.normalizePageIndex(0)); assertEquals(2, TripPaging.normalizePageIndex(2))
    }
    @Test fun parsesListIdsAndMissingTotal() {
        val d = JSONObject("{\"list\":[{\"id\":\"1200000000000000001\"},{\"id\":\"1200000000000000002\"},{\"id\":\"1200000000000000001\"}],\"pagination\":{\"pageIndex\":1,\"pageSize\":10}}")
        val p = TripPaging.parse(d, 1, 10)
        assertEquals(listOf("1200000000000000001", "1200000000000000002"), p.ids); assertNull(p.totalSize)
        assertTrue(TripPaging.isLastPage(p, 2))
    }
    @Test fun mergeDedupesAndLastPageRules() {
        val p1 = TripListPage(listOf("1", "2"), 3, 1, 2); val p2 = TripListPage(listOf("3"), 3, 2, 2)
        assertEquals(listOf("1", "2", "3"), TripPaging.merge(TripPaging.merge(emptyList(), p1), p2))
        assertFalse(TripPaging.isLastPage(p1, 2)); assertTrue(TripPaging.isLastPage(p2, 3))
        assertTrue(TripPaging.isDuplicatePage(p1, listOf("1", "2")))
        assertTrue(TripPaging.isLastPage(TripListPage(emptyList(), null, 3, 2), 2))
    }
}
