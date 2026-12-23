package dev.lynkco.probe.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.lynkco.probe.domain.model.ShareState
import dev.lynkco.probe.domain.model.SignState
import kotlinx.coroutines.launch

/** 今日页：签到状态、签到、分享、复制链接、积分与补拉。签到/分享不依赖已选车辆。 */
@Composable
fun TodayScreen(vm: TodayViewModel, onLogin: () -> Unit = {}) {
    val st by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(vm) { vm.refresh() }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("今日")
        if (st.loggedOut) {
            Text("未登录，请先登录领克账号"); Button(onClick = onLogin) { Text("去登录领克账号") }
        } else {
            Text("签到状态：" + when (st.signState) {
                SignState.SIGNED -> "已签到"
                SignState.NOT_SIGNED -> "未签到"
                SignState.UNKNOWN -> "未知"
            })
            st.continueDays?.let { Text("连续签到 " + it + " 天") }
            Text("当前积分：" + (st.energy?.toString() ?: "未知"))
            if (st.signState == SignState.NOT_SIGNED) Button(onClick = { scope.launch { vm.sign() } }) { Text("签到") }
            Button(onClick = { scope.launch { vm.share() } }, enabled = st.shareState != ShareState.CONFIRMED) { Text("分享") }
            TextButton(onClick = { scope.launch { val url = vm.prepareShareUrl(); url?.let { clipboard.setText(AnnotatedString(it)) } } }) { Text("复制分享链接") }
            TextButton(onClick = { scope.launch { vm.refreshEnergy() } }) { Text("补拉积分") }
            Text("分享状态：" + shareLabel(st.shareState))
        }
        if (st.message.isNotBlank()) Text(st.message)
    }
}

private fun shareLabel(s: ShareState): String = when (s) {
    ShareState.NOT_REPORTED -> "未上报"
    ShareState.REPORTED_UNVERIFIED -> "已上报待核实"
    ShareState.CONFIRMED -> "已确认积分增加"
    ShareState.ALREADY_HANDLED -> "已处理"
    ShareState.FAILED -> "失败"
    ShareState.UNKNOWN -> "结果未知"
}
