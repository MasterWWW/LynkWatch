package dev.lynkco.probe.data.watch

import dev.lynkco.probe.core.common.*
import dev.lynkco.probe.core.network.*
import dev.lynkco.probe.core.security.*
import dev.lynkco.probe.domain.model.*
import dev.lynkco.probe.domain.usecase.*
import dev.lynkco.probe.data.repository.*
import dev.lynkco.probe.data.local.*
import dev.lynkco.probe.data.remote.lynkco.*
import dev.lynkco.probe.data.remote.gric.*
import dev.lynkco.probe.data.watch.*
import dev.lynkco.probe.app.di.*
import dev.lynkco.probe.feature.auth.*
import dev.lynkco.probe.feature.watch.*

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class XlinkProtocolTest {
    private val ping = """{"type":"PING","id":"01234567"}"""

    @Test fun acceptWatchAndHealthEnvelopes() {
        for (s in listOf(ping, JSONObject().put("msg", ping).toString(), """{"data":$ping}""")) {
            assertEquals("01234567", pingId(s))
        }
    }

    @Test fun rejectMalformedOrUnrelatedMessages() {
        for (s in listOf(null, "", "{}", "x".repeat(4097), ping.replace("PING","PONG"),
            ping.replace("01234567","123"), ping.replace("01234567","0123456X"))) {
            assertNull(pingId(s))
        }
    }

    @Test fun preserveIdWithoutEchoingInput() {
        val data = JSONObject(pongBody("01234567"))
        assertEquals("PONG", data.getString("type"))
        assertEquals("01234567", data.getString("id"))
        assertEquals(2, data.length())
    }
}
