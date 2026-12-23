package dev.lynkco.probe.app.navigation

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.app.di.LynkCoRuntime
import dev.lynkco.probe.data.repository.LynkCoSessionState
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.domain.usecase.ScheduleTime
import dev.lynkco.probe.feature.auth.LynkCoLoginScreen
import dev.lynkco.probe.feature.control.ControlScreen
import dev.lynkco.probe.feature.control.ControlViewModel
import dev.lynkco.probe.feature.schedule.ScheduleScreen
import dev.lynkco.probe.feature.schedule.ScheduleViewModel
import dev.lynkco.probe.feature.settings.SettingsScreen
import dev.lynkco.probe.feature.settings.SettingsViewModel
import dev.lynkco.probe.feature.today.TodayScreen
import dev.lynkco.probe.feature.today.TodayViewModel
import dev.lynkco.probe.feature.trip.TripScreen
import dev.lynkco.probe.feature.trip.TripViewModel
import dev.lynkco.probe.feature.vehicle.PhoneVehiclePage
import dev.lynkco.probe.feature.watch.LinkScreen
import dev.lynkco.probe.feature.watch.VehicleScreen
import dev.lynkco.probe.notification.NotificationHelper
import dev.lynkco.probe.ui.theme.AppTheme
import dev.lynkco.probe.worker.ScheduleNext
import kotlinx.coroutines.launch

/** 五页导航 + 互联 / 登录 / 手机车辆 / 手表配套授权入口。 */
@Composable
fun AppRoot(runtime: LynkCoRuntime, onLegacyBle: () -> Unit) {
    AppTheme {
        var route by remember { mutableStateOf("main") }
        var tab by remember { mutableIntStateOf(0) }
        var sessionState by remember { mutableStateOf(runtime.session.state) }
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(route) {
            sessionState = runtime.session.restore()
            sessionState = runtime.session.state
            runtime.reconcileSchedule(context)
        }
        // 登录成功后自动取车（仅当还没有列表且手机 GRIC 配置就绪时一次）。
        var autoFetchDone by remember { mutableStateOf(false) }
        LaunchedEffect(sessionState) {
            if (sessionState is LynkCoSessionState.LoggedIn && !autoFetchDone && runtime.phoneVehicles.vehicles().isEmpty()) {
                autoFetchDone = true
                runtime.ensurePhoneVehicleSelection()
            }
        }
        when (route) {
            "login" -> {
                BackHandler { sessionState = runtime.session.state; route = "main" }
                LynkCoLoginScreen(onBack = { sessionState = runtime.session.state; route = "main" })
            }
            "watch" -> { BackHandler { route = "main" }; LinkScreen(legacy = onLegacyBle, onLogin = { route = "login" }, onVehicles = { route = "watchVehicles" }) }
            "watchVehicles" -> { BackHandler { route = "watch" }; VehicleScreen(onBack = { route = "watch" }) }
            "phoneVehicles" -> { BackHandler { route = "main" }; PhoneVehiclePage(runtime, onBack = { route = "main" }) }
            else -> Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    val tabs = listOf("今日", "车控", "行车", "计划", "设置")
                    tabs.forEachIndexed { i, t -> TextButton(onClick = { tab = i }) { Text(if (tab == i) "[" + t + "]" else t) } }
                }
                when (tab) {
                    0 -> TodayTab(runtime, sessionState, onLogin = { route = "login" })
                    1 -> ControlTab(runtime)
                    2 -> TripTab(runtime)
                    3 -> ScheduleTab(runtime, context, notifyLauncher)
                    else -> SettingsTab(runtime, sessionState, onOpenWatch = { route = "watch" }, onOpenPhoneVehicles = { route = "phoneVehicles" }, onLogin = { route = "login" })
                }
            }
        }
    }
}

@Composable
private fun TodayTab(runtime: LynkCoRuntime, sessionState: LynkCoSessionState, onLogin: () -> Unit) {
    val vm = remember {
        TodayViewModel(runtime.taskApi, tokenForRequest = { runtime.session.tokenForRequest() }, deviceId = { runtime.session.deviceId() })
    }
    if (sessionState is LynkCoSessionState.LoggedIn) TodayScreen(vm, onLogin) else TodayScreen(vm, onLogin)
}

@Composable
private fun ControlTab(runtime: LynkCoRuntime) {
    val vm = remember {
        ControlViewModel(
            statusRepo = runtime.phoneStatusRepository,
            controlRepo = runtime.controlService,
            accountId = { runtime.session.accountId() },
            vehicleKey = { runtime.phoneVehicles.selectedKey() },
            vin = { runtime.phoneVehicles.selected()?.vin },
            sessionVersion = { runtime.session.generation() },
            authEpoch = { runtime.phoneVehicles.serial() },
        )
    }
    ControlScreen(vm)
}

@Composable
private fun TripTab(runtime: LynkCoRuntime) {
    val vm = remember { TripViewModel(runtime.tripRepository) }
    TripScreen(vm)
}

@Composable
private fun ScheduleTab(runtime: LynkCoRuntime, context: android.content.Context, notifyLauncher: androidx.activity.result.ActivityResultLauncher<String>) {
    val vm = remember {
        ScheduleViewModel(
            repo = runtime.scheduleRepository,
            runLog = runtime.scheduleRunLog,
            accountId = { runtime.session.accountId() },
            vehicleKey = { runtime.phoneVehicles.selectedKey() },
            preview = { schedulePreview(runtime, it) },
            onChanged = { runtime.reconcileSchedule(context) },
        )
    }
    ScheduleScreen(
        vm = vm,
        canNotify = NotificationHelper.canNotify(context),
        onRequestNotify = { notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
    )
}

@Composable
private fun SettingsTab(runtime: LynkCoRuntime, sessionState: LynkCoSessionState, onOpenWatch: () -> Unit, onOpenPhoneVehicles: () -> Unit, onLogin: () -> Unit) {
    val scope = rememberCoroutineScope()
    val account = runtime.session.accountId()
    val vm = remember {
        SettingsViewModel(
            loadSettings = { runtime.settingsStore.load(it) },
            saveSettings = { runtime.settingsStore.save(it) },
            clearSettings = { runtime.settingsStore.clear(it) },
            configResolution = { runtime.configResolution(it) },
            logExport = { runtime.logStore.export() },
            logClear = { runtime.logStore.clear() },
        )
    }
    SettingsScreen(
        vm = vm,
        accountId = account,
        onOpenWatch = onOpenWatch,
        onOpenPhoneVehicles = onOpenPhoneVehicles,
        onLogin = onLogin,
        onLogout = { scope.launch { runtime.session.signOut(); runtime.settingsStore.clear(account); vm.clearOnLogout(account) } },
        loggedIn = sessionState is LynkCoSessionState.LoggedIn,
        saveSecrets = { runtime.saveSecrets(it) },
        saveUsp = { runtime.saveUspConfig(it) },
        savePhoneGric = { runtime.savePhoneGricSecrets(it) },
    )
}

/** 下次执行预览：无启用计划/未登录/未选车时明确说明。 */
private fun schedulePreview(runtime: LynkCoRuntime, s: ScheduleSettings): String {
    val next = ScheduleNext.nextOccurrence(s, runtime.session.accountId(), runtime.phoneVehicles.selectedKey(), System.currentTimeMillis())
    return if (next == null) "无启用计划（或未登录/未选车）"
    else "下一次 · " + next.label + " @ " + next.businessDate + " " + ScheduleTime.fmtMinutes(next.targetMinute)
}
