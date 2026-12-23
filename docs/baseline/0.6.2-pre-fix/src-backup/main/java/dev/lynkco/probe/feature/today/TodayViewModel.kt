package dev.lynkco.probe.feature.today
import dev.lynkco.probe.ui.ScreenState
import dev.lynkco.probe.domain.model.SignInfo
import dev.lynkco.probe.core.common.LynkCoResult

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 今日页 ViewModel：构造参数注入假仓库，不接触 Activity / 网络 / 存储。 */
class TodayViewModel(private val loadSignInfo: suspend () -> LynkCoResult<SignInfo>) {
    private val _state = MutableStateFlow<ScreenState<SignInfo>>(ScreenState.Loading)
    val state: StateFlow<ScreenState<SignInfo>> = _state
    private val gate = dev.lynkco.probe.ui.ActionGate()

    suspend fun refresh() {
        if (!gate.tryStart()) return
        _state.value = ScreenState.Loading
        when (val r = loadSignInfo()) {
            is LynkCoResult.Ok -> _state.value = ScreenState.Content(r.value)
            is LynkCoResult.Err -> _state.value = ScreenState.Error(r.error.hint, r.error.code)
        }
        gate.finish()
    }
}
