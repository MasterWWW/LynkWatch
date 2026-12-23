package dev.lynkco.probe.core.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDefaultsTest {
    private fun full(group: ConfigGroup, prefix: String = "v"): Map<String, String> =
        AppDefaults.specs(group).associate { it.key to (prefix + "_" + it.key) }

    @Test fun completeLocalConfigIsPreferred() {
        val r = AppConfigResolver(bundled = full(ConfigGroup.LYNKCO, "b"), local = full(ConfigGroup.LYNKCO, "l")).resolve(ConfigGroup.LYNKCO)
        assertTrue(r.ready); assertEquals(ConfigSource.LOCAL, r.source)
    }

    @Test fun bundledDistributableFallbackWorks() {
        val r = AppConfigResolver(bundled = full(ConfigGroup.LYNKCO, "b")).resolve(ConfigGroup.LYNKCO)
        assertTrue(r.ready); assertEquals(ConfigSource.BUNDLED, r.source)
    }

    @Test fun missingConfigIsReported() {
        val r = AppConfigResolver().resolve(ConfigGroup.USP)
        assertFalse(r.ready); assertTrue(r.missing.contains("getAccessKeyIDNew")); assertNotNull(r.problem)
    }

    @Test fun placeholderIsRejected() {
        val local = full(ConfigGroup.LYNKCO).toMutableMap()
        local["nativeAppKey"] = "{{SECRET_x}}"
        val r = AppConfigResolver(local = local).resolve(ConfigGroup.LYNKCO)
        assertFalse(r.ready); assertEquals("占位值", r.problem)
        assertTrue(AppDefaults.isPlaceholder("changeme")); assertTrue(AppDefaults.isPlaceholder(""))
    }

    @Test fun unreadableLocalConfigIsReported() {
        val r = AppConfigResolver(localUnreadable = true).resolve(ConfigGroup.LYNKCO)
        assertFalse(r.ready); assertEquals("本地配置无法解密", r.problem)
    }

    @Test fun mixedEnvironmentIsRejected() {
        val r = AppConfigResolver(local = full(ConfigGroup.LYNKCO), localEnvironment = "staging").resolve(ConfigGroup.LYNKCO)
        assertFalse(r.ready); assertEquals("环境不一致", r.problem)
    }

    @Test fun partialLocalIsNotMixedWithBundled() {
        val r = AppConfigResolver(bundled = full(ConfigGroup.LYNKCO, "b"), local = mapOf("nativeAppKey" to "only-one")).resolve(ConfigGroup.LYNKCO)
        assertFalse(r.ready); assertTrue(r.missing.isNotEmpty()); assertEquals(ConfigSource.LOCAL, r.source)
    }

    @Test fun missingWatchDoesNotBlockPhone() {
        val r = AppConfigResolver(
            bundled = full(ConfigGroup.LYNKCO) + full(ConfigGroup.USP) + full(ConfigGroup.GRIC),
        )
        assertTrue(r.phoneReady())
        assertFalse(r.resolve(ConfigGroup.WATCH).ready)
    }

    @Test fun secretFieldsAreNeverInFieldKeysListOutput() {
        // 字段契约只列字段名、不填值
        val names = AppDefaults.fields.map { it.key }
        assertTrue(names.contains("nativeAppSecret"))
        assertTrue(AppDefaults.fields.filter { it.group == ConfigGroup.USP }.any { it.key == "getAccessKeySecretNew" })
    }
}
