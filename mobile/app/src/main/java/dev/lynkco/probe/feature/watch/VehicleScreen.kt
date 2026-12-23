package dev.lynkco.probe.feature.watch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.app.di.LynkCoRuntime

/** 手表配套车辆授权页（只读渲染）：状态与动作全部在 [WatchVehicleViewModel]。 */
@Composable
fun VehicleScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val runtime = remember { LynkCoRuntime.shared(app) }
    val vm = remember { WatchVehicleViewModel(runtime) }
    DisposableEffect(Unit) { onDispose { vm.close() } }
    val s by vm.state.collectAsState()
    val mint = Color(0xFF7CF3C8)

    MaterialTheme(colorScheme = darkColorScheme(primary = mint, background = Color(0xFF0B1317))) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("X300   /   WATCH 5      ·      P2  车辆与状态", color = mint)
                Text("车辆与状态（只读）", style = MaterialTheme.typography.headlineMedium)
                Text("数据来自获授权接口；无数据时显示未提供，不填 0。", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text(s.message)
                if (s.errorText.isNotBlank()) Text(s.errorText, color = Color(0xFFFFB4AB))
                if (s.selectedCtx.isNotBlank()) Text("ctx：" + s.selectedCtx)
                if (s.queryId.isNotBlank()) Text("查询编号：" + s.queryId)

                Button(onClick = { vm.loadVehicles() }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) { Text("读取车辆列表") }
                s.list.forEach { v ->
                    OutlinedButton(onClick = { vm.select(v) }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) {
                        Text(v.displayName + " · " + v.vehicleKey.take(4) + if (v.isDefault) " · 默认" else "")
                    }
                }
                if (s.list.isNotEmpty()) {
                    Button(onClick = { vm.refreshStatus() }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) { Text("刷新车辆状态") }
                }

                s.status?.let { st ->
                    HorizontalDivider()
                    Text("来源：" + s.source + " · 查询 " + st.queriedAt)
                    Text("电量：" + (st.batteryPct?.let { it.toString() + "%" } ?: "未提供"))
                    Text("续航：" + (st.rangeKm?.let { it.toString() + " km" } ?: "未提供") + " · " + (st.rangeKind ?: "未提供"))
                    Text("数据时间：" + (st.sampledAt?.toString() ?: "未提供"))
                    if (st.issues.isNotEmpty()) Text("字段异常：" + st.issues.joinToString("；"))
                }

                HorizontalDivider()
                Text("GRIC 配置（本机输入，不入源码）", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(s.gricSecret, { vm.setGricSecret(it) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("gricSecret") }, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(s.lynkcoAppsecret, { vm.setLynkcoAppsecret(it) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("lynkcoAppsecret") }, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(s.aesKey, { vm.setAesKey(it) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("vehicleAesKey (16)") })
                OutlinedTextField(s.aesIv, { vm.setAesIv(it) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("vehicleAesIv (16)") })
                Button(onClick = { vm.saveGricSecrets() }, modifier = Modifier.fillMaxWidth()) { Text("保存 GRIC 配置") }

                TextButton(onClick = onBack) { Text("返回 BlueXlink 联调") }
            }
        }
    }
}
