package dev.lynkco.probe.feature.trip

import dev.lynkco.probe.domain.model.TripDetailData
import dev.lynkco.probe.domain.repository.TripDetailResult2
import dev.lynkco.probe.domain.repository.TripListResult
import dev.lynkco.probe.domain.repository.TripRepository
import dev.lynkco.probe.ui.ActionGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class TripUiState(
    val ids: List<String> = emptyList(),
    val detail: TripDetailData? = null,
    val busy: Boolean = false,
    val message: String = "",
    val lastPage: Boolean = false,
)

/** 行车页 ViewModel：近 30 天列表、分页、详情与轨迹；只依赖 TripRepository 契约。 */
class TripViewModel(private val repo: TripRepository) {
    private val _state = MutableStateFlow(TripUiState())
    val state: StateFlow<TripUiState> = _state
    private val gate = ActionGate()

    suspend fun loadFirst(pageSize: Int = 10) {
        if (!gate.tryStart()) return
        try {
            _state.value = _state.value.copy(busy = true, message = "正在加载行程…")
            when (val r = repo.firstPage(pageSize)) {
                is TripListResult.Ok -> _state.value = _state.value.copy(ids = r.ids, busy = false, lastPage = r.lastPage, message = if (r.ids.isEmpty()) "暂无行程" else "行程 " + r.ids.size + " 条")
                is TripListResult.Fail -> _state.value = _state.value.copy(busy = false, message = (r.code ?: "") + " " + r.hint)
    }
        } finally { gate.finish() }
    }

    suspend fun loadMore(pageSize: Int = 10) {
        if (_state.value.busy || _state.value.lastPage) return
        _state.value = _state.value.copy(busy = true)
        when (val r = repo.nextPage(pageSize)) {
            is TripListResult.Ok -> _state.value = _state.value.copy(ids = r.ids, busy = false, lastPage = r.lastPage, message = "行程 " + r.ids.size + " 条")
            is TripListResult.Fail -> _state.value = _state.value.copy(busy = false, message = (r.code ?: "") + " " + r.hint)
    }
    }

    suspend fun open(id: String) {
        _state.value = _state.value.copy(busy = true, message = "正在加载行程详情…")
        when (val r = repo.detail(id)) {
            is TripDetailResult2.Ok -> _state.value = _state.value.copy(detail = r.detail, busy = false, message = "轨迹点 " + r.detail.points.size + " 个")
            is TripDetailResult2.Fail -> _state.value = _state.value.copy(busy = false, message = (r.code ?: "") + " " + r.hint)
    }
    }

    fun closeDetail() { _state.value = _state.value.copy(detail = null) }
}