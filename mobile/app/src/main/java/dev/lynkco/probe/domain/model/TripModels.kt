package dev.lynkco.probe.domain.model

data class TripPoint(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null,
    val updateTime: Long? = null,
    val speed: Double? = null,
    val direction: Double? = null,
    val gcjLat: Double? = null,
    val gcjLng: Double? = null,
)

data class TripDetailData(
    val id: String,
    val points: List<TripPoint> = emptyList(),
    val invalidPointCount: Int = 0,
    val result: TripDetailResult = TripDetailResult.OK,
)

enum class TripDetailResult { OK, EMPTY, QUERY_FAILED, BAD_COORDINATES }

/** 行程列表页（uid 保留字符串，长编号不丢精度）。 */
data class TripListPage(
    val ids: List<String>,
    val totalSize: Int? = null,
    val pageIndex: Int = 1,
    val pageSize: Int = 10,
    val empty: Boolean = false,
)

object TripWindow {
    const val THIRTY_DAYS_MS = 30L * 24 * 3600 * 1000
    /** 首次查询固定最近 30 天；同一次分页复用同一个区间。 */
    fun firstWindow(nowMs: Long): Pair<Long, Long> = (nowMs - THIRTY_DAYS_MS) to nowMs
}

object Gcj02 {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323
    private const val PI = Math.PI

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
        ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * Math.sin(y * PI) + 40.0 * Math.sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * Math.sin(y / 12.0 * PI) + 320 * Math.sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
        ret += (20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * Math.sin(x * PI) + 40.0 * Math.sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * Math.sin(x / 12.0 * PI) + 300.0 * Math.sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }

    /** GPS(WGS84) → GCJ-02。已为 GCJ-02 的定位不再重复转换。 */
    fun fromWgs84(lat: Double, lng: Double): Pair<Double, Double> {
        val dLat = transformLat(lng - 105.0, lat - 35.0)
        val dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = Math.sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = Math.sqrt(magic)
        val outLat = lat + (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI)
        val outLng = lng + (dLng * 180.0) / (A / sqrtMagic * Math.cos(radLat) * PI)
        return outLat to outLng
    }
}
