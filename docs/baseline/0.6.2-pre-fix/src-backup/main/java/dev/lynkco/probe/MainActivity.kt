package dev.lynkco.probe
import dev.lynkco.probe.app.navigation.AppRoot
import dev.lynkco.probe.app.di.LynkCoRuntime
import dev.lynkco.probe.data.watch.BleProbe
import dev.lynkco.probe.data.watch.Status


import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Bundle
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val permissions = arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
    private var status by mutableStateOf(Status())
    private var choosing by mutableStateOf(false)
    private var devices by mutableStateOf(emptyList<Pair<String, BluetoothDevice>>())
    private var direct = false
    private var probe: BleProbe? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (permitted()) launchMode()
        else status = Status("需要附近设备权限", "允许访问附近设备后，手机才能找到手表。")
    }

    private fun permitted() = permissions.all { checkSelfPermission(it) == PERMISSION_GRANTED }

    @android.annotation.SuppressLint("MissingPermission")
    private fun launchMode() {
        if (!direct) return begin()
        try {
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter?.isEnabled != true) {
                status = Status("蓝牙未开启", "请打开蓝牙。")
                return
            }
            devices = adapter.bondedDevices.orEmpty().map {
                (it.name ?: "未命名设备") + " · " + it.address.takeLast(5) to it
            }
            if (devices.isEmpty()) status = Status("没有已配对设备", "请检查系统蓝牙列表，或使用扫描模式。")
            else choosing = true
        } catch (_: SecurityException) {
            status = Status("无法读取配对列表", "请允许附近设备权限。")
        }
    }

    private fun begin(device: BluetoothDevice? = null) {
        if (status.running) return
        probe = BleProbe(applicationContext) { status = it }.also { it.start(device) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // B04：状态应答器挂在应用级（进程）而非 LinkScreen 组合；页面切换/销毁不清除。
        val runtime = LynkCoRuntime.shared(applicationContext)
        runtime.installBridge()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            LaunchedEffect(Unit) { runtime.session.restore() }
            var legacy by remember { mutableStateOf(false) }
            if (!legacy) {
                AppRoot(runtime, onLegacyBle = { legacy = true })
            } else {
                androidx.activity.compose.BackHandler {
                    probe?.cancel()
                    choosing = false
                    legacy = false
                }
                if (choosing) AlertDialog(
                    onDismissRequest = { choosing = false },
                    title = { Text("只选择你的 WATCH 5") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            devices.forEach { (label, device) ->
                                TextButton(onClick = { choosing = false; begin(device) }) { Text(label) }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { choosing = false }) { Text("取消") } },
                )
                ProbeScreen(status) { useDirect ->
                    direct = useDirect
                    if (status.running) probe?.cancel()
                    else if (permitted()) launchMode()
                    else ask.launch(permissions)
                }
            }
        }
    }

    override fun onDestroy() {
        probe?.cancel()
        super.onDestroy()
    }
}

@Composable
private fun ProbeScreen(status: Status, onClick: (Boolean) -> Unit) {
    val mint = Color(0xFF7CF3C8)
    val muted = Color(0xFFB4C2C7)
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, onPrimary = Color(0xFF08291E))) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF0B1317)).safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 36.dp)
        ) {
            Text("X300   /   WATCH 5", color = mint, fontSize = 14.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(24.dp))
            Text("车表联调", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("低功耗蓝牙 · 旧版测试 · 返回键退出", color = muted, fontSize = 16.sp)
            Spacer(Modifier.height(42.dp))
            HorizontalDivider(color = Color(0xFF304147))
            Spacer(Modifier.height(22.dp))
            Text(status.title, color = mint, fontSize = 23.sp)
            Text(status.detail, color = muted, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(32.dp))
            Text("手机时间", color = muted)
            Text(status.reply?.time ?: "--:--:--", color = Color.White, fontSize = 48.sp, lineHeight = 62.sp)
            Text("请求编号  " + (status.reply?.id ?: "—"), color = muted)
            Spacer(Modifier.height(40.dp))
            Button(onClick = { onClick(true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)) {
                Text(if (status.running) "停止测试" else "选择已配对手表", fontSize = 18.sp)
            }
            if (!status.running) TextButton(onClick = { onClick(false) }) { Text("备用 · 开始扫描") }
            Spacer(Modifier.height(16.dp))
            Text("只回传编号、时间和 85% 模拟电量。\n不会连接车辆。", color = muted, fontSize = 14.sp)
        }
    }
}
