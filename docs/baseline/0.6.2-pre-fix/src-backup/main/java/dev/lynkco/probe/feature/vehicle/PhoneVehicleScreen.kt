package dev.lynkco.probe.feature.vehicle
import dev.lynkco.probe.domain.model.LynkCoVehicle

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 手机车辆页：GRIC 列表授权 → 自动选车 → 手动切换。不请求 vehicleDetail。 */
@Composable
fun PhoneVehicleScreen(vehicles: List<LynkCoVehicle>, selectedKey: String?, onSelect: (String) -> Unit, onRefresh: () -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Text("手机车辆")
        Text("共 " + vehicles.size + " 辆")
        for (v in vehicles) {
            androidx.compose.material3.TextButton(onClick = { onSelect(v.vehicleKey) }) {
                Text((if (v.vehicleKey == selectedKey) "✓ " else "") + v.displayName)
            }
        }
        androidx.compose.material3.Button(onClick = onRefresh) { Text("刷新车辆列表") }
    }
}
