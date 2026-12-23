package dev.lynkco.probe.app.di
import dev.lynkco.probe.data.watch.Bridge
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.data.watch.StatusResponder
import dev.lynkco.probe.data.local.AndroidLynkCoSessionStore
import dev.lynkco.probe.data.repository.LynkCoSession
import dev.lynkco.probe.data.remote.gric.GricApi
import dev.lynkco.probe.data.remote.gric.GricSecrets
import dev.lynkco.probe.data.local.AndroidGricSecretStore
import dev.lynkco.probe.data.repository.VehicleSession
import dev.lynkco.probe.data.repository.PhoneStatusCache
import dev.lynkco.probe.data.repository.PhoneVehicleSession
import dev.lynkco.probe.data.local.ScheduleStore
import dev.lynkco.probe.data.repository.ScheduleRepository
import dev.lynkco.probe.data.repository.ScheduleRunLog
import dev.lynkco.probe.worker.ScheduleScheduler
import dev.lynkco.probe.data.remote.usp.UspApi
import dev.lynkco.probe.data.remote.usp.UspConfig
import dev.lynkco.probe.data.remote.lynkco.LynkCoTaskApi
import dev.lynkco.probe.core.network.UrlConnectionTransport
import dev.lynkco.probe.data.remote.lynkco.LynkCoApi
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.data.local.AndroidLynkCoSecretStore


import android.content.Context

/**
 * 登录页运行时接线：应用级单例（F1）。
 * 整个进程共享同一个 LynkCoRuntime / LynkCoSession / LynkCoApi；
 * 页面重建后仍拿同一个会话实例（LynkCoSessionRegistry 提供同一实例）。
 */
class LynkCoRuntime private constructor(app: Context) {
    private val appContext = app.applicationContext
    private val secretStore = AndroidLynkCoSecretStore(appContext)

    @Volatile
    var secrets: LynkCoSecrets? = runCatching { secretStore.load() }.getOrNull()

    val api = LynkCoApi(secrets = { secrets }, transport = UrlConnectionTransport())

    /** 手机业务新网关：任务接口（签到/分享/积分）与 USP（车况/行程/回执）。 */
    val taskApi = LynkCoTaskApi(secrets = { secrets }, transport = UrlConnectionTransport())

    @Volatile
    var uspConfig: UspConfig? = null
    val uspApi = UspApi(config = { uspConfig }, transport = UrlConnectionTransport())
    val phoneVehicles = PhoneVehicleSession()
    val phoneStatusCache = PhoneStatusCache()

    /** 计划：加密持久化（账号/车辆/执行摘要）+ 唯一 WorkManager 任务。 */
    private val scheduleStore = ScheduleStore(appContext)
    val scheduleRepository = ScheduleRepository(load = { scheduleStore.loadRaw() }, save = { scheduleStore.saveRaw(it) })
    val scheduleRunLog = ScheduleRunLog(scheduleStore)

    /** P2/P3：选车与状态缓存（仅内存）；随账号清理。 */
    val vehicles = VehicleSession()

    private val gricStore = AndroidGricSecretStore(appContext)

    /** GRIC 配置：启动时从本机加密存储读回（重启保留，不再每次输入）。 */
    @Volatile
    var gricSecrets: GricSecrets? = runCatching { gricStore.load() }.getOrNull()

    fun saveGricSecrets(value: GricSecrets) {
        gricStore.save(value)
        gricSecrets = value
    }

    @Volatile
    var gricJwt: String? = null

    val gricApi = GricApi(
        secrets = { gricSecrets },
        transport = UrlConnectionTransport(),
        appSecrets = { secrets },
    )

    /** 手机 GRIC 列表授权（phoneListMode：允许空 appsecret 头）。与手表 gricApi 分开实例。 */
    val phoneGricApi = GricApi(
        secrets = { gricSecrets },
        transport = UrlConnectionTransport(),
        appSecrets = { secrets },
        phoneListMode = true,
    )

    val session: LynkCoSession = LynkCoSessionRegistry.getOrCreate {
        LynkCoSession(
            AndroidLynkCoSessionStore(appContext),
            api,
            onAccountStateCleared = {
                vehicles.clearAll()
                phoneVehicles.clear()
                gricJwt = null
                gricApi.clearAuth()
                scheduleStore.clear()
                ScheduleScheduler.cancel(appContext)
            },
        )
    }

    val statusResponder: StatusResponder by lazy {
        StatusResponder(session, vehicles, gricApi, jwt = {
            val t = gricJwt
            if (t.isNullOrBlank()) LynkCoResult.Err(LynkCoError("车辆授权", LynkCoErrorKind.INPUT, hint = "缺少 GRIC 授权，请先在手机获取"))
            else LynkCoResult.Ok(t)
        })
    }

    /**
     * B04：把状态应答器挂到应用级 SDK 接收器（进程内一次，页面切换/销毁都不清除）。
     * 由 MainActivity.onCreate 调用：即使当前停在车辆页或登录页，STATUS_GET 也能被处理。
     */
    fun installBridge() {
        Bridge.statusHandler = { raw -> statusResponder.handleReply(raw) }
        Bridge.statusValidator = { reply -> statusResponder.stillValid(reply) }
    }

    /**
     * C05：把「失效」事件（换号 / 切车 / 授权撤销）转成给表端的主动失效通知。
     * 只在真的失效时调用一次（VehicleSession 的 invalidateListener）；真机送达待验。
     */
    private val watchInvalidator: (String) -> Unit = { reason ->
        runCatching { Bridge.notifyWatchInvalidate(reason) }
    }

    init {
        vehicles.invalidateListener = watchInvalidator
    }

    fun saveSecrets(value: LynkCoSecrets) {
        secretStore.save(value)
        secrets = value
    }

    /** 计划重排：设置变化、登录、启动后调用；无账号/无启用计划时取消唯一任务。 */
    fun reconcileSchedule(context: Context = appContext) {
        ScheduleScheduler.reconcile(context, scheduleRepository.loadSettings(), session.accountId(), phoneVehicles.selectedKey())
    }

    fun cancelSchedule(context: Context = appContext) {
        ScheduleScheduler.cancel(context)
    }

    companion object {
        @Volatile
        private var shared: LynkCoRuntime? = null

        fun shared(app: Context): LynkCoRuntime {
            shared?.let { return it }
            synchronized(this) {
                shared?.let { return it }
                val created = LynkCoRuntime(app.applicationContext)
                shared = created
                return created
            }
        }

        internal fun resetForTest() {
            synchronized(this) { shared = null }
        }
    }
}