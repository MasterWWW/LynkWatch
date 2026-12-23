package dev.lynkco.probe.feature.vehicle

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** 手机车辆页：GRIC 列表授权 → 自动选车 → 手动切换。不请求 vehicleDetail。 */
@Composable
fun PhoneVehicleScreen(vm: PhoneVehicleViewModel, onBack: () -> Unit) {
    val st by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("手机车辆（GRIC 列表）")
        Text(st.message)
        Button(onClick = { scope.launch { vm.refresh() } }, enabled = !st.busy) { Text("读取车辆列表") }
        st.vehicles.forEach { v ->
            TextButton(onClick = { vm.select(v.vehicleKey) }) { Text((if (v.vehicleKey == st.selectedKey) "✓ " else "") + v.displayName) }
        }
        TextButton(onClick = onBack) { Text("返回设置") }
    }
}
