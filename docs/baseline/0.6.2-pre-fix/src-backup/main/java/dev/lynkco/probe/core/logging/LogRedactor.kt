package dev.lynkco.probe.core.logging

/** 日志脱敏：白名单字段 + 导出前二次过滤。任何敏感标记都不得进入文件或导出文本。 */
object LogRedactor {
    private val MOBILE = Regex("""(?<!\d)1\d{10}(?!\d)""")
    private val VIN = Regex("""(?<![A-Za-z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Za-z0-9])""")
    private val BEARER = Regex("""(?i)(bearer|token|authorization|refreshToken|appsecret|appSecret|x-ca-signature)[=: ]+[A-Za-z0-9._\-+/=]{6,}""")
    private val PHONE_JSON = Regex("""("(?:phone|mobile|token|refreshToken|vin|plateNo|latitude|longitude)"\s*:\s*)"[^"]*" """.trim())
    private val UUID_LIKE = Regex("""[A-Fa-f0-9]{32,}""")
    private val COORDS = Regex("""(?i)(latitude|longitude|lat|lng|lon)\s*[=:]\s*-?\d+(?:\.\d+)?""")

    fun redact(text: String, markers: List<String> = emptyList()): String {
        var out = text
        for (m in markers) if (m.isNotBlank()) out = out.replace(m, "***")
        out = BEARER.replace(out, "***")
        out = PHONE_JSON.replace(out) { m -> m.groupValues[1] + "\"***\"" }
        out = MOBILE.replace(out, "***")
        out = VIN.replace(out, "***")
        out = COORDS.replace(out, "***")
        out = UUID_LIKE.replace(out, "***")
        return out
    }

    /** 白名单字段：只保留时间、模块、阶段、公开结果码、耗时、随机关联号。 */
    fun safeLine(timeMs: Long, module: String, stage: String, code: String?, durationMs: Long?, ref: String?): String {
        fun clean(s: String?) = s?.replace(Regex("""[^A-Za-z0-9_.:\-]"""), "")?.take(40) ?: "-"
        return listOf(timeMs.toString(), clean(module), clean(stage), clean(code), durationMs?.toString() ?: "-", clean(ref)).joinToString(" | ")
    }
}

/**
 * 应用私有日志存储：默认保留最近 7 天且总量不超过 5 MiB，先到先轮转。
 * 导出文本先经 [LogRedactor] 二次过滤；可清空。失败以返回结果表达，不抛异常给调用方。
 */
class LogStore(
    private val dir: java.io.File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = 7L * 24 * 3600 * 1000,
    private val maxBytes: Long = 5L * 1024 * 1024,
) {
    private val file get() = java.io.File(dir, "app.log")

    fun append(line: String): Boolean = runCatching {
        dir.mkdirs()
        val now = clock()
        val existing = if (file.exists()) file.readLines() else emptyList()
        val kept = existing.filter { entryTime(it)?.let { t -> now - t <= maxAgeMs } ?: true }
        val all = kept + (now.toString() + " " + line)
        var text = all.joinToString("\n")
        var i = 0
        while (text.toByteArray(Charsets.UTF_8).size > maxBytes && i < all.size - 1) { i++; text = all.subList(i, all.size).joinToString("\n") }
        file.writeText(text)
        true
    }.getOrDefault(false)

    fun export(markers: List<String> = emptyList()): String? = runCatching {
        if (!file.exists()) return ""
        val now = clock()
        val lines = file.readLines().filter { entryTime(it)?.let { t -> now - t <= maxAgeMs } ?: true }
        LogRedactor.redact(lines.joinToString("\n"), markers)
    }.getOrNull()

    fun clear(): Boolean = runCatching { if (file.exists()) file.delete(); true }.getOrDefault(false)

    private fun entryTime(line: String): Long? = line.substringBefore(' ').toLongOrNull()
}
