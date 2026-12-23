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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.data.watch.WatchLinkRepository

@Composable
fun LinkScreen(legacy: () -> Unit, onLogin: () -> Unit = {}, onVehicles: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext
    val vm = remember { LinkViewModel(WatchLinkRepository(app)) }
    val key by vm.key.collectAsState()
    val saved by vm.saved.collectAsState()
    val mint = Color(0xFF7CF3C8)
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, background = Color(0xFF0B1317))) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                .padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("X300   /   WATCH 5      ·      0.6.3", color = mint)
                Text("BlueXlink 联调", style = MaterialTheme.typography.headlineLarge)
                Text("请保持 vivo 健康已连接。手机鉴权通过后，在手表打开「互联检测」并点开始。")
                HorizontalDivider()
                Text(vm.state(), color = mint, style = MaterialTheme.typography.titleLarge)
                if (!vm.ready() && !vm.busy()) {
                    if (saved == null) {
                        OutlinedTextField(key, { vm.setKey(it) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), label = { Text("智能终端 SDK 密钥") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        Text("鉴权成功后仅在本机加密保存。", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = { vm.connect() },
                        Modifier.fillMaxWidth(),
                        enabled = vm.canConnect(),
                    ) { Text("连接 vivo 健康") }
                }
                Text(vm.incoming(), style = MaterialTheme.typography.titleLarge)
                Text(vm.outgoing())
                Text("仅测试编号回传，不访问车辆。")
                if (vm.canClear()) {
                    TextButton(onClick = { vm.clearSaved() }) { Text("删除已保存密钥") }
                }
                TextButton(onLogin) { Text("领克账号登录") }
                TextButton(onVehicles) { Text("车辆与状态（P2 只读）") }
                TextButton(legacy) { Text("旧版 BLE 诊断") }
            }
        }
    }
}
