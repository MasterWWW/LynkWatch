package dev.lynkco.probe.feature.vehicle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.lynkco.probe.app.di.LynkCoRuntime

/** 手机车辆页装配：把运行时组装的领域仓库注入 ViewModel。 */
@Composable
fun PhoneVehiclePage(runtime: LynkCoRuntime, onBack: () -> Unit) {
    val vm = remember { PhoneVehicleViewModel(runtime.phoneVehicleRepository) }
    PhoneVehicleScreen(vm = vm, onBack = onBack)
}
