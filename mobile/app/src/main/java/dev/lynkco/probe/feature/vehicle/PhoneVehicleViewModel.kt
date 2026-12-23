package dev.lynkco.probe.feature.vehicle

import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.repository.PhoneVehicleRefreshResult
import dev.lynkco.probe.domain.repository.PhoneVehicleRepository
import dev.lynkco.probe.ui.ActionGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class PhoneVehicleUiState(
    val vehicles: List<LynkCoVehicle> = emptyList(),
    val selectedKey: String? = null,
    val message: String = "登录后点「读取车辆列表」。",
    val busy: Boolean = false,
)

/** 手机车辆页 ViewModel：经领域仓库自动取车/手动切换；不请求 vehicleDetail。 */
class PhoneVehicleViewModel(private val repo: PhoneVehicleRepository) {
    private val _state = MutableStateFlow(PhoneVehicleUiState(selectedKey = repo.selectedKey))
    val state: StateFlow<PhoneVehicleUiState> = _state
    private val gate = ActionGate()

    suspend fun refresh() {
        if (!gate.tryStart()) return
        try {
            _state.value = _state.value.copy(busy = true, message = "正在读取车辆列表…")
            when (val r = repo.refresh()) {
                is PhoneVehicleRefreshResult.Ready -> _state.value = _state.value.copy(vehicles = r.vehicles, selectedKey = r.selected?.vehicleKey, message = r.message, busy = false)
                is PhoneVehicleRefreshResult.Failed -> _state.value = _state.value.copy(message = (r.code ?: "") + " " + r.hint, busy = false)
    }
        } finally { gate.finish() }
    }

    fun select(key: String) {
        if (repo.select(key)) _state.value = _state.value.copy(selectedKey = key, message = "已切换车辆")
        else _state.value = _state.value.copy(message = "切换失败：车辆不在当前列表")
    }
}