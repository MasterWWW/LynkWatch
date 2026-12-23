package dev.lynkco.probe.feature.trip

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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** 行车页：近 30 天行程列表、分页、详情与轨迹点（地图底图后置）。 */
@Composable
fun TripScreen(vm: TripViewModel) {
    val st by vm.state.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(vm) { vm.loadFirst() }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("行车")
        if (st.message.isNotBlank()) Text(st.message)
        st.detail?.let { d ->
            TextButton(onClick = { vm.closeDetail() }) { Text("← 返回列表") }
            Text("行程详情 · id " + d.id)
            Text("轨迹点 " + d.points.size + " 个 · 非法点剔除 " + d.invalidPointCount)
            d.points.take(20).forEach { p ->
                Text("(" + p.latitude + ", " + p.longitude + ")" + if (p.gcjLat != null) " → GCJ(" + p.gcjLat + ", " + p.gcjLng + ")" else "")
            }
            if (d.points.size > 20) Text("… 仅展示前 20 点")
        } ?: run {
            Button(onClick = { scope.launch { vm.loadFirst() } }, enabled = !st.busy) { Text("刷新列表") }
            st.ids.forEach { id -> TextButton(onClick = { scope.launch { vm.open(id) } }) { Text(id) } }
            if (st.ids.isNotEmpty() && !st.lastPage) {
                Button(onClick = { scope.launch { vm.loadMore() } }, enabled = !st.busy) { Text("加载下一页") }
            }
            if (st.ids.isEmpty() && !st.busy) Text("暂无行程")
        }
    }
}
