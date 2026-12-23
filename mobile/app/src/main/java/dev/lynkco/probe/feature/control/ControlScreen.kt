package dev.lynkco.probe.feature.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.domain.model.FindMode
import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.model.PhoneControlKind
import dev.lynkco.probe.domain.model.SeatSide
import dev.lynkco.probe.domain.model.VehicleStatusRich
import dev.lynkco.probe.domain.model.WindowTarget
import kotlinx.coroutines.launch

/** 车控页：富车况、刷新、缓存与异常状态；动作默认 CONTROL_DISABLED，按下提示「请在领克 APP 手动操作」。 */
@Composable
fun ControlScreen(vm: ControlViewModel) {
    val st by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(vm) { vm.refresh() }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("车控")
        Text(if (vm.readOnly()) "CONTROL_DISABLED · 交付配置禁止下发" else "模拟闸门开启（仅测试配置）")
        Button(onClick = { scope.launch { vm.refresh() } }, enabled = !st.busy) { Text("刷新车况") }
        if (st.message.isNotBlank()) Text(st.message)
        st.status?.let { StatusBlock(it, st.source) } ?: Text("暂无车况")
        Text("控制动作（默认关闭）", Modifier.padding(top = 8.dp))
        Actions(vm, scope)
    }
}

@Composable
private fun StatusBlock(s: VehicleStatusRich, source: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("来源：" + source + " · 采样 " + (s.sampledAt?.toString() ?: "未知") + " · 查询 " + s.queriedAt)
        Text("电量 " + (s.chargeLevelPct?.toString() ?: "未知") + "%" + " · 纯电续航 " + (s.electricRangeKm?.toString() ?: "未知") + " km")
        Text("燃油续航 " + (s.fuelRangeKm?.toString() ?: "未知") + " km · 油量 " + (s.fuelLevelPct?.toString() ?: "未知") + "%")
        Text("车内/外温度 " + (s.interiorTempC?.toString() ?: "未知") + " / " + (s.exteriorTempC?.toString() ?: "未知") + " ℃")
        Text("里程 " + (s.odometerKm?.toString() ?: "未知") + " km · 胎压 FL/FR/RL/RR " +
            listOf(s.tyreFl?.pressureKpa, s.tyreFr?.pressureKpa, s.tyreRl?.pressureKpa, s.tyreRr?.pressureKpa).joinToString("/") { it?.toString() ?: "—" })
        if (s.latitude != null && s.longitude != null) Text(if (s.locationStale) "位置不可信/已过期" else "位置已获取（可信）")
        if (s.issues.isNotEmpty()) Text("字段异常：" + s.issues.joinToString("；"))
    }
}

@Composable
private fun Actions(vm: ControlViewModel, scope: kotlinx.coroutines.CoroutineScope) {
    var temp by remember { mutableStateOf("24.0") }
    var pending by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("空调温度 ", Modifier.padding(end = 4.dp))
        OutlinedTextField(temp, { temp = it }, singleLine = true, modifier = Modifier.weight(1f))
    }
    val actions = listOf(
        "开空调" to PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = temp.toDoubleOrNull()),
        "关空调" to PhoneControlIntent(PhoneControlKind.AC_OFF, temperatureC = temp.toDoubleOrNull()),
        "调温(会开空调)" to PhoneControlIntent(PhoneControlKind.CLIMATE_SET, temperatureC = temp.toDoubleOrNull()),
        "座舱通风开" to PhoneControlIntent(PhoneControlKind.CABIN_VENT_ON),
        "方向盘加热" to PhoneControlIntent(PhoneControlKind.WHEEL_HEAT_ON, level = 1),
        "座椅加热(主驾)" to PhoneControlIntent(PhoneControlKind.SEAT_HEAT_ON, level = 1, seat = SeatSide.DRIVER),
        "急速降温" to PhoneControlIntent(PhoneControlKind.RAPID_COOL),
        "锁车" to PhoneControlIntent(PhoneControlKind.DOOR_LOCK),
        "解锁" to PhoneControlIntent(PhoneControlKind.DOOR_UNLOCK),
        "打开尾门" to PhoneControlIntent(PhoneControlKind.TRUNK_OPEN),
        "全窗开" to PhoneControlIntent(PhoneControlKind.WINDOW_OPEN, window = WindowTarget.ALL_WINDOWS),
        "寻车鸣笛" to PhoneControlIntent(PhoneControlKind.FIND, find = FindMode.HONK),
    )
    actions.forEach { (label, intent) ->
        Button(onClick = {
            val id = vm.request(intent)
            if (id != null) { pending = id; scope.launch { vm.confirm(id, intent); pending = null } }
        }, modifier = Modifier.fillMaxWidth()) { Text(label) }
    }
}
