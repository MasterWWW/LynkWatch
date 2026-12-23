package dev.lynkco.probe.data.repository

import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.model.PhoneControlKind
import dev.lynkco.probe.domain.model.VehicleIds
import dev.lynkco.probe.domain.repository.ControlSendResult
import dev.lynkco.probe.domain.repository.PhoneControlGateway
import dev.lynkco.probe.domain.usecase.PhoneControlGate
import dev.lynkco.probe.domain.usecase.PhoneControlState
import dev.lynkco.probe.domain.usecase.PhoneGateOutcome
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PhoneControlServiceTest {
    private val vin = "LSVAA4187N2188881"
    private val vk = VehicleIds.key(vin)
    private val intent = PhoneControlIntent(PhoneControlKind.AC_ON, temperatureC = 24.0)

    private class Channel(
        var poll: suspend (String) -> ControlSendResult = { ControlSendResult.Accepted(JSONObject("{\"operationResult\":\"1\"}")) },
        var send: suspend () -> ControlSendResult,
    ) : PhoneControlGateway {
        override suspend fun send(path: String, body: JSONObject, token: String, deviceId: String) = send()
        override suspend fun pollResult(requestId: String, token: String, deviceId: String) = poll(requestId)
    }

    private fun service(channel: PhoneControlGateway, gate: PhoneControlGate = PhoneControlGate(clock = { 1L }, newId = { "p1" })) =
        PhoneControlService(gate, channel, { LynkCoResult.Ok("tok") }, { "dev" }, clock = { 1L }, sleep = { })

    private fun enabled(gate: PhoneControlGate) = gate.also { it.enableForSimulation() }

    @Test fun confirmCountsSeparatelyAndBusyRetriesOnce() = runBlocking {
        val writes = AtomicInteger(0)
        val ch = Channel {
            writes.incrementAndGet()
            if (writes.get() == 1) ControlSendResult.BusyNotAccepted("已有指令在执行")
            else ControlSendResult.Accepted(JSONObject("{\"sessionId\":\"s1\"}"))
        }
        val gate = enabled(PhoneControlGate(clock = { 1L }, newId = { "p1" }))
        val svc = service(ch, gate)
        svc.setContext("a", vk, 1, 1)
        val req = svc.request(intent, "a", vk, 1, 1) as PhoneGateOutcome.Ok
        val out = svc.confirm(req.record.id, intent, "a", vk, 1, 1, vin)
        assertTrue(out is PhoneGateOutcome.Ok)
        assertEquals(2, writes.get())
        assertEquals(1, gate.totalConfirms()); assertEquals(1, gate.totalLogicalDispatches()); assertEquals(2, gate.totalHttpWrites())
        assertEquals(1, gate.totalAccepted()); assertEquals(1, gate.totalResults())
        assertEquals(PhoneControlState.EXECUTED, (out as PhoneGateOutcome.Ok).record.state)
    }

    @Test fun missingReceiptIdGoesUnknownNoPolling() = runBlocking {
        val polls = AtomicInteger(0)
        val ch = Channel(send = { ControlSendResult.Accepted(JSONObject("{}")) }, poll = { polls.incrementAndGet(); ControlSendResult.Accepted(JSONObject("{}")) })
        val gate = enabled(PhoneControlGate(clock = { 1L }, newId = { "p1" }))
        val svc = service(ch, gate); svc.setContext("a", vk, 1, 1)
        val req = svc.request(intent, "a", vk, 1, 1) as PhoneGateOutcome.Ok
        val out = svc.confirm(req.record.id, intent, "a", vk, 1, 1, vin)
        assertTrue(out is PhoneGateOutcome.Reject && out.code == "NO_RECEIPT_ID")
        assertEquals(0, polls.get()) // 无编号禁止轮询
        assertEquals(PhoneControlState.UNKNOWN, gate.state(req.record.id))
    }

    @Test fun pollCapsAtTwentyThenUnknown() = runBlocking {
        val polls = AtomicInteger(0)
        val ch = Channel(send = { ControlSendResult.Accepted(JSONObject("{\"requestId\":\"r1\"}")) }, poll = { polls.incrementAndGet(); ControlSendResult.Accepted(JSONObject("{\"operationResult\":\"3\"}")) })
        val gate = enabled(PhoneControlGate(clock = { 1L }, newId = { "p1" }))
        val svc = service(ch, gate); svc.setContext("a", vk, 1, 1)
        val req = svc.request(intent, "a", vk, 1, 1) as PhoneGateOutcome.Ok
        svc.confirm(req.record.id, intent, "a", vk, 1, 1, vin)
        assertEquals(20, polls.get())
        assertEquals(PhoneControlState.UNKNOWN, gate.state(req.record.id))
        assertEquals(1, gate.totalHttpWrites()) // 轮询不增加写次数
    }

    @Test fun securityVerificationAndAccountInvalidAreDeterministicFailures() = runBlocking {
        val ch = Channel(send = { ControlSendResult.SecurityVerification("SECURITY", "需要安全验证") })
        val gate = enabled(PhoneControlGate(clock = { 1L }, newId = { "p1" }))
        val svc = service(ch, gate); svc.setContext("a", vk, 1, 1)
        val req = svc.request(intent, "a", vk, 1, 1) as PhoneGateOutcome.Ok
        val out = svc.confirm(req.record.id, intent, "a", vk, 1, 1, vin)
        assertTrue(out is PhoneGateOutcome.Reject && out.code == "SECURITY_VERIFICATION")
        assertEquals(PhoneControlState.FAILED, gate.state(req.record.id))
        assertEquals(1, gate.totalHttpWrites()) // 不自动重发
    }

    @Test fun restartForcesReadOnlyAndUnknownPending() = runBlocking {
        val gate = enabled(PhoneControlGate(clock = { 1L }, newId = { "p1" }))
        val ch = Channel(send = { ControlSendResult.Accepted(JSONObject("{\"requestId\":\"r1\"}")) })
        val svc = service(ch, gate); svc.setContext("a", vk, 1, 1)
        val req = svc.request(intent, "a", vk, 1, 1) as PhoneGateOutcome.Ok
        svc.confirm(req.record.id, intent, "a", vk, 1, 1, vin)
        val snapshot = gate.exportState()
        val g2 = PhoneControlGate(); g2.importState(snapshot)
        assertFalse(g2.enabled); assertTrue(g2.readOnly)
        assertTrue(g2.exportState().contains("UNKNOWN") || g2.exportState().contains("EXECUTED"))
    }
}
