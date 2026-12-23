package dev.lynkco.probe.data.remote.gric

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

import org.junit.Assert.assertEquals
import org.junit.Test

class GricSignatureTest {
    @Test fun goldenVectorForStatusGet() {
        val headers = mapOf(
            "accept-language" to "zh_CN",
            "authorization" to "JWT.X.Y",
            "x-api-signature-version" to "2.1",
            "x-app-id" to "GEELYCNCH001M0001",
            "x-timestamp" to "1800000000000",
            "x-device-id" to "dev-1",
        )
        assertEquals(
            "um6n5+IlQCaO4lCeriNX02PfIWDSGrpQpRfGScLCPO4=",
            GricSignature.build("GET", "/ms-vehicle-status/api/v2.0/vehicle/status/latest", headers, "", "", "test-gric-secret"),
        )
    }

    @Test fun goldenVectorWithBodyAndQuery() {
        val headers = mapOf(
            "accept-language" to "zh_CN",
            "x-api-signature-version" to "2.1",
            "x-app-id" to "GEELYCNCH001M0001",
            "x-timestamp" to "1800000000000",
        )
        assertEquals(
            "LYAJ5exQvrGLnz4pPgAswSypAxNgA97qTil/EWtg3LU=",
            GricSignature.build("POST", "/x/gric/token", headers, "{\"authCode\":\"abc\",\"identityType\":\"1\"}", "os=1", "test-gric-secret"),
        )
    }

    @Test fun headerOrderDoesNotChangeSignature() {
        val a = linkedMapOf("x-b" to "2", "x-a" to "1", "accept-language" to "zh_CN", "x-signature" to "ignored")
        val b = linkedMapOf("accept-language" to "zh_CN", "x-a" to "1", "x-b" to "2")
        assertEquals(
            GricSignature.build("GET", "/p", a, "", "", "s"),
            GricSignature.build("GET", "/p", b, "", "", "s"),
        )
    }
}
