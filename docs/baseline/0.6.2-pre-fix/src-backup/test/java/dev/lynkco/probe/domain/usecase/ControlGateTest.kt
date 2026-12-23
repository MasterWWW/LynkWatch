package dev.lynkco.probe.domain.usecase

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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlGateTest {
    private var now = 1_000_000L
    private fun gate(): ControlGate = ControlGate(clock = { now }, ttlMs = 120_000L, newId = { "req-1" }).also {
        it.setContext("1001", "v1")
    }

    private fun enabledGate(): ControlGate = gate().also { it.enableControl() }

    @Test fun defaultIsDisabledAndReadOnly() {
        val g = gate()
        assertFalse(g.enabled); assertTrue(g.readOnly)
        val r = g.request(ControlIntent(ControlAction.UNLOCK))
        assertTrue(r is ControlOutcome.Reject && (r as ControlOutcome.Reject).code == "CONTROL_DISABLED")
        assertEquals(0, g.dispatchCount)
        assertTrue(ControlCapabilities.all.isNotEmpty())
        assertTrue(ControlCapabilities.all.all { !it.enabledByDefault && it.status.contains("待验") })
    }

    @Test fun confirmBindsAccountVehicleActionParamsAndDispatchesExactlyOnce() {
        val g = enabledGate()
        val req = (g.request(ControlIntent(ControlAction.SET_TEMP, 22.0)) as ControlOutcome.Ok).request!!
        assertEquals(ControlState.PENDING_CONFIRM, g.state)
        // 参数/车辆/账号任一不符都拒绝
        assertTrue(g.confirm(req.id, "1001", "v1", ControlAction.SET_TEMP, 23.0) is ControlOutcome.Reject)
        assertTrue(g.confirm(req.id, "1001", "v2", ControlAction.SET_TEMP, 22.0) is ControlOutcome.Reject)
        assertTrue(g.confirm(req.id, "2002", "v1", ControlAction.SET_TEMP, 22.0) is ControlOutcome.Reject)
        assertTrue(g.confirm(req.id, "1001", "v1", ControlAction.UNLOCK, null) is ControlOutcome.Reject)
        val ok = g.confirm(req.id, "1001", "v1", ControlAction.SET_TEMP, 22.0)
        assertTrue(ok is ControlOutcome.Ok)
        assertEquals(1, g.dispatchCount); assertEquals(ControlState.DISPATCHED, g.state)
        // 重复确认不会再下发
        assertTrue(g.confirm(req.id, "1001", "v1", ControlAction.SET_TEMP, 22.0) is ControlOutcome.Reject)
        assertEquals(1, g.dispatchCount)
    }

    @Test fun outOfBoundsAndBadParamsRejected() {
        val g = enabledGate()
        assertTrue((g.request(ControlIntent(ControlAction.SET_TEMP, 35.0)) as ControlOutcome.Reject).code == "TEMP_RANGE")
        assertTrue((g.request(ControlIntent(ControlAction.SET_TEMP, 15.5)) as ControlOutcome.Reject).code == "TEMP_RANGE")
        assertTrue((g.request(ControlIntent(ControlAction.SET_TEMP, 22.3)) as ControlOutcome.Reject).code == "TEMP_STEP")
        assertTrue((g.request(ControlIntent(ControlAction.SET_TEMP, null)) as ControlOutcome.Reject).code == "TEMP_REQUIRED")
        assertTrue((g.request(ControlIntent(ControlAction.UNLOCK, 22.0)) as ControlOutcome.Reject).code == "TEMP_NOT_ALLOWED")
    }

    @Test fun expiredConfirmationRejected() {
        val g = enabledGate()
        val req = (g.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!
        now += 120_001L
        assertTrue((g.confirm(req.id, "1001", "v1", ControlAction.LOCK, null) as ControlOutcome.Reject).code == "EXPIRED")
        assertEquals(0, g.dispatchCount)
    }

    @Test fun cancelAndDisconnectAndSwitchRejectConfirmation() {
        val g = enabledGate()
        val r1 = (g.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!
        assertTrue(g.cancel(r1.id)); assertEquals(ControlState.CANCELLED, g.state)
        assertTrue(g.confirm(r1.id, "1001", "v1", ControlAction.LOCK, null) is ControlOutcome.Reject)

        val r2 = (g.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!
        g.setConnected(false)
        assertTrue(g.confirm(r2.id, "1001", "v1", ControlAction.LOCK, null) is ControlOutcome.Reject)
        assertEquals(0, g.dispatchCount)

        g.setConnected(true)
        val r3 = (g.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!
        g.setContext("1001", "v2") // 确认后切车
        assertTrue(g.confirm(r3.id, "1001", "v1", ControlAction.LOCK, null) is ControlOutcome.Reject)
        assertEquals(0, g.dispatchCount)
    }

    @Test fun acceptedIsNotExecutedUntilVerifiedFinalFeedback() {
        val g = enabledGate()
        val req = (g.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!
        g.confirm(req.id, "1001", "v1", ControlAction.LOCK, null)
        assertEquals(ControlState.DISPATCHED, g.state)
        assertTrue(g.onAccepted(req.id)); assertEquals(ControlState.ACCEPTED, g.state)
        assertFalse(g.onFinalFeedback(req.id, verified = false, success = true))
        assertEquals(ControlState.ACCEPTED, g.state)
        assertTrue(g.onFinalFeedback(req.id, verified = true, success = true))
        assertEquals(ControlState.EXECUTED, g.state)
    }

    @Test fun timeoutOrRestartBecomesUnknownWithoutAutoResend() {
        val g = enabledGate()
        val req = (g.request(ControlIntent(ControlAction.UNLOCK)) as ControlOutcome.Ok).request!!
        g.confirm(req.id, "1001", "v1", ControlAction.UNLOCK, null)
        assertEquals(1, g.dispatchCount)
        assertTrue(g.onTimeoutOrRestart(req.id))
        assertEquals(ControlState.UNKNOWN, g.state)
        assertEquals(1, g.dispatchCount)
        // UNKNOWN 之后仍可凭可核验最终反馈收敛；不会自动重发
        assertTrue(g.onFinalFeedback(req.id, verified = true, success = false))
        assertEquals(ControlState.FAILED, g.state)
        assertEquals(1, g.dispatchCount)
    }

    @Test fun emergencyDisableStopsEverything() {
        val g = enabledGate()
        val req = (g.request(ControlIntent(ControlAction.UNLOCK)) as ControlOutcome.Ok).request!!
        g.emergencyDisable()
        assertFalse(g.enabled); assertTrue(g.readOnly); assertEquals(ControlState.CANCELLED, g.state)
        assertTrue(g.confirm(req.id, "1001", "v1", ControlAction.UNLOCK, null) is ControlOutcome.Reject)
        assertTrue(g.request(ControlIntent(ControlAction.LOCK)) is ControlOutcome.Reject)
    }

    // ---- B07：逐单账本 / 未决不覆盖 / 重启可查 / 乱序重复 ----
    @Test fun b07NewIntentDoesNotOverwritePendingReceiptAndUnconfirmedBlocksNewIntent() {
        var seq = 0
        val g = ControlGate(clock = { now }, ttlMs = 120_000L, newId = { "r" + (++seq) }).also { it.setContext("1001", "v1"); it.enableControl() }
        val a = (g.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!
        // 未确认时不能提交新意图（拒绝覆盖未决命令）
        assertTrue((g.request(ControlIntent(ControlAction.UNLOCK)) as ControlOutcome.Reject).code == "PENDING_CONFIRM_EXISTS")
        assertTrue(g.confirm(a.id, "1001", "v1", ControlAction.LOCK, null) is ControlOutcome.Ok)
        val b = (g.request(ControlIntent(ControlAction.UNLOCK)) as ControlOutcome.Ok).request!!
        assertTrue(g.onAccepted(a.id))       // 上一条受理回执不能丢
        assertEquals(ControlState.ACCEPTED, g.state)
        assertFalse(g.onAccepted(a.id))      // 重复回执不接受
        assertTrue(g.confirm(b.id, "1001", "v1", ControlAction.UNLOCK, null) is ControlOutcome.Ok)
        assertEquals(2, g.dispatchCount)     // a、b 各自至多一次
    }

    @Test fun b07RestartFromSnapshotCanQueryResultAndNeverResends() {
        val g = enabledGate()
        val req = (g.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!
        assertTrue(g.confirm(req.id, "1001", "v1", ControlAction.LOCK, null) is ControlOutcome.Ok)
        val snap = g.exportState()
        // 模拟新进程：新实例从快照恢复
        val g2 = ControlGate(clock = { now }, ttlMs = 120_000L, newId = { "other" })
        g2.importState(snap)
        assertEquals(1, g2.dispatchCount)
        assertTrue(g2.onTimeoutOrRestart(req.id))
        assertEquals(ControlState.UNKNOWN, g2.state)
        assertEquals(1, g2.dispatchCount)
        assertTrue(g2.onFinalFeedback(req.id, verified = true, success = true))
        assertEquals(ControlState.EXECUTED, g2.state)
        assertTrue(g2.confirm(req.id, "1001", "v1", ControlAction.LOCK, null) is ControlOutcome.Reject)
        assertEquals(1, g2.dispatchCount)
    }

    @Test fun b07DuplicateAndOutOfOrderReceiptsAreRejected() {
        val g = enabledGate()
        val req = (g.request(ControlIntent(ControlAction.UNLOCK)) as ControlOutcome.Ok).request!!
        assertFalse(g.onAccepted(req.id)) // 还没下发就说受理 → 拒
        g.confirm(req.id, "1001", "v1", ControlAction.UNLOCK, null)
        assertTrue(g.onTimeoutOrRestart(req.id))
        assertEquals(ControlState.UNKNOWN, g.state)
        assertFalse(g.onAccepted(req.id)) // 已 UNKNOWN，迟到受理不再把状态推进
        assertEquals(ControlState.UNKNOWN, g.state)
    }
    // ---- 第二轮复审 FINAL-02-android.patch 的 2 项反例（原样纳入正式回归）----

    @Test fun final2DisableDuringConfirmation() {
        var interrupt = false
        lateinit var gate: ControlGate
        gate = ControlGate(clock={ if(interrupt) gate.emergencyDisable(); now })
        gate.enableControl()
        gate.setContext("A","1")
        val id=(gate.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!.id
        interrupt=true
        gate.confirm(id,"A","1",ControlAction.LOCK,null)
        assertTrue(gate.readOnly)
        assertEquals(0,gate.dispatchCount)
    }

    @Test fun final2RestartMustNotRestoreAuthority() {
        val gate=ControlGate(clock={now})
        gate.enableControl()
        gate.setContext("A","1")
        val id=(gate.request(ControlIntent(ControlAction.LOCK)) as ControlOutcome.Ok).request!!.id
        val next=ControlGate(clock={now+1})
        next.importState(gate.exportState())
        next.confirm(id,"A","1",ControlAction.LOCK,null)
        assertEquals(0,next.dispatchCount)
    }

    // ---- BATCH-fix-02 追加：重启导入后默认只读、待确认意图转 CANCELLED ----
    @Test fun c06ImportStateForcesReadOnlyAndCancelsPending() {
        val gate=ControlGate(clock={now})
        gate.enableControl()
        gate.setContext("A","1")
        gate.request(ControlIntent(ControlAction.LOCK))
        val next=ControlGate(clock={now+1})
        next.importState(gate.exportState())
        assertFalse(next.enabled)
        assertTrue(next.readOnly)
        assertEquals(ControlState.CANCELLED, next.state)
        assertEquals(0, next.dispatchCount)
    }


    // ---- peer S2 5.4 修复后追加：request 的 clock() 重入 ----
    @Test fun c06RequestClockReentryDisablesDoesNotLeavePending() {
        var interrupt = false
        lateinit var gate: ControlGate
        gate = ControlGate(clock = { if (interrupt) gate.emergencyDisable(); now })
        gate.enableControl(); gate.setContext("A", "1")
        interrupt = true
        val out = gate.request(ControlIntent(ControlAction.LOCK))
        assertTrue(out is ControlOutcome.Reject)
        assertEquals(ControlState.IDLE, gate.state)
        assertTrue(gate.readOnly)
    }

}