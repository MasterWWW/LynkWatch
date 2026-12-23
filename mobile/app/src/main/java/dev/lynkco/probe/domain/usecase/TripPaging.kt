package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.domain.model.TripListPage

import org.json.JSONObject

/** 行程列表分页规则（第 6.7 节）。页序不乱、列表不重复、末页停止。 */
object TripPaging {
    const val DEFAULT_PAGE_SIZE = 10
    const val MIN_PAGE_SIZE = 1
    const val MAX_PAGE_SIZE = 50

    fun normalizePageSize(size: Int): Int = if (size in MIN_PAGE_SIZE..MAX_PAGE_SIZE) size else DEFAULT_PAGE_SIZE
    fun normalizePageIndex(index: Int): Int = if (index >= 1) index else 1

    fun parse(data: JSONObject, requestedPage: Int, requestedSize: Int): TripListPage {
        val list = data.optJSONArray("list") ?: org.json.JSONArray()
        val ids = ArrayList<String>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("tripId") }.ifBlank { o.optString("logId") }
            if (id.isNotBlank()) ids += id
        }
        val pag = data.optJSONObject("pagination")
        val total = if (pag == null || pag.isNull("totalSize")) null else pag.optString("totalSize").toIntOrNull()
        return TripListPage(
            ids = ids.distinct(),
            totalSize = total,
            pageIndex = pag?.optInt("pageIndex", requestedPage)?.takeIf { it > 0 } ?: requestedPage,
            pageSize = pag?.optInt("pageSize", requestedSize)?.takeIf { it > 0 } ?: requestedSize,
            empty = ids.isEmpty(),
        )
    }

    /** 合并页结果：按行程 ID 去重、保持首次出现顺序；返回新列表。 */
    fun merge(seen: List<String>, page: TripListPage): List<String> {
        val out = ArrayList(seen)
        for (id in page.ids) if (id !in out) out += id
        return out
    }

    /** 是否已到末页：短页 / 空页 / 总数已满。缺总数时只靠空页或短页结束。 */
    fun isLastPage(page: TripListPage, accumulated: Int): Boolean {
        if (page.empty) return true
        if (page.totalSize != null) return accumulated >= page.totalSize || page.ids.size < page.pageSize
        return page.ids.size < page.pageSize
    }

    fun isDuplicatePage(page: TripListPage, seen: List<String>): Boolean = page.ids.isNotEmpty() && page.ids.all { it in seen }
}
