package dev.lynkco.probe.domain.model


import java.security.MessageDigest

/** P2 车辆数据模型。字段路径与单位换算见 docs/vivo-watch/P2-vehicle-fields.md，均为待真机核实。 */
data class LynkCoVehicle(
    val vin: String,
    val seriesCode: String,
    val plateNo: String? = null,
    val modelName: String? = null,
    val isDefault: Boolean = false,
    val modelCode: String = "",
    val seriesName: String = "",
) {
    /** 对外标识：sha256(vin) 前 12 位，绝不把 VIN 明文放进 ctx / 日志 / 表端。 */
    val vehicleKey: String get() = VehicleIds.key(vin)

    val displayName: String
        get() = listOfNotNull(
            plateNo?.takeIf { it.isNotBlank() },
            modelName?.takeIf { it.isNotBlank() },
            "车辆 " + vehicleKey.take(4),
        ).first()
}

object VehicleIds {
    fun key(vin: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(vin.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(12)
    }
}

/**
 * vehicle_status_latest 的归一化状态（P2-2）。
 * 空值一律 null（不填 0 冒充），issues 记录被拒绝的异常单位/越界。
 * C04：[hasSnapshot] 区分「有效快照里个别字段缺失」与「根本没有快照」——后者不得写缓存/报成功。
 */
data class VehicleStatus(
    val batteryPct: Int? = null,
    val rangeKm: Int? = null,
    val rangeKind: String? = null,
    val fuelPct: Int? = null,
    val fuelRangeKm: Int? = null,
    val charging: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val windowsClosed: Boolean? = null,
    val trunkLocked: Boolean? = null,
    val sampledAt: Long? = null,
    val queriedAt: Long = 0L,
    val issues: List<String> = emptyList(),
    /** C04：是否真的拿到了一份车辆状态快照（至少一个可识别字段非空）。 */
    val hasSnapshot: Boolean = true,
)

/**
 * 把 vehicle_status_latest 的 JSON 归一化。字段名是多个候选（未经真机确认）：
 * 找不到就是 null，不做任何默认值填充。见 P2-vehicle-fields.md。
 *
 * B09：单位按「字段名 -> 单位」的映射表判定，不再凭数值大小猜单位：
 *  - 带显式单位后缀的键（*Km / *Kmh 等）按 km 直接用，不被当成米；
 *  - 不带单位的候选名（历史约定）才按量级归一（>2000 记为米）。两者都受同一 km 上限约束，
 *    超界 -> null + issues（显示未提供）。
 *  - 布尔字段直接识别 JSON true/false（也兼容 1/0 与字符串），不再先过 Number 筛选。
 * C08：范围/单位检查用原始小数精度（不先 toInt 截断）：-0.5 先判越界 -> null + issue。
 */
