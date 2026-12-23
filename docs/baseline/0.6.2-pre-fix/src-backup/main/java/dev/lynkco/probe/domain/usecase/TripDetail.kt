package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.domain.model.Gcj02
import dev.lynkco.probe.domain.model.TripPoint
import dev.lynkco.probe.domain.model.TripDetailResult
import dev.lynkco.probe.domain.model.TripDetailData

import org.json.JSONArray
import org.json.JSONObject

/** 行程详情与轨迹解析：保留原始顺序、过滤非法坐标；GPS 点本机 GCJ-02 转换，原始值不改写。 */
object TripDetail {
    fun convertPoints(arr: JSONArray?, alreadyGcj: Boolean = false): TripDetailData {
        if (arr == null || arr.length() == 0) return TripDetailData("", emptyList(), 0, TripDetailResult.EMPTY)
        val pts = ArrayList<TripPoint>()
        var invalid = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optString("latitude").toDoubleOrNull() ?: o.optDouble("latitude", Double.NaN)
            val lng = o.optString("longitude").toDoubleOrNull() ?: o.optDouble("longitude", Double.NaN)
            if (!lat.isFinite() || !lng.isFinite() || lat < -90 || lat > 90 || lng < -180 || lng > 180) { invalid++; continue }
            val gcj = if (alreadyGcj) null else Gcj02.fromWgs84(lat, lng)
            pts += TripPoint(lat, lng, o.optDouble("altitude", Double.NaN).takeIf { it.isFinite() },
                o.optString("updateTime").toLongOrNull(),
                o.optString("speed").toDoubleOrNull(), o.optString("direction").toDoubleOrNull(),
                gcj?.first, gcj?.second)
        }
        return TripDetailData("", pts, invalid, if (pts.isEmpty()) TripDetailResult.BAD_COORDINATES else TripDetailResult.OK)
    }

    fun parseDetail(json: JSONObject, alreadyGcj: Boolean = false): TripDetailData {
        val data = json.optJSONObject("data") ?: return TripDetailData(json.optString("id"), emptyList(), 0, TripDetailResult.QUERY_FAILED)
        val arr = data.optJSONArray("pointPosition")
        val base = convertPoints(arr, alreadyGcj)
        return base.copy(id = data.optString("id").ifBlank { data.optString("tripId") })
    }
}
