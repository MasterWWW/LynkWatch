package dev.lynkco.probe.domain.repository

import dev.lynkco.probe.domain.model.TripDetailData
import dev.lynkco.probe.domain.model.TripListPage

/** 行程列表刷新结果。 */
sealed interface TripListResult {
    data class Ok(val ids: List<String>, val page: TripListPage, val lastPage: Boolean) : TripListResult
    data class Fail(val code: String?, val hint: String) : TripListResult
}

sealed interface TripDetailResult2 {
    data class Ok(val detail: TripDetailData) : TripDetailResult2
    data class Fail(val code: String?, val hint: String) : TripDetailResult2
}

/** 行车仓库契约（第 6.7 节）：近 30 天、分页、详情、轨迹与 10 分钟缓存。实现位于 data.repository。 */
interface TripRepository {
    suspend fun firstPage(pageSize: Int): TripListResult
    suspend fun nextPage(pageSize: Int): TripListResult
    suspend fun detail(id: String): TripDetailResult2
    fun reset()
}
