package dev.lynkco.probe.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.domain.model.SettingsState

/** 设置页：账号、车辆、手表互联入口、配置状态、日志导出、标题与卡片排序。 */
@Composable
fun SettingsScreen(
    state: SettingsState,
    configReady: Boolean,
    onOpenWatch: () -> Unit,
    onOpenPhoneVehicles: () -> Unit = {},
    onLogin: () -> Unit = {},
    onLogout: () -> Unit = {},
    loggedIn: Boolean = false,
) {
    Column(Modifier.padding(16.dp)) {
        Text("设置 · " + state.title)
        Text("配置状态：" + if (configReady) "就绪" else "缺项")
        TextButton(onClick = onOpenWatch) { Text("手表互联") }
        TextButton(onClick = onOpenPhoneVehicles) { Text("手机车辆（GRIC 列表）") }
        if (loggedIn) TextButton(onClick = onLogout) { Text("退出登录") } else TextButton(onClick = onLogin) { Text("登录领克账号") }
    }
}
