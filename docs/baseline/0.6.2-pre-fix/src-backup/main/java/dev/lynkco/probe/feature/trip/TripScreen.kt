package dev.lynkco.probe.feature.trip

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 行车页：近 30 天行程列表、分页、详情与轨迹点（地图底图后置）。 */
@Composable
fun TripScreen(ids: List<String>, onLoadMore: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Text("行车")
        Text("行程 " + ids.size + " 条")
        for (id in ids) androidx.compose.material3.TextButton(onClick = { onOpen(id) }) { Text(id) }
        androidx.compose.material3.TextButton(onClick = onLoadMore) { Text("加载下一页") }
    }
}
