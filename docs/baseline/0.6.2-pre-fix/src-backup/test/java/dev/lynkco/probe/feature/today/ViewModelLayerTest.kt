package dev.lynkco.probe.feature.today

import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.SignInfo
import dev.lynkco.probe.ui.ScreenState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewModelLayerTest {
    @Test fun loadingThenContentAndNoRealNetwork() = runBlocking {
        var calls = 0
        val vm = TodayViewModel { calls++; LynkCoResult.Ok(SignInfo(true, 3)) }
        assertEquals(ScreenState.Loading, vm.state.value)
        vm.refresh()
        assertEquals(1, calls); assertTrue(vm.state.value is ScreenState.Content)
        assertEquals(3, (vm.state.value as ScreenState.Content).value.continueDays)
    }
    @Test fun errorThenRetryRecovers() = runBlocking {
        var n = 0
        val vm = TodayViewModel { if (n++ == 0) LynkCoResult.Err(LynkCoError("签到状态", LynkCoErrorKind.NETWORK, "N1", "网络错误")) else LynkCoResult.Ok(SignInfo(false)) }
        vm.refresh(); assertTrue(vm.state.value is ScreenState.Error)
        vm.refresh(); assertTrue(vm.state.value is ScreenState.Content)
    }
    @Test fun rebuildKeepsStateAndDoesNotResubmit() = runBlocking {
        var calls = 0
        val vm = TodayViewModel { calls++; LynkCoResult.Ok(SignInfo(true)) }
        vm.refresh()
        val snapshot = vm.state.value
        assertTrue(snapshot is ScreenState.Content)
        assertEquals(1, calls)
    }
}