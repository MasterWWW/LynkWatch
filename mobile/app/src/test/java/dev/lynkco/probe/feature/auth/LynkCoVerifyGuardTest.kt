package dev.lynkco.probe.feature.auth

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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LynkCoVerifyGuardTest {
    @Test fun cancelledRoundIgnoresLateSuccess() {
        val guard = LynkCoVerifyGuard()
        val round = guard.begin("13800000000")
        guard.cancel()
        var sends = 0
        if (guard.consume(round.id) != null) sends++
        assertEquals(0, sends)
    }

    @Test fun duplicateSuccessConsumesOnlyOnce() {
        val guard = LynkCoVerifyGuard()
        val round = guard.begin("13800000000")
        var sends = 0
        if (guard.consume(round.id) != null) sends++
        if (guard.consume(round.id) != null) sends++
        assertEquals(1, sends)
    }

    @Test fun previousRoundCallbackCannotConsumeNewRound() {
        val guard = LynkCoVerifyGuard()
        val first = guard.begin("13800000000")
        guard.cancel()
        val second = guard.begin("13800000000")
        assertNull(guard.consume(first.id))
        assertNotNull(guard.consume(second.id))
    }

    @Test fun roundKeepsPhoneBoundAtBegin() {
        val guard = LynkCoVerifyGuard()
        val round = guard.begin("13800000000")
        val accepted = guard.consume(round.id)
        assertNotNull(accepted)
        assertEquals("13800000000", accepted!!.phone)
    }

    @Test fun closedOrFailedRoundCanBeginAgain() {
        val guard = LynkCoVerifyGuard()
        val first = guard.begin("13800000000")
        guard.cancel() // onClose / onError -> cancelVerify()
        val second = guard.begin("13800000000")
        assertNull(guard.consume(first.id))
        assertNotNull(guard.consume(second.id))
    }

    @Test fun consumingClearsActiveRound() {
        val guard = LynkCoVerifyGuard()
        val round = guard.begin("13800000000")
        assertNotNull(guard.consume(round.id))
        assertNull(guard.current())
    }

    @Test fun leavingPageInvalidatesRound() {
        val guard = LynkCoVerifyGuard()
        val round = guard.begin("13800000000")
        guard.cancel() // onDispose
        assertNull(guard.consume(round.id))
        assertNull(guard.current())
    }

    // ===== R4：来源轮次绑定的回调（页面实际使用的 consumeFrom / cancelFrom / isCurrent） =====

    @Test fun staleSuccessCannotConsumeNewRound() {
        val guard = LynkCoVerifyGuard()
        val sends = mutableListOf<String>()
        val a = guard.begin("13800000001")
        guard.cancel()
        val b = guard.begin("13800000002")
        guard.consumeFrom(a.id)?.let { sends += it.phone }
        assertEquals(0, sends.size)
        assertTrue(guard.isCurrent(b.id))
        guard.consumeFrom(b.id)?.let { sends += it.phone }
        assertEquals(listOf("13800000002"), sends)
    }

    @Test fun staleClosedOrFailedCannotCancelNewRound() {
        val guard = LynkCoVerifyGuard()
        val a = guard.begin("13800000001")
        guard.cancel()
        val b = guard.begin("13800000002")
        assertFalse(guard.cancelFrom(a.id))
        assertTrue(guard.isCurrent(b.id))
        assertTrue(guard.cancelFrom(b.id))
        assertNull(guard.current())
    }

    @Test fun duplicateSuccessFromBoundSourceSendsAtMostOnce() {
        val guard = LynkCoVerifyGuard()
        var sends = 0
        val round = guard.begin("13800000001")
        if (guard.consumeFrom(round.id) != null) sends++
        if (guard.consumeFrom(round.id) != null) sends++
        assertEquals(1, sends)
    }

    @Test fun pageCallbackHarnessKeepsNewRoundIntact() {
        val guard = LynkCoVerifyGuard()
        var busy = false
        var message = ""
        var sends = 0
        val a = guard.begin("13800000001")
        busy = true
        guard.cancel()
        busy = false
        message = "已取消滑块验证"
        val b = guard.begin("13800000002")
        busy = true
        // A 的迟到成功、关闭、失败都不能影响 B
        if (guard.consumeFrom(a.id) != null) sends++
        if (guard.cancelFrom(a.id)) { busy = false; message = "A closed" }
        assertEquals(0, sends)
        assertTrue(busy)
        assertEquals("已取消滑块验证", message)
        assertTrue(guard.isCurrent(b.id))
        // B 的成功；之后重复成功只允许一次发送意图
        if (guard.consumeFrom(b.id) != null) sends++
        if (guard.consumeFrom(b.id) != null) sends++
        assertEquals(1, sends)
    }
}
