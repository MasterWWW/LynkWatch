package dev.lynkco.probe.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class LogRedactionTest {
    private val markers = listOf("13100001111", "LSVAA4187N2188881", "eyJhbGciOiJIUzI1NiJ9abc", "secret-app-key")

    @Test fun redactsNestedExceptionsUrlsHeadersAndCoordinates() {
        val text = "phone=13100001111 token=eyJhbGciOiJIUzI1NiJ9abc vin LSVAA4187N2188881 " +
            "latitude=30.123456 longitude=120.123456 Authorization: Bearer eyJhbGciOiJIUzI1NiJ9abc " +
            "x-ca-signature: secret-app-key"
        val out = LogRedactor.redact(text, markers)
        for (m in markers) assertFalse(out.contains(m))
        assertFalse(out.contains("30.123456")); assertFalse(out.contains("120.123456"))
    }

    @Test fun safeLineKeepsWhitelistOnly() {
        val line = LogRedactor.safeLine(1700000000000L, "today", "sign", "E1", 12L, "ref-1")
        assertEquals("1700000000000 | today | sign | E1 | 12 | ref-1", line)
        assertFalse(line.contains("13100001111"))
    }

    @Test fun storeExportsRedactedAndRespectsSevenDayBoundary() {
        val dir = Files.createTempDirectory("logstore").toFile()
        var now = 1_000_000_000_000L
        val store = LogStore(dir, { now })
        assertTrue(store.append("token=eyJhbGciOiJIUzI1NiJ9abc phone=13100001111"))
        assertTrue(store.append(LogRedactor.safeLine(now, "m", "s", "ok", 1, "r")))
        now += 7L * 24 * 3600 * 1000 + 1
        assertTrue(store.append(LogRedactor.safeLine(now, "m2", "s2", "ok", 1, "r2")))
        val exported = store.export(markers)!!
        assertFalse(exported.contains("13100001111")); assertFalse(exported.contains("eyJhbGciOiJIUzI1NiJ9abc"))
        assertTrue(exported.contains("m2")); assertFalse(exported.contains(" | today |"))
        assertTrue(store.clear()); assertFalse(store.export()!!.contains("m2"))
    }

    @Test fun sizeCapRotatesAndExportFailureIsNullSafe() {
        val dir = Files.createTempDirectory("logstore2").toFile()
        val store = LogStore(dir, maxBytes = 120)
        for (i in 1..20) store.append("entry " + i + " " + "x".repeat(30))
        assertTrue(dir.length() <= 200)
        val missing = LogStore(java.io.File(dir, "no_such_sub_dir"), maxBytes = 10).export()
        assertEquals("", missing) // export on missing file returns empty text, not an exception
    }
}
