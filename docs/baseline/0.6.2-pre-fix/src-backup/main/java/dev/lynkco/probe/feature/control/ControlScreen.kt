package dev.lynkco.probe.feature.control
import dev.lynkco.probe.domain.model.VehicleStatusRich

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 车控页：展示富车况与动作状态；默认 CONTROL_DISABLED，确认后才走闸门。 */
@Composable
fun ControlScreen(status: VehicleStatusRich?, controlEnabled: Boolean) {
    Column(Modifier.padding(16.dp)) {
        Text("车控")
        Text(if (controlEnabled) "模拟闸门开启（仅测试配置）" else "CONTROL_DISABLED · 交付配置禁止下发")
        if (status == null) Text("暂无车况") else {
            Text("电量 " + (status.chargeLevelPct?.toString() ?: "未知"))
            Text("纯电续航 " + (status.electricRangeKm?.toString() ?: "未知") + " km")
            Text("燃油续航 " + (status.fuelRangeKm?.toString() ?: "未知") + " km")
        }
    }
}
