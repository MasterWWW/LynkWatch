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

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalTime

class ProtocolTest {
    @Test fun discoveryTokenRequiresPrefixAndEightDigits() {
        fun decode(id: String) = Protocol.fromToken(java.util.UUID.fromString(id), LocalTime.MIDNIGHT)
        assertEquals("01234567", decode("b4d9d262-7762-47f7-84df-6b8d01234567")?.id)
        assertNull(decode("b4d9d262-7762-47f7-84df-6b8d0123456a"))
        assertNull(decode("b4d9d261-7762-47f7-84df-6b8d01234567"))
    }

    @Test fun responsePreservesLeadingZeroesAndFitsOneWrite() {
        val reply = Protocol.receive("P01234567".toByteArray(), LocalTime.of(8, 9, 5))!!
        assertEquals("01234567", reply.id)
        assertEquals("08:09:05", reply.time)
        assertEquals("R0123456708090585", reply.bytes.decodeToString())
        assertTrue(reply.bytes.size <= 20)
    }

    @Test fun invalidRequestsAreRejected() {
        for (bad in listOf("", "P1234567", "P123456789", "P1234567X", "R12345678", "P1234567\n")) {
            assertNull(Protocol.receive(bad.toByteArray(), LocalTime.MIDNIGHT))
        }
    }
}
