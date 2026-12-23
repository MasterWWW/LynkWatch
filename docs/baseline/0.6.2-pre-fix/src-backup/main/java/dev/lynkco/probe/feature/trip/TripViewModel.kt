package dev.lynkco.probe.feature.trip

import dev.lynkco.probe.ui.ScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class TripUiState(val ids: List<String> = emptyList(), val page: Int = 1)

class TripViewModel(private val loadPage: suspend (Int) -> List<String>) {
    private val _state = MutableStateFlow<ScreenState<TripUiState>>(ScreenState.Loading)
    val state: StateFlow<ScreenState<TripUiState>> = _state
    private var page = 1

    suspend fun load() {
        _state.value = ScreenState.Loading
        val ids = loadPage(page)
        _state.value = if (ids.isEmpty()) ScreenState.Empty else ScreenState.Content(TripUiState(ids, page))
    }
}
