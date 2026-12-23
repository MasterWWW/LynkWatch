package dev.lynkco.probe.feature.control

import dev.lynkco.probe.domain.model.VehicleStatusRich
import dev.lynkco.probe.ui.ScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ControlUiState(val controlEnabled: Boolean = false, val status: VehicleStatusRich? = null)

/** 车控页 ViewModel：只读状态 + 确认后的闸门调用；不直接发送网络。 */
class ControlViewModel(private val loadStatus: suspend () -> VehicleStatusRich?) {
    private val _state = MutableStateFlow<ScreenState<ControlUiState>>(ScreenState.Loading)
    val state: StateFlow<ScreenState<ControlUiState>> = _state

    suspend fun refresh() {
        _state.value = ScreenState.Loading
        val s = loadStatus()
        _state.value = if (s == null) ScreenState.Empty else ScreenState.Content(ControlUiState(status = s))
    }
}
