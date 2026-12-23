package dev.lynkco.probe.ui.components
import dev.lynkco.probe.ui.ScreenState

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 可复用状态展示：加载 / 空 / 错误（带重试按钮回调）/ 内容。只接收展示数据与事件。 */
@Composable
fun <T> StateContent(state: ScreenState<T>, onRetry: () -> Unit = {}, content: @Composable (T) -> Unit) {
    when (state) {
        ScreenState.LoggedOut -> Text("未登录，请先登录")
        ScreenState.Loading -> Text("加载中…")
        ScreenState.Empty -> Text("暂无数据")
        is ScreenState.Error -> Column(Modifier.fillMaxWidth().padding(4.dp)) {
            Text(state.message + " " + (state.code ?: ""))
            androidx.compose.material3.TextButton(onClick = onRetry) { Text("重试") }
        }
        is ScreenState.Content -> content(state.value)
    }
}
