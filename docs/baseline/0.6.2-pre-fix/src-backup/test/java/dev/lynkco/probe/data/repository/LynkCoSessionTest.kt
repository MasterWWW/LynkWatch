package dev.lynkco.probe.data.repository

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

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemoryStore(start: LynkCoStoreLoad = LynkCoStoreLoad.Empty) : LynkCoSessionStore {
    var loadResult: LynkCoStoreLoad = start
    var saved: LynkCoCredentials? = null
    var saves = 0
    var clears = 0
    var failOnSave = false
    var failOnClear = false

    override fun load(): LynkCoStoreLoad = loadResult

    override fun save(credentials: LynkCoCredentials) {
        if (failOnSave) throw IllegalStateException("keystore unavailable")
        saves++
        saved = credentials
        loadResult = LynkCoStoreLoad.Loaded(credentials)
    }

    override fun clear() {
        if (failOnClear) throw IllegalStateException("keystore unavailable")
        clears++
        saved = null
        loadResult = LynkCoStoreLoad.Empty
    }
}

private class FakeGateway : LynkCoRefreshGateway {
    var calls = 0
    var answer: suspend (String, String) -> LynkCoResult<LynkCoTokens> = { _, _ -> error("not configured") }

    override suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens> {
        calls++
        return answer(refreshToken, deviceId)
    }
}

private fun newTokens(token: String = "new-token", refresh: String = "new-refresh") =
    LynkCoResult.Ok(LynkCoTokens(token, refresh, 9_000_000_000_000L, null))

private fun accountError() = LynkCoResult.Err(LynkCoError("测试", LynkCoErrorKind.ACCOUNT, "E401", "", "R1"))

class LynkCoSessionTest {
    private val now = 1_000_000L
    private val later = now + 600_000L

    private fun creds(
        tokenExpireAt: Long = later,
        accountId: String = "1001",
        token: String = "old-token",
    ) = LynkCoCredentials(accountId, "dev-1", token, "old-refresh", tokenExpireAt)

    @Test fun restoreLoadsEmptyAndUnavailable() = runBlocking {
        val loadedStore = MemoryStore(LynkCoStoreLoad.Loaded(creds()))
        val s1 = LynkCoSession(loadedStore, FakeGateway(), clock = { now }, scope = this)
        assertEquals(LynkCoSessionState.LoggedIn("1001", later), s1.restore())
        assertEquals("1001", s1.accountId())

        val s2 = LynkCoSession(MemoryStore(), FakeGateway(), clock = { now }, scope = this)
        assertEquals(LynkCoSessionState.LoggedOut, s2.restore())
        assertNull(s2.accountId())

        val s3 = LynkCoSession(MemoryStore(LynkCoStoreLoad.Unavailable("keystore失效")), FakeGateway(), clock = { now }, scope = this)
        assertEquals(LynkCoSessionState.Unavailable("keystore失效"), s3.restore())
        assertNull(s3.accountId())
        assertEquals(LynkCoErrorKind.ACCOUNT, (s3.tokenForRequest() as LynkCoResult.Err).error.kind)
    }

    @Test fun validTokenIsUsedWithoutRefresh() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 120_000L)))
        val gw = FakeGateway()
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val r = s.tokenForRequest()
        assertEquals("old-token", (r as LynkCoResult.Ok).value)
        assertEquals(0, gw.calls)
    }

    @Test fun expiredTokenRefreshesAndPersists() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        gw.answer = { _, _ -> newTokens() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val r = s.tokenForRequest()
        assertEquals("new-token", (r as LynkCoResult.Ok).value)
        assertEquals(1, gw.calls)
        assertEquals("new-token", store.saved?.token)
        assertEquals("new-refresh", store.saved?.refreshToken)
        assertTrue(s.state is LynkCoSessionState.LoggedIn)
    }

    @Test fun concurrentExpiryTriggersSingleRefresh() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        gw.answer = { _, _ -> delay(50); newTokens() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val all = List(8) { async { s.tokenForRequest() } }.awaitAll()
        assertEquals(1, gw.calls)
        assertTrue(all.all { it is LynkCoResult.Ok && it.value == "new-token" })
    }

    @Test fun rejectedRefreshReturnsToLogin() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        gw.answer = { _, _ -> accountError() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val r = s.tokenForRequest()
        assertTrue(r is LynkCoResult.Err)
        assertEquals(LynkCoErrorKind.ACCOUNT, (r as LynkCoResult.Err).error.kind)
        assertEquals(LynkCoSessionState.LoggedOut, s.state)
        assertTrue(store.clears >= 1)
        assertNull(store.saved)
    }

    @Test fun networkFailureKeepsSessionAndCanRetry() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        var attempts = 0
        gw.answer = { _, _ ->
            attempts++
            if (attempts == 1) LynkCoResult.Err(LynkCoError("会话续期", LynkCoErrorKind.NETWORK, hint = "断网")) else newTokens()
        }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        assertEquals(LynkCoErrorKind.NETWORK, (s.tokenForRequest() as LynkCoResult.Err).error.kind)
        assertTrue(s.state is LynkCoSessionState.LoggedIn)
        assertEquals(0, store.clears)
        val r = s.tokenForRequest()
        assertEquals("new-token", (r as LynkCoResult.Ok).value)
        assertEquals(2, gw.calls)
    }

    @Test fun logoutDuringRefreshDoesNotResurrectSession() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        val gate = CompletableDeferred<LynkCoResult<LynkCoTokens>>()
        gw.answer = { _, _ -> gate.await() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val job = async { s.tokenForRequest() }
        while (gw.calls == 0) yield()
        s.signOut()
        gate.complete(newTokens())
        val r = job.await()
        assertEquals(LynkCoErrorKind.CANCELLED, (r as LynkCoResult.Err).error.kind)
        assertEquals(LynkCoSessionState.LoggedOut, s.state)
        assertEquals(0, store.saves)
        assertNull(store.saved)
        assertTrue(store.clears >= 1)
    }

    @Test fun authorizedRetriesOnceAfterAccountError() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 120_000L)))
        val gw = FakeGateway()
        gw.answer = { _, _ -> newTokens() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        var n = 0
        val seen = mutableListOf<String>()
        val r = s.authorized { tok ->
            seen += tok
            if (n++ == 0) accountError() else LynkCoResult.Ok("yes")
        }
        assertEquals("yes", (r as LynkCoResult.Ok).value)
        assertEquals(listOf("old-token", "new-token"), seen)
        assertEquals(1, gw.calls)
    }

    @Test fun authorizedStopsAfterSecondAccountError() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 120_000L)))
        val gw = FakeGateway()
        gw.answer = { _, _ -> newTokens() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        var n = 0
        val r = s.authorized { n++; accountError() }
        assertEquals(LynkCoErrorKind.ACCOUNT, (r as LynkCoResult.Err).error.kind)
        assertEquals(2, n)
        assertEquals(1, gw.calls)
    }

    @Test fun authorizedDoesNotRetryServiceError() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 120_000L)))
        val gw = FakeGateway()
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        var n = 0
        val r = s.authorized {
            n++
            LynkCoResult.Err(LynkCoError("查询", LynkCoErrorKind.SERVICE, "E500", "", "R"))
        }
        assertEquals(LynkCoErrorKind.SERVICE, (r as LynkCoResult.Err).error.kind)
        assertEquals(1, n)
        assertEquals(0, gw.calls)
    }

    @Test fun oldCallbackRejectedAfterSignOut() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 120_000L)))
        val gw = FakeGateway()
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<LynkCoResult<String>>()
        val job = async { s.authorized { entered.complete(Unit); gate.await() } }
        entered.await()
        s.signOut()
        gate.complete(LynkCoResult.Ok("late-result"))
        assertEquals(LynkCoErrorKind.CANCELLED, (job.await() as LynkCoResult.Err).error.kind)
    }

    @Test fun switchAccountClearsOldStateAndBumpsEpoch() = runBlocking {
        var cleared = 0
        val store = MemoryStore()
        val s = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this, onAccountStateCleared = { cleared++ })
        s.signIn(creds(accountId = "1001"))
        val firstEpoch = s.generation()
        s.signIn(creds(accountId = "2002"))
        assertEquals(1, cleared)
        assertTrue(s.generation() > firstEpoch)
        assertFalse(s.isCurrent(firstEpoch))
        assertEquals("2002", s.accountId())
        assertTrue(s.state is LynkCoSessionState.LoggedIn)
    }

    @Test fun signInSurvivesStoreFailureAsUnavailable() = runBlocking {
        val store = MemoryStore()
        store.failOnSave = true
        val s = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        s.signIn(creds())
        assertEquals(LynkCoSessionState.Unavailable("凭据保存失败"), s.state)
        assertNull(s.accountId())
    }

    @Test fun signOutClearsStoreAndAccountState() = runBlocking {
        var cleared = 0
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds()))
        val s = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this, onAccountStateCleared = { cleared++ })
        s.restore()
        s.signOut()
        assertEquals(1, cleared)
        assertTrue(store.clears >= 1)
        assertNull(s.accountId())
        assertEquals(LynkCoSessionState.LoggedOut, s.state)
    }

    @Test fun tokenForRequestWithoutCredentialsAsksForLogin() = runBlocking {
        val s = LynkCoSession(MemoryStore(), FakeGateway(), clock = { now }, scope = this)
        s.restore()
        val r = s.tokenForRequest()
        assertEquals(LynkCoErrorKind.ACCOUNT, (r as LynkCoResult.Err).error.kind)
        assertEquals("请先登录", r.error.hint)
    }

    @Test fun logoutDuringConcurrentRefreshCancelsAllAndSavesNothing() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        val gate = CompletableDeferred<LynkCoResult<LynkCoTokens>>()
        gw.answer = { _, _ -> gate.await() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val jobs = List(5) { async { s.tokenForRequest() } }
        while (gw.calls == 0) yield()
        repeat(20) { yield() }
        s.signOut()
        gate.complete(newTokens())
        val results = jobs.awaitAll()
        assertTrue(results.all { it is LynkCoResult.Err && it.error.kind == LynkCoErrorKind.CANCELLED })
        assertEquals(1, gw.calls)
        assertEquals(0, store.saves)
        assertNull(store.saved)
        assertEquals(LynkCoSessionState.LoggedOut, s.state)
    }

    @Test fun newAccountDoesNotJoinStaleRefreshFromPreviousEpoch() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        val oldGate = CompletableDeferred<LynkCoResult<LynkCoTokens>>()
        gw.answer = { _, _ -> oldGate.await() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val oldJob = async { s.tokenForRequest() }
        while (gw.calls == 0) yield()
        s.signOut()
        s.signIn(LynkCoCredentials("2002", "dev-2", "new-token", "new-rt", now + 1_000L, 0L))
        gw.answer = { _, _ -> newTokens("fresh-token") }
        val fresh = s.tokenForRequest()
        assertEquals("fresh-token", (fresh as LynkCoResult.Ok).value)
        oldGate.complete(newTokens())
        assertEquals(LynkCoErrorKind.CANCELLED, (oldJob.await() as LynkCoResult.Err).error.kind)
        assertEquals(2, gw.calls)
    }

    // ===== P1-fix-01：最终复审四个反例（按原样纳入）与补充回归 =====

    @Test fun reviewOldPageCannotReplaceNewAccount() = runBlocking {
        val store = MemoryStore()
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val api = FakeGateway().apply { answer = { _, _ -> entered.complete(Unit); gate.await(); newTokens() } }
        fun page() = LynkCoSession(store, api, clock = { now }, scope = this)
        val old = page()
        old.signIn(creds(now - 1))
        val caller = async { old.tokenForRequest() }
        entered.await()
        caller.cancel()
        caller.join()
        val current = page()
        current.restore()
        current.signOut()
        current.signIn(creds(accountId = "2002"))
        gate.complete(Unit)
        yield()
        val reopened = page()
        reopened.restore()
        assertEquals("2002", reopened.accountId())
    }

    @Test fun reviewRefreshStorageFailure() = runBlocking {
        val store = MemoryStore()
        val api = FakeGateway().apply { answer = { _, _ -> newTokens() } }
        val s = LynkCoSession(store, api, clock = { now })
        s.signIn(creds(now - 1))
        store.failOnSave = true
        assertTrue(s.tokenForRequest() is LynkCoResult.Err)
    }

    @Test fun reviewStaggeredAccountErrors() = runBlocking {
        val api = FakeGateway().apply { answer = { _, _ -> newTokens() } }
        val s = LynkCoSession(MemoryStore(), api, clock = { now }, scope = this)
        s.signIn(creds())
        val gate = CompletableDeferred<Unit>()
        val slow = async { s.authorized { if (it == "old-token") { gate.await(); accountError() } else LynkCoResult.Ok(1) } }
        yield()
        s.authorized { if (it == "old-token") accountError() else LynkCoResult.Ok(1) }
        gate.complete(Unit)
        slow.await()
        assertEquals(1, api.calls)
    }

    @Test fun reviewLateSuccessAfterRevocation() = runBlocking {
        val api = FakeGateway().apply { answer = { _, _ -> accountError() } }
        val s = LynkCoSession(MemoryStore(), api, clock = { now }, scope = this)
        s.signIn(creds())
        val gate = CompletableDeferred<Unit>()
        val old = async { s.authorized { gate.await(); LynkCoResult.Ok(1) } }
        yield()
        s.authorized<Int> { accountError() }
        assertEquals(LynkCoSessionState.LoggedOut, s.state)
        gate.complete(Unit)
        assertTrue(old.await() is LynkCoResult.Err)
    }

    @Test fun pageRebuildSharesOneAppLevelSession() = runBlocking {
        LynkCoSessionRegistry.resetForTest()
        try {
            val store = MemoryStore(LynkCoStoreLoad.Loaded(creds()))
            var created = 0
            fun page(): LynkCoSession = LynkCoSessionRegistry.getOrCreate {
                created++
                LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
            }
            val first = page()
            first.restore()
            val second = page()
            assertSame(first, second)
            assertEquals(1, created)
            assertEquals("1001", second.accountId())
            assertEquals(first.generation(), second.generation())
        } finally {
            LynkCoSessionRegistry.resetForTest()
        }
    }

    @Test fun lateAccountRejectionAfterSwitchDoesNotClearNewAccount() = runBlocking {
        val store = MemoryStore()
        var cleared = 0
        val gw = FakeGateway()
        val gate = CompletableDeferred<LynkCoResult<LynkCoTokens>>()
        gw.answer = { _, _ -> gate.await() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this, onAccountStateCleared = { cleared++ })
        s.signIn(creds(tokenExpireAt = now + 1_000L))
        val job = async { s.tokenForRequest() }
        while (gw.calls == 0) yield()
        s.signOut()
        s.signIn(creds(accountId = "2002"))
        val afterSwitch = cleared
        gate.complete(accountError())
        assertTrue(job.await() is LynkCoResult.Err)
        assertEquals(afterSwitch, cleared)
        assertEquals("2002", s.accountId())
        assertEquals("2002", store.saved?.accountId)
        assertTrue(s.state is LynkCoSessionState.LoggedIn)
    }

    @Test fun refreshSaveFailureRecoversAfterStoreUsable() = runBlocking {
        val store = MemoryStore()
        val api = FakeGateway().apply { answer = { _, _ -> newTokens() } }
        val s = LynkCoSession(store, api, clock = { now }, scope = this)
        s.signIn(creds(now - 1))
        store.failOnSave = true
        assertTrue(s.tokenForRequest() is LynkCoResult.Err)
        assertEquals(LynkCoSessionState.Unavailable("凭据保存失败"), s.state)
        store.failOnSave = false
        val r = s.tokenForRequest()
        assertEquals("new-token", (r as LynkCoResult.Ok).value)
        assertTrue(s.state is LynkCoSessionState.LoggedIn)
        assertEquals("new-token", store.saved?.token)
        assertEquals(2, api.calls)
    }

    @Test fun clearFailureFallsBackToTombstoneSoRestartCannotRevive() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway().apply { answer = { _, _ -> accountError() } }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        store.failOnClear = true
        assertTrue(s.tokenForRequest() is LynkCoResult.Err)
        assertNull(s.accountId())
        assertEquals(LynkCoSessionState.LoggedOut, s.state)
        assertEquals("", store.saved?.accountId)
        val reopened = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        assertEquals(LynkCoSessionState.LoggedOut, reopened.restore())
        assertNull(reopened.accountId())
        store.failOnClear = false
        reopened.signIn(creds())
        assertTrue(reopened.state is LynkCoSessionState.LoggedIn)
    }

    @Test fun signOutClearFailureIsContainedAndTombstoned() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds()))
        val s = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        s.restore()
        store.failOnClear = true
        s.signOut()
        assertNull(s.accountId())
        assertEquals("", store.saved?.accountId)
        val reopened = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        assertEquals(LynkCoSessionState.LoggedOut, reopened.restore())
    }

    @Test fun signInSaveFailureCanRetry() = runBlocking {
        val store = MemoryStore()
        store.failOnSave = true
        val s = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        s.signIn(creds())
        assertEquals(LynkCoSessionState.Unavailable("凭据保存失败"), s.state)
        store.failOnSave = false
        s.signIn(creds())
        assertTrue(s.state is LynkCoSessionState.LoggedIn)
        assertEquals("1001", s.accountId())
        assertEquals("1001", store.saved?.accountId)
    }

    @Test fun concurrentAccountErrorsTriggerSingleRefresh() = runBlocking {
        val api = FakeGateway().apply { answer = { _, _ -> delay(20); newTokens() } }
        val s = LynkCoSession(MemoryStore(), api, clock = { now }, scope = this)
        s.signIn(creds())
        val results = List(3) {
            async { s.authorized { tok -> if (tok == "old-token") accountError() else LynkCoResult.Ok(1) } }
        }.awaitAll()
        assertEquals(1, api.calls)
        assertTrue(results.all { it is LynkCoResult.Ok })
    }

    @Test fun restoredDeviceIdIsUsedForRefreshAndStableAcrossReopen() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val seen = mutableListOf<String>()
        val gw = FakeGateway().apply { answer = { _, dev -> seen += dev; newTokens() } }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        assertEquals("dev-1", s.deviceId())
        s.tokenForRequest()
        assertEquals(listOf("dev-1"), seen)
        val reopened = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        reopened.restore()
        assertEquals("dev-1", reopened.deviceId())
    }

    @Test fun deviceIdFollowsSignInAndSignOut() = runBlocking {
        val s = LynkCoSession(MemoryStore(), FakeGateway(), clock = { now }, scope = this)
        assertNull(s.deviceId())
        s.signIn(creds())
        assertEquals("dev-1", s.deviceId())
        s.signOut()
        assertNull(s.deviceId())
    }

    @Test fun cancelledCallerDoesNotLeaveStaleRefreshSlot() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds(tokenExpireAt = now + 1_000L)))
        val gw = FakeGateway()
        val gate = CompletableDeferred<LynkCoResult<LynkCoTokens>>()
        gw.answer = { _, _ -> gate.await() }
        val s = LynkCoSession(store, gw, clock = { now }, scope = this)
        s.restore()
        val versionBefore = s.credentialVersion()
        val caller = async { s.tokenForRequest() }
        while (gw.calls == 0) yield()
        caller.cancel()
        caller.join()
        gate.complete(LynkCoResult.Ok(LynkCoTokens("t2", "r2", now + 1_000L, null)))
        while (s.credentialVersion() == versionBefore) yield()
        gw.answer = { _, _ -> LynkCoResult.Ok(LynkCoTokens("t3", "r3", now + 1_000_000L, null)) }
        val r = s.tokenForRequest()
        assertEquals("t3", (r as LynkCoResult.Ok).value)
        assertEquals(2, gw.calls)
    }

    // ===== P1-fix-02：第二轮复审四个反例（按 P1-round2.patch 原样纳入） =====

    @Test fun round2RestoreWhileRevoking() = runBlocking {
        val backing = MemoryStore()
        val entered = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        val store = object : LynkCoSessionStore by backing {
            override fun clear() {
                entered.complete(Unit)
                check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                backing.clear()
            }
        }
        val api = FakeGateway().apply { answer = { _, _ -> accountError() } }
        val s = LynkCoSession(store, api, clock = { now })
        s.signIn(creds())
        val revoked = async { s.authorized<Int> { accountError() } }
        kotlinx.coroutines.withTimeout(5000) { entered.await() }
        val reopening = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { s.restore() }
        release.countDown()
        revoked.await()
        reopening.await()
        assertEquals(LynkCoStoreLoad.Empty, backing.load())
        assertNull(s.accountId())
    }

    @Test fun round2FailedLogoutCannotRestoreSameProcess() = runBlocking {
        val store = MemoryStore()
        val s = LynkCoSession(store, FakeGateway(), clock = { now })
        s.signIn(creds())
        store.failOnClear = true
        store.failOnSave = true
        s.signOut()
        assertTrue(s.state is LynkCoSessionState.Unavailable)
        s.restore()
        assertNull(s.accountId())
    }

    @Test fun round2RestoringIdenticalCredentialIsNotRefresh() = runBlocking {
        val api = FakeGateway().apply { answer = { _, _ -> newTokens() } }
        val s = LynkCoSession(MemoryStore(), api, clock = { now }, scope = this)
        s.signIn(creds())
        var first = true
        val result = s.authorized {
            if (first) { first = false; s.restore() }
            if (it == "old-token") accountError() else LynkCoResult.Ok(1)
        }
        assertEquals(1, api.calls)
        assertTrue(result is LynkCoResult.Ok)
    }

    @Test fun round2OldErrorAfterSwitch() = runBlocking {
        val s = LynkCoSession(MemoryStore(), FakeGateway(), clock = { now })
        s.signIn(creds())
        val outcome = s.authorized<Int> {
            s.signIn(creds(accountId = "2002"))
            LynkCoResult.Err(LynkCoError("test", LynkCoErrorKind.NETWORK, "offline", "", "test"))
        }
        assertEquals(LynkCoErrorKind.CANCELLED, (outcome as LynkCoResult.Err).error.kind)
    }

    @Test fun logoutFailureCanBeRetriedAfterStorageRecovers() = runBlocking {
        val store = MemoryStore()
        val s = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        s.signIn(creds())
        store.failOnClear = true
        store.failOnSave = true
        s.signOut()
        assertEquals(LynkCoSessionState.Unavailable("凭据清除失败"), s.state)
        assertNull(s.accountId())
        store.failOnClear = false
        store.failOnSave = false
        s.signOut()
        assertEquals(LynkCoSessionState.LoggedOut, s.state)
        assertEquals(1, store.clears)
        val reopened = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        assertEquals(LynkCoSessionState.LoggedOut, reopened.restore())
    }

    @Test fun restoreIsOneShotAndCannotRereadRevokedCredential() = runBlocking {
        val store = MemoryStore(LynkCoStoreLoad.Loaded(creds()))
        val s = LynkCoSession(store, FakeGateway(), clock = { now }, scope = this)
        assertEquals(LynkCoSessionState.LoggedIn("1001", later), s.restore())
        s.signOut()
        // 同进程再次 restore 不得重读已撤销的凭据
        assertEquals(LynkCoSessionState.LoggedOut, s.restore())
        assertNull(s.accountId())
    }
}
