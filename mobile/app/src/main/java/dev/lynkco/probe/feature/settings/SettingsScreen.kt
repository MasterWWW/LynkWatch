package dev.lynkco.probe.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.core.config.ConfigGroup
import dev.lynkco.probe.core.config.ConfigResolution
import dev.lynkco.probe.data.remote.gric.GricSecrets
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.data.remote.usp.UspConfig

/** 设置页：账号/车辆/手表入口、配置管理、日志导出清空、标题与卡片排序、恢复默认。 */
@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    accountId: String?,
    onOpenWatch: () -> Unit,
    onOpenPhoneVehicles: () -> Unit,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    loggedIn: Boolean,
    saveSecrets: (LynkCoSecrets) -> Unit = {},
    saveUsp: (UspConfig) -> Unit = {},
    savePhoneGric: (GricSecrets) -> Unit = {},
) {
    val st by vm.state.collectAsState()
    LaunchedEffect(accountId) { vm.refresh(accountId) }
    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("设置 · " + st.settings.title)
        var title by remember(accountId) { mutableStateOf(st.settings.title) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(title, { title = it }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("标题") })
            Button(onClick = { vm.updateTitle(title) }) { Text("保存标题") }
        }
        Text("卡片排序：" + st.settings.cardOrder.joinToString(" → "))
        Row {
            TextButton(onClick = { vm.moveCard(0, st.settings.cardOrder.lastIndex) }) { Text("今日下移") }
            TextButton(onClick = { vm.restoreDefaults(accountId) }) { Text("恢复默认") }
        }
        HorizontalDivider()
        ConfigSection(vm, st.resolutions, saveSecrets, saveUsp, savePhoneGric)
        HorizontalDivider()
        TextButton(onClick = { vm.exportLog() }) { Text("导出日志（脱敏）") }
        TextButton(onClick = { vm.clearLog() }) { Text("清空日志") }
        st.exportText?.let { Text("导出内容：" + it) }
        HorizontalDivider()
        TextButton(onClick = onOpenWatch) { Text("手表互联") }
        TextButton(onClick = onOpenPhoneVehicles) { Text("手机车辆（GRIC 列表）") }
        if (loggedIn) TextButton(onClick = onLogout) { Text("退出登录") } else TextButton(onClick = onLogin) { Text("登录领克账号") }
        if (st.message.isNotBlank()) Text(st.message)
    }
}

@Composable
private fun ConfigSection(
    vm: SettingsViewModel,
    resolutions: Map<ConfigGroup, ConfigResolution>,
    saveSecrets: (LynkCoSecrets) -> Unit,
    saveUsp: (UspConfig) -> Unit,
    savePhoneGric: (GricSecrets) -> Unit,
) {
    Text("配置状态")
    ConfigGroup.entries.forEach { g ->
        val r = resolutions[g]
        Text(g.name + "：" + (r?.let { if (it.ready) "就绪" else "缺项 " + (it.problem ?: it.missing.joinToString(",")) } ?: "未知"))
    }
    var uspKey by remember { mutableStateOf("") }; var uspSecret by remember { mutableStateOf("") }
    var uspCode by remember { mutableStateOf("") }; var uspStage by remember { mutableStateOf("") }; var uspBase by remember { mutableStateOf("") }
    Text("USP 配置（本机加密保存，不回显）", Modifier.padding(top = 4.dp))
    OutlinedTextField(uspKey, { uspKey = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("appKey") }, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(uspSecret, { uspSecret = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("appSecret") }, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(uspCode, { uspCode = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("appCode") }, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(uspStage, { uspStage = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("stage") })
    OutlinedTextField(uspBase, { uspBase = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("baseUrl") })
    Button(onClick = { saveUsp(UspConfig(uspKey.trim(), uspSecret.trim(), uspCode.trim(), uspStage.trim(), uspBase.trim())); vm.refresh(vm.state.value.settings.accountId) }) { Text("保存 USP 配置") }
    var gricSecret by remember { mutableStateOf("") }
    Text("手机 GRIC 配置", Modifier.padding(top = 4.dp))
    OutlinedTextField(gricSecret, { gricSecret = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("gricSecret") }, visualTransformation = PasswordVisualTransformation())
    Button(onClick = { savePhoneGric(GricSecrets(gricSecret.trim())); vm.refresh(vm.state.value.settings.accountId) }) { Text("保存手机 GRIC 配置") }
    var lkKey by remember { mutableStateOf("") }; var lkSecret by remember { mutableStateOf("") }
    var lkCode by remember { mutableStateOf("") }; var lkLogin by remember { mutableStateOf("") }
    Text("领克登录/任务配置", Modifier.padding(top = 4.dp))
    OutlinedTextField(lkKey, { lkKey = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("nativeAppKey") }, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(lkSecret, { lkSecret = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("nativeAppSecret") }, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(lkCode, { lkCode = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("nativeAppCode") }, visualTransformation = PasswordVisualTransformation())
    OutlinedTextField(lkLogin, { lkLogin = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("loginAppCode") }, visualTransformation = PasswordVisualTransformation())
    Button(onClick = { saveSecrets(LynkCoSecrets(lkKey.trim(), lkSecret.trim(), lkCode.trim(), lkLogin.trim())); vm.refresh(vm.state.value.settings.accountId) }) { Text("保存领克配置") }
}
