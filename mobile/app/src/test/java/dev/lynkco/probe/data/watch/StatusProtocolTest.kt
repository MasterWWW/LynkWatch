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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusProtocolTest {
    @Test fun parsesPlainStatusGet() {
        val x = StatusProtocol.parseInbound("{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"demo-001\"}")
        assertTrue(x is StatusProtocol.Inbound.Get)
        assertEquals("demo-001", (x as StatusProtocol.Inbound.Get).id)
        assertNull(x.ctx)
    }

    @Test fun unwrapsSdkStringWrapper() {
        val inner = "{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"a1\",\"ctx\":\"c1\"}"
        val raw = JSONObject().put("data", inner).toString()
        val x = StatusProtocol.parseInbound(raw) as StatusProtocol.Inbound.Get
        assertEquals("a1", x.id); assertEquals("c1", x.ctx)
    }

    @Test fun rejectsBadVersionIdSizeAndDepth() {
        assertEquals("VERSION", (StatusProtocol.parseInbound("{\"v\":2,\"type\":\"STATUS_GET\",\"id\":\"a1\"}") as StatusProtocol.Inbound.Bad).code)
        assertEquals("ID", (StatusProtocol.parseInbound("{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"a b\"}") as StatusProtocol.Inbound.Bad).code)
        assertEquals("TOO_LARGE", (StatusProtocol.parseInbound("x".repeat(5000)) as StatusProtocol.Inbound.Bad).code)
        val deep = "{\"v\":1,\"type\":\"STATUS_GET\",\"id\":\"a1\",\"x\":{\"a\":{\"b\":{\"c\":{\"d\":1}}}}}"
        assertEquals("TOO_DEEP", (StatusProtocol.parseInbound(deep) as StatusProtocol.Inbound.Bad).code)
    }

    @Test fun nonStatusMessagesReturnNullAndUnexpectedStatusTypesAreBad() {
        assertNull(StatusProtocol.parseInbound("{\"type\":\"PING\",\"id\":\"12345678\"}"))
        assertNull(StatusProtocol.parseInbound("not json"))
        assertEquals("TYPE", (StatusProtocol.parseInbound("{\"v\":1,\"type\":\"STATUS_RESULT\",\"id\":\"a1\"}") as StatusProtocol.Inbound.Bad).code)
    }

    @Test fun statusResultHasExplicitNullsAndFields() {
        val s = StatusProtocol.statusResult("demo-001", "sample-a", "cloud", null, 1800000000000L, 0, 210, "electric")
        val o = JSONObject(s)
        assertEquals(1, o.getInt("v")); assertEquals("STATUS_RESULT", o.getString("type"))
        assertTrue(o.isNull("sampledAt")); assertEquals(0, o.getInt("batteryPct")); assertEquals(210, o.getInt("rangeKm"))
        assertEquals("electric", o.getString("rangeKind")); assertEquals(1800000000000L, o.getLong("queriedAt"))
    }

    @Test fun errorEnvelope() {
        val e = JSONObject(StatusProtocol.error("demo-001", "account", "LOGIN_REQUIRED"))
        assertEquals("ERROR", e.getString("type")); assertEquals("account", e.getString("stage")); assertEquals("LOGIN_REQUIRED", e.getString("code"))
    }

    @Test fun newIdIsEightDigitsAndUnique() {
        val ids = List(20) { StatusProtocol.newId(1700000000000) }
        assertTrue(ids.all { it.length == 8 && it.all(Char::isDigit) })
        assertEquals(20, ids.toSet().size)
    }
}
