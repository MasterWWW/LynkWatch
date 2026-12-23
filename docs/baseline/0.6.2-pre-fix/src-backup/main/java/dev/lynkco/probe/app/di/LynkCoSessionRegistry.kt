package dev.lynkco.probe.app.di
import dev.lynkco.probe.data.repository.LynkCoSession


/**
 * 应用级单一会话入口（F1）。
 *
 * 整个进程只有一个 LynkCoSession：登录页重建、多个入口都从这里取同一个会话实例，
 * Mutex 锁、generation 与 refreshSlot 也只有一份（不再出现"旧页面实例仍能写回存储"）。
 */
object LynkCoSessionRegistry {
    private val lock = Any()

    @Volatile
    private var shared: LynkCoSession? = null

    fun getOrCreate(create: () -> LynkCoSession): LynkCoSession {
        shared?.let { return it }
        synchronized(lock) {
            shared?.let { return it }
            val created = create()
            shared = created
            return created
        }
    }

    /** 仅测试用：重置进程级单例。 */
    internal fun resetForTest() {
        synchronized(lock) { shared = null }
    }
}
