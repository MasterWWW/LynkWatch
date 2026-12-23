package dev.lynkco.probe.feature.today
import dev.lynkco.probe.ui.components.StateContent

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 今日页：签到 / 分享 / 积分入口（只读首屏，写操作必须手动确认）。 */
@Composable
fun TodayScreen(vm: TodayViewModel) {
    val state = vm.state.collectAsState()
    LaunchedEffect(vm) { vm.refresh() }
    Column(Modifier.padding(16.dp)) {
        Text("今日")
        StateContent(state.value) { info -> Text(if (info.signedToday) "今日已签到" else "今日未签到") }
    }
}
