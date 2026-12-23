package dev.lynkco.probe.feature.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.domain.model.DailyTaskSetting
import dev.lynkco.probe.domain.model.ScheduleSettings
import dev.lynkco.probe.ui.ScreenState

/** 计划页：签到/分享开关与时间、空调预约（最多 3 条）、下次时间预览、执行历史入口。 */
@Composable
fun ScheduleScreen(vm: ScheduleViewModel, canNotify: Boolean, onRequestNotify: () -> Unit = {}) {
    val st by vm.state.collectAsState()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("计划")
        when (val s = st) {
            is ScreenState.Loading -> { LaunchedEffect(Unit) { vm.refresh() }; Text("加载中…") }
            is ScreenState.Error -> {
                Text("计划数据损坏：" + s.message)
                Button(onClick = { vm.refresh() }) { Text("重试") }
            }
            is ScreenState.Content -> Content(vm, s.value, canNotify, onRequestNotify)
            else -> Text("未登录，请先登录领克账号")
        }
        vm.lastError?.let { Text("提示：" + it) }
    }
}

@Composable
private fun Content(vm: ScheduleViewModel, s: ScheduleSettings, canNotify: Boolean, onRequestNotify: () -> Unit) {
    Daily("签到", s.signin, onToggle = { e -> vm.updateSignin(e, s.signin.time, s.signin.weekdaysOnly, s.signin.jitterMinutes) },
        onTime = { vm.updateSignin(s.signin.enabled, it, s.signin.weekdaysOnly, s.signin.jitterMinutes) },
        onWeekday = { vm.updateSignin(s.signin.enabled, s.signin.time, it, s.signin.jitterMinutes) })
    Daily("分享", s.share, onToggle = { e -> vm.updateShare(e, s.share.time, s.share.weekdaysOnly, s.share.jitterMinutes) },
        onTime = { vm.updateShare(s.share.enabled, it, s.share.weekdaysOnly, s.share.jitterMinutes) },
        onWeekday = { vm.updateShare(s.share.enabled, s.share.time, it, s.share.jitterMinutes) })

    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("空调预约 " + s.acSchedules.size + "/3（到期仅提醒，不写车）")
    }
    s.acSchedules.forEach { a ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Switch(checked = a.enabled, onCheckedChange = { e ->
                if (e && !canNotify) onRequestNotify()
                vm.toggleAc(a.id, e)
            })
            Text(a.time + " · " + daysLabel(a.days) + " · " + a.id.take(6), modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.deleteAc(a.id) }) { Text("删除") }
        }
    }
    var acTime by remember { mutableStateOf("07:45") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(acTime, { acTime = it.trim() }, singleLine = true,
            modifier = Modifier.weight(1f), label = { Text("预约时间") })
        Button(onClick = { if (vm.addAc(acTime)) acTime = "07:45" }, enabled = s.acSchedules.size < 3) { Text("添加") }
    }
    if (!canNotify) TextButton(onClick = onRequestNotify) { Text("允许通知（空调提醒需要）") }
    HorizontalDivider()
    Text("下次执行：" + vm.previewOf(s))
}

@Composable
private fun Daily(
    title: String,
    d: DailyTaskSetting,
    onToggle: (Boolean) -> Unit,
    onTime: (String) -> Unit,
    onWeekday: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Switch(checked = d.enabled, onCheckedChange = onToggle)
        Text(title, modifier = Modifier.weight(1f))
        OutlinedTextField(d.time, onTime, singleLine = true, label = { Text("时间") })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = d.weekdaysOnly, onCheckedChange = onWeekday)
        Text("仅工作日")
        Text("抖动 " + d.jitterMinutes + " 分钟")
    }
}

private fun daysLabel(days: Set<Int>): String =
    if (days == setOf(1, 2, 3, 4, 5)) "工作日" else days.sorted().joinToString("/")
