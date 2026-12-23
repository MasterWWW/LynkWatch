package dev.lynkco.probe.data.repository
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.common.LynkCoRefreshGateway


import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class LynkCoCredentials(
    val accountId: String,
    val deviceId: String,
    val token: String,
    val refreshToken: String,
    val tokenExpireAt: Long = 0L,
    val refreshExpireAt: Long = 0L,
)

sealed interface LynkCoStoreLoad {
    data class Loaded(val credentials: LynkCoCredentials) : LynkCoStoreLoad
    data object Empty : LynkCoStoreLoad
    data class Unavailable(val reason: String) : LynkCoStoreLoad
}

interface LynkCoSessionStore {
    fun load(): LynkCoStoreLoad
    fun save(credentials: LynkCoCredentials)
    fun clear()
}

sealed interface LynkCoSessionState {
    data object LoggedOut : LynkCoSessionState
    data class LoggedIn(val accountId: String, val tokenExpireAt: Long) : LynkCoSessionState
    data class Unavailable(val reason: String) : LynkCoSessionState
}

/**
 * 同一 store 的跨实例存储版本（F1）。
 *
 * 若同一份存在磁盘上的会话被两个 LynkCoSession 实例持有（例如页面重建前遗留的实例），
 * 任何 signIn / signOut / 失效清理 / 续期写回都会推进这个版本。
 * 旧实例的迟到回调（成功或 ACCOUNT 拒绝）按版本被拒绝：不写回、不清理新账号。
 * 应用内通常是单一实例（LynkCoSessionRegistry），这里是等效的跨实例护栏。
 */
private object LynkCoStoreVersions {
    private val versions = WeakHashMap<LynkCoSessionStore, AtomicLong>()

    private fun slot(store: LynkCoSessionStore): AtomicLong = synchronized(versions) {
        versions[store] ?: AtomicLong(0L).also { versions[store] = it }
    }

    fun get(store: LynkCoSessionStore): Long = slot(store).get()

    fun bump(store: LynkCoSessionStore): Long = slot(store).incrementAndGet()
}

/**
 * 领克账号会话。与 vivo/BlueXlink 的 SDK 配置分开存放，互不清除。
 *
 * 规则：
 * - 过期前 60 秒视为需要续期；并发过期只发起一次续期（single-flight，refreshSlot 是 Deferred）；
 * - 只读请求收到「账号失效」时最多强制续期一次并补发一次；
 *   若这次失败请求用的凭证版本已被别的请求刷新过，复用当前 token 不再重复刷新（F4）；
 * - 服务端拒绝续期（ACCOUNT）：推进 generation（旧成功/旧失败都作废）、清凭据、清存储、回调清理钩子（F2）；
 * - 保存/清除失败不抛给调用方，状态按真实情况发布（F3）；
 * - 退出/换号递增 generation，旧回调一律丢弃；跨实例还会被存储版本拒绝（F1）。
 */
class LynkCoSession(
    private val store: LynkCoSessionStore,
    private val gateway: LynkCoRefreshGateway,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val newRequestId: () -> String = { "S" + java.util.UUID.randomUUID().toString().take(6) },
    private val onAccountStateCleared: () -> Unit = {},
) {
    companion object {
        const val SAFETY_MARGIN_MS = 60_000L
    }

    private val lock = Mutex()
    private val generation = AtomicLong(0L)
    private val credentialVersion = AtomicLong(0L)
    private val refreshSlot = AtomicReference<Deferred<LynkCoResult<String>>?>(null)

    @Volatile
    private var credentials: LynkCoCredentials? = null

    @Volatile
    private var stateValue: LynkCoSessionState = LynkCoSessionState.LoggedOut

    /** 进程首次初始化标记：restore() 只在会话首次使用前读一次存储（R1/R2）。 */
    private var initialized = false

    val state: LynkCoSessionState
        get() = stateValue

    fun generation(): Long = generation.get()

    fun isCurrent(epoch: Long): Boolean = generation.get() == epoch

    fun accountId(): String? = credentials?.accountId

    /** 当前会话的 deviceId。restore 之后检查与续期都使用这个持久化的原值（F6）。 */
    fun deviceId(): String? = credentials?.deviceId

    fun credentialVersion(): Long = credentialVersion.get()

    suspend fun restore(): LynkCoSessionState = lock.withLock {
        if (initialized) return@withLock stateValue
        initialized = true
        val loaded = runCatching { store.load() }.getOrElse { LynkCoStoreLoad.Unavailable(it.javaClass.simpleName) }
        stateValue = when (loaded) {
            is LynkCoStoreLoad.Loaded -> {
                if (loaded.credentials.accountId.isBlank()) {
                    // 清除失败时写入的 tombstone：账号为空，视为未登录，不能读回被撤销的会话。
                    credentials = null
                    LynkCoSessionState.LoggedOut
                } else {
                    // R3：相同凭证的重复 restore 不算发生过刷新，只有内容变化才推进 credentialVersion。
                    if (credentials != loaded.credentials) {
                        credentials = loaded.credentials
                        credentialVersion.incrementAndGet()
                    }
                    LynkCoSessionState.LoggedIn(loaded.credentials.accountId, loaded.credentials.tokenExpireAt)
                }
            }
            LynkCoStoreLoad.Empty -> {
                credentials = null
                LynkCoSessionState.LoggedOut
            }
            is LynkCoStoreLoad.Unavailable -> {
                credentials = null
                LynkCoSessionState.Unavailable(loaded.reason)
            }
        }
        stateValue
    }

    suspend fun signIn(creds: LynkCoCredentials) {
        var hadPrevious = false
        lock.withLock {
            hadPrevious = credentials != null
            initialized = true
            generation.incrementAndGet()
            refreshSlot.set(null)
            credentialVersion.incrementAndGet()
            val saved = runCatching { store.save(creds) }
            if (saved.isSuccess) {
                credentials = creds
                stateValue = LynkCoSessionState.LoggedIn(creds.accountId, creds.tokenExpireAt)
                LynkCoStoreVersions.bump(store)
            } else {
                // 保存失败不能报“已登录”：凭据不留在内存，状态为 Unavailable（F3）。
                credentials = null
                stateValue = LynkCoSessionState.Unavailable("凭据保存失败")
                LynkCoStoreVersions.bump(store)
            }
        }
        if (hadPrevious) onAccountStateCleared()
    }

    suspend fun signOut() {
        lock.withLock {
            initialized = true
            generation.incrementAndGet()
            refreshSlot.set(null)
            credentials = null
            credentialVersion.incrementAndGet()
            stateValue = LynkCoSessionState.LoggedOut
            // R1/R2：清除在锁内完成（与 restore / 换号写回串行），失败则 tombstone / Unavailable。
            val erased = clearStore()
            LynkCoStoreVersions.bump(store)
            if (!erased) stateValue = LynkCoSessionState.Unavailable("凭据清除失败")
        }
        onAccountStateCleared()
    }

    suspend fun tokenForRequest(): LynkCoResult<String> {
        val g = generation.get()
        val snap = lock.withLock { credentials } ?: return needLogin()
        if (!needsRefresh(snap)) return LynkCoResult.Ok(snap.token)
        return refreshSingleFlight(g, force = false)
    }

    /**
     * 只读请求统一入口：带 token 调用 [call]；若服务端判账号失效，最多强制续期一次并补发一次。
     * 退出/换号后（generation 变了）任何迟到的结果都不会返回给调用方。
     */
    suspend fun <T> authorized(call: suspend (String) -> LynkCoResult<T>): LynkCoResult<T> {
        val g = generation.get()
        val token = when (val granted = tokenForRequest()) {
            is LynkCoResult.Ok -> granted.value
            is LynkCoResult.Err -> return granted
        }
        val usedVersion = credentialVersion.get()
        val first = call(token)
        // R5：首次读取返回前若 generation 已变（换号/退出），旧结果（含真实网络错误）不得返回。
        if (!isCurrent(g)) return cancelled()
        when (first) {
            is LynkCoResult.Ok -> return first
            is LynkCoResult.Err -> if (first.error.kind != LynkCoErrorKind.ACCOUNT) return first
        }
        val refreshedToken = when (val refreshed = refreshSingleFlight(g, force = true, usedVersion = usedVersion, usedToken = token)) {
            is LynkCoResult.Ok -> refreshed.value
            is LynkCoResult.Err -> return refreshed
        }
        val second = call(refreshedToken)
        if (!isCurrent(g)) return cancelled()
        return when (second) {
            is LynkCoResult.Ok -> second
            is LynkCoResult.Err -> if (second.error.kind == LynkCoErrorKind.ACCOUNT) {
                LynkCoResult.Err(second.error.copy(hint = "登录已失效，请重新登录"))
            } else {
                second
            }
        }
    }

    private fun needsRefresh(c: LynkCoCredentials): Boolean =
        c.tokenExpireAt > 0 && clock() >= c.tokenExpireAt - SAFETY_MARGIN_MS

    private suspend fun refreshSingleFlight(
        g: Long,
        force: Boolean,
        usedVersion: Long? = null,
        usedToken: String? = null,
    ): LynkCoResult<String> {
        var joined: Deferred<LynkCoResult<String>>? = null
        var immediate: LynkCoResult<String>? = null
        lock.withLock {
            if (generation.get() != g) {
                immediate = cancelled()
                return@withLock
            }
            val snap = credentials
            if (snap == null) {
                immediate = needLogin()
                return@withLock
            }
            if (!force && !needsRefresh(snap)) {
                immediate = LynkCoResult.Ok(snap.token)
                return@withLock
            }
            // F4：失败请求用的凭证版本/token 已经变了（别人刚刷新过）→ 复用当前 token，不再发起第二次刷新。
            // PEER-5：除了 credentialVersion，再比对请求实际用过的 token，补上「读 version 不在同一快照」的竞态。
            if (force && ((usedVersion != null && credentialVersion.get() != usedVersion) ||
                    (usedToken != null && snap.token != usedToken))) {
                immediate = LynkCoResult.Ok(snap.token)
                return@withLock
            }
            val existing = refreshSlot.get()
            if (existing != null) {
                joined = existing
            } else {
                val storeVersion = LynkCoStoreVersions.get(store)
                val job = scope.async { doRefresh(g, snap, storeVersion) }
                refreshSlot.set(job)
                job.invokeOnCompletion { if (refreshSlot.get() === job) refreshSlot.compareAndSet(job, null) }
                joined = job
            }
        }
        immediate?.let { return it }
        val job = joined ?: return cancelled()
        return try {
            job.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LynkCoResult.Err(
                LynkCoError("会话续期", LynkCoErrorKind.UNKNOWN, hint = "请求异常，请稍后重试", requestId = newRequestId()),
            )
        }
    }

    private suspend fun doRefresh(
        g: Long,
        stale: LynkCoCredentials,
        storeVersionAtStart: Long,
    ): LynkCoResult<String> {
        val result = try {
            gateway.refresh(stale.refreshToken, stale.deviceId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return LynkCoResult.Err(
                LynkCoError("会话续期", LynkCoErrorKind.UNKNOWN, hint = "请求异常，请稍后重试", requestId = newRequestId()),
            )
        }
        return when (result) {
            is LynkCoResult.Ok -> {
                val t = result.value
                val next = stale.copy(
                    token = t.token,
                    refreshToken = t.refreshToken.ifEmpty { stale.refreshToken },
                    tokenExpireAt = t.expireAt ?: 0L,
                    refreshExpireAt = t.refreshExpireAt ?: stale.refreshExpireAt,
                )
                var failure: LynkCoResult.Err? = null
                lock.withLock {
                    if (generation.get() != g) return cancelled()
                    if (LynkCoStoreVersions.get(store) != storeVersionAtStart) return cancelled()
                    if (credentials == null) return cancelled()
                    if (runCatching { store.save(next) }.isSuccess) {
                        credentials = next
                        credentialVersion.incrementAndGet()
                        stateValue = LynkCoSessionState.LoggedIn(next.accountId, next.tokenExpireAt)
                        LynkCoStoreVersions.bump(store)
                    } else {
                        stateValue = LynkCoSessionState.Unavailable("凭据保存失败")
                        failure = LynkCoResult.Err(
                            LynkCoError("会话续期", LynkCoErrorKind.UNKNOWN, hint = "凭据保存失败，请稍后重试", requestId = newRequestId()),
                        )
                    }
                }
                val failed = failure
                if (failed != null) failed else LynkCoResult.Ok(next.token)
            }
            is LynkCoResult.Err -> {
                if (result.error.kind == LynkCoErrorKind.ACCOUNT) {
                    if (invalidateAccount(g, storeVersionAtStart)) {
                        LynkCoResult.Err(result.error.copy(hint = "登录已失效，请重新登录"))
                    } else {
                        cancelled()
                    }
                } else {
                    // B08：续期成功与失败都要统一检查会话版本。换号/退出后迟到的失败（含网络错误）
                    // 不能穿透给调用方，必须归为 CANCELLED；当前账号的真实错误照常返回。
                    if (generation.get() != g || LynkCoStoreVersions.get(store) != storeVersionAtStart) cancelled()
                    else result
                }
            }
        }
    }

    /**
     * 服务端拒绝续期（ACCOUNT）的唯一清理入口：
     * 只有仍是当前 generation 且存储版本未变的实例才能清理；推进 generation 使旧成功作废（F2）。
     */
    private suspend fun invalidateAccount(g: Long, storeVersionAtStart: Long): Boolean {
        var did = false
        lock.withLock {
            if (generation.get() == g && LynkCoStoreVersions.get(store) == storeVersionAtStart) {
                generation.incrementAndGet()
                refreshSlot.set(null)
                credentials = null
                credentialVersion.incrementAndGet()
                stateValue = LynkCoSessionState.LoggedOut
                // R1：清除在锁内完成，和 restore / 换号写回串行，旧清理不能覆盖新状态。
                val erased = clearStore()
                LynkCoStoreVersions.bump(store)
                if (!erased) stateValue = LynkCoSessionState.Unavailable("凭据清除失败")
                did = true
            }
        }
        if (!did) return false
        onAccountStateCleared()
        return true
    }

    /**
     * 清除本机会话。clear 抛异常时退而写入 tombstone（accountId 为空），
     * 保证重启后 restore() 读不回被撤销的会话（F3）。
     * true 表示存储里已没有有效会话。
     */
    private fun clearStore(): Boolean {
        val cleared = runCatching { store.clear() }.isSuccess
        if (cleared) return true
        return runCatching {
            store.save(LynkCoCredentials(accountId = "", deviceId = "", token = "", refreshToken = ""))
        }.isSuccess
    }

    private fun cancelled(): LynkCoResult.Err =
        LynkCoResult.Err(LynkCoError("会话", LynkCoErrorKind.CANCELLED, hint = "登录状态已变化，请重新操作", requestId = newRequestId()))

    private fun needLogin(): LynkCoResult.Err =
        LynkCoResult.Err(LynkCoError("会话", LynkCoErrorKind.ACCOUNT, hint = "请先登录", requestId = newRequestId()))
}
