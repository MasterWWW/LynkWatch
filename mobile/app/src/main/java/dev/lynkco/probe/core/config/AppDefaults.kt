package dev.lynkco.probe.core.config

/**
 * 配置字段契约（不含任何真实值）。
 * 可随包分发：原版 defaults.js 中的应用级公共参数（secrets / uspKeys / gric）。
 * 必须保密：个人 token、手机号、账号、VIN、车牌、位置与行程等，不属于 AppDefaults。
 */
enum class ConfigGroup { LYNKCO, USP, GRIC, WATCH }

data class ConfigFieldSpec(
    val key: String,
    val group: ConfigGroup,
    val sensitive: Boolean,
    val distributable: Boolean,
    val required: Boolean = true,
)

enum class ConfigSource { LOCAL, BUNDLED, NONE }

data class ConfigResolution(
    val group: ConfigGroup,
    val ready: Boolean,
    val source: ConfigSource,
    val missing: List<String> = emptyList(),
    val problem: String? = null,
)

/** 应用级配置契约：只列字段名、用途与分发边界，不填入任何值。 */
object AppDefaults {
    const val ENVIRONMENT = "prod"

    val fields: List<ConfigFieldSpec> = listOf(
        ConfigFieldSpec("nativeAppKey", ConfigGroup.LYNKCO, true, true),
        ConfigFieldSpec("nativeAppSecret", ConfigGroup.LYNKCO, true, true),
        ConfigFieldSpec("nativeAppCode", ConfigGroup.LYNKCO, true, true),
        ConfigFieldSpec("loginAppCode", ConfigGroup.LYNKCO, true, true),
        ConfigFieldSpec("getAccessKeyIDNew", ConfigGroup.USP, true, true),
        ConfigFieldSpec("getAccessKeySecretNew", ConfigGroup.USP, true, true),
        ConfigFieldSpec("getAppCodeNew", ConfigGroup.USP, true, true),
        ConfigFieldSpec("getXCaStageNew", ConfigGroup.USP, true, true),
        ConfigFieldSpec("getApiBaseUrlNew", ConfigGroup.USP, false, true),
        ConfigFieldSpec("secret", ConfigGroup.GRIC, true, true),
        ConfigFieldSpec("appId", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("appVersion", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("tenantId", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("salesPlatform", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("tspPlatform", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("deviceBrand", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("deviceModel", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("deviceOsVersion", ConfigGroup.GRIC, false, true),
        ConfigFieldSpec("devicePlatform", ConfigGroup.GRIC, false, true),
        // 手表互联 SDK 密钥：沿用底座本机加密配置；未配手表不得阻塞手机。
        ConfigFieldSpec("sdkKey", ConfigGroup.WATCH, true, false),
    )

    val groups: List<ConfigGroup> = listOf(ConfigGroup.LYNKCO, ConfigGroup.USP, ConfigGroup.GRIC, ConfigGroup.WATCH)

    fun specs(group: ConfigGroup): List<ConfigFieldSpec> = fields.filter { it.group == group }

    /** 占位值不算配置：空串、常见占位符与模板变量形式都要识别。 */
    fun isPlaceholder(value: String?): Boolean {
        val v = value?.trim()?.lowercase() ?: return true
        if (v.isEmpty()) return true
        if (v in setOf("placeholder", "changeme", "change_me", "todo", "tbd", "xxx", "xxxx", "<secret>", "待填", "待配置")) return true
        return v.startsWith("{{") && v.endsWith("}}")
    }

    fun missing(group: ConfigGroup, values: Map<String, String>): List<String> =
        specs(group).filter { it.required }.map { it.key }.filter { k -> values[k].isNullOrBlank() }

    /** 本机配置的环境标识与默认环境不一致：拒绝混用，不做跨环境拼接。 */
    fun environmentProblem(localEnvironment: String?, bundledEnvironment: String = ENVIRONMENT): String? =
        if (localEnvironment != null && localEnvironment.isNotBlank() && localEnvironment != bundledEnvironment) "环境不一致" else null
}

/**
 * 配置解析顺序：完整本机配置 > 可随包分发的默认参数。
 * 本机配置只要出现就不与默认参数拼接（避免部分损坏被默认值掩盖、以及跨环境混用）。
 */
class AppConfigResolver(
    private val bundled: Map<String, String> = emptyMap(),
    private val local: Map<String, String>? = null,
    private val localUnreadable: Boolean = false,
    private val localEnvironment: String? = null,
) {
    fun resolve(group: ConfigGroup): ConfigResolution {
        if (localUnreadable) return ConfigResolution(group, false, ConfigSource.NONE, problem = "本地配置无法解密")
        AppDefaults.environmentProblem(localEnvironment)?.let {
            return ConfigResolution(group, false, ConfigSource.NONE, problem = it)
        }
        val specs = AppDefaults.specs(group)
        val localVals = local.orEmpty().filterKeys { k -> specs.any { it.key == k } }
        if (localVals.isNotEmpty()) {
            val placeholders = localVals.filterValues { AppDefaults.isPlaceholder(it) }.keys.toList()
            if (placeholders.isNotEmpty()) return ConfigResolution(group, false, ConfigSource.LOCAL, placeholders, "占位值")
            val missing = specs.filter { it.required }.map { it.key }.filter { k -> localVals[k].isNullOrBlank() }
            if (missing.isNotEmpty()) return ConfigResolution(group, false, ConfigSource.LOCAL, missing, "本机配置不完整")
            return ConfigResolution(group, true, ConfigSource.LOCAL)
        }
        // 未配置本机值时只允许使用可分发字段。
        val allowed = specs.filter { it.required && it.distributable }.map { it.key }
        val b = bundled.filterKeys { it in allowed }
        val missing = allowed.filter { b[it].isNullOrBlank() || AppDefaults.isPlaceholder(b[it]) } +
            specs.filter { it.required && !it.distributable }.map { it.key }
        if (missing.isNotEmpty()) return ConfigResolution(group, false, ConfigSource.NONE, missing, "缺少配置")
        return ConfigResolution(group, true, ConfigSource.BUNDLED)
    }

    /** 手机可用性只看 LYNKCO/USP/GRIC；WATCH 缺项不阻塞手机。 */
    fun phoneReady(): Boolean = listOf(ConfigGroup.LYNKCO, ConfigGroup.USP, ConfigGroup.GRIC).all { resolve(it).ready }
}
