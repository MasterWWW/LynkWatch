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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.app.di.LynkCoRuntime
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.data.remote.gric.PhoneVehicleListResult
import kotlinx.coroutines.launch

/**
 * 手机车辆页：点击「读取车辆列表」走手机 GRIC 授权（accessCode -> JWT -> favorite-vehicles），
 * 列表按三层优先级自动选车，也允许点选切换。不调用 vehicleDetail。
 */
@Composable
fun PhoneVehiclePage(runtime: LynkCoRuntime, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(runtime.phoneVehicles.vehicles()) }
    var selectedKey by remember { mutableStateOf(runtime.phoneVehicles.selectedKey() ?: "") }
    var message by remember { mutableStateOf("登录后点「读取车辆列表」。") }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        if (busy) return
        val account = runtime.session.accountId()
        if (account == null) { message = "请先登录领克账号"; return }
        busy = true
        message = "正在读取车辆列表…"
        scope.launch {
            try {
                val token = runtime.session.tokenForRequest()
                if (token is LynkCoResult.Err) { message = "读取失败：" + token.error.hint; return@launch }
                val deviceId = runtime.session.deviceId() ?: ""
                val jwt = runtime.phoneGricApi.ensureAuth(account, (token as LynkCoResult.Ok).value, deviceId)
                if (jwt is LynkCoResult.Err) { message = "车辆授权失败：" + jwt.error.hint; return@launch }
                when (val r = runtime.phoneGricApi.phoneFavoriteVehicles((jwt as LynkCoResult.Ok).value, deviceId)) {
                    is LynkCoResult.Err -> message = "读取车辆列表失败：" + r.error.hint
                    is LynkCoResult.Ok -> when (val p = r.value) {
                        is PhoneVehicleListResult.Ok -> {
                            runtime.phoneVehicles.setList(account, p.vehicles)
                            runtime.phoneVehicles.autoPick(null)
                            list = runtime.phoneVehicles.vehicles()
                            selectedKey = runtime.phoneVehicles.selectedKey() ?: ""
                            message = "车辆列表 " + p.vehicles.size + " 辆"
                        }
                        PhoneVehicleListResult.Empty -> { list = emptyList(); message = "没有车辆（空列表）" }
                        PhoneVehicleListResult.NoValidVehicles -> message = "没有合法车辆"
                        is PhoneVehicleListResult.FormatError -> message = "车辆列表格式错误：" + p.reason
                        is PhoneVehicleListResult.PermissionDenied -> message = "权限拒绝，请重新登录"
                        is PhoneVehicleListResult.TemporaryError -> message = "临时网络失败，请重试"
                    }
                }
            } catch (e: Exception) {
                message = "请求异常，请稍后重试"
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("手机车辆（GRIC 列表）")
        Text(message)
        Button(onClick = { load() }, enabled = !busy) { Text("读取车辆列表") }
        for (v in list) {
            TextButton(onClick = {
                if (runtime.phoneVehicles.select(v.vehicleKey)) selectedKey = runtime.phoneVehicles.selectedKey() ?: ""
            }) { Text((if (v.vehicleKey == selectedKey) "✓ " else "") + v.displayName) }
        }
        TextButton(onClick = onBack) { Text("返回设置") }
    }
}
