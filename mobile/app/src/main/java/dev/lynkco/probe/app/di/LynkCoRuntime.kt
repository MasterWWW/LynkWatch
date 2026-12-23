package dev.lynkco.probe.app.di
import dev.lynkco.probe.data.watch.Bridge
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.core.config.AppConfigResolver
import dev.lynkco.probe.core.config.ConfigGroup
import dev.lynkco.probe.core.config.ConfigResolution
import dev.lynkco.probe.core.security.KeyStoreBox
import dev.lynkco.probe.data.watch.StatusResponder
import dev.lynkco.probe.data.local.AndroidLynkCoSessionStore
import dev.lynkco.probe.data.repository.LynkCoSession
import dev.lynkco.probe.data.remote.gric.GricApi
import dev.lynkco.probe.data.remote.gric.GricSecrets
import dev.lynkco.probe.data.local.AndroidGricSecretStore
import dev.lynkco.probe.data.local.PhoneGricSecretStore
import dev.lynkco.probe.data.local.UspSecretStore
import dev.lynkco.probe.data.local.VehicleKeyStore
import dev.lynkco.probe.data.repository.VehicleSession
import dev.lynkco.probe.data.repository.PhoneStatusCache
import dev.lynkco.probe.data.repository.PhoneVehicleSession
import dev.lynkco.probe.data.repository.PhoneVehicleRepositoryImpl
import dev.lynkco.probe.data.repository.PhoneStatusRepositoryImpl
import dev.lynkco.probe.data.repository.TripCache
import dev.lynkco.probe.data.repository.TripRepositoryImpl
import dev.lynkco.probe.data.repository.PhoneControlService
import dev.lynkco.probe.data.local.ControlLedgerStore
import dev.lynkco.probe.data.local.ScheduleStore
import dev.lynkco.probe.data.local.SettingsStore
import dev.lynkco.probe.core.logging.LogStore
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
import dev.lynkco.probe.domain.usecase.PhoneControlGate
import android.content.Context

/**
 * 应用级运行时组装（唯一单例）：进程共享同一会话/网关/仓库/账本。
 * 页面与 ViewModel 只通过这里暴露的领域仓库/服务访问业务，不直接碰网络、密钥或持久化。
 */
class LynkCoRuntime private constructor(app: Context) {
    private val appContext = app.applicationContext
    private val secretStore = AndroidLynkCoSecretStore(appContext)

    @Volatile
    var secrets: LynkCoSecrets? = runCatching { secretStore.load() }.getOrNull()

    val api = LynkCoApi(secrets = { secrets }, transport = UrlConnectionTransport())

    /** 手机业务新网关：任务接口（签到/分享/积分）。 */
    val taskApi = LynkCoTaskApi(secrets = { secrets }, transport = UrlConnectionTransport())

    // ---- USP 配置与网关（本机加密存储；缺失/损坏时 USP 明确不可用） ----
    private val uspStore = UspSecretStore(appContext)
    @Volatile
    var uspConfig: UspConfig? = uspStore.load()
    val uspApi = UspApi(config = { uspConfig }, transport = UrlConnectionTransport())
    fun saveUspConfig(value: UspConfig) { uspStore.save(value); uspConfig = value }
    fun clearUspConfig() { uspStore.clear(); uspConfig = null }

    // ---- 手机选车（与手表完全分离；vehicleKey 按账号加密保存） ----
    private val vehicleKeyStore = VehicleKeyStore(appContext)
    val phoneVehicles = PhoneVehicleSession(
        persistVehicleKey = { acc, key -> vehicleKeyStore.put(acc, key) },
        loadVehicleKey = { acc -> vehicleKeyStore.get(acc) },
        clearVehicleKey = { acc -> vehicleKeyStore.remove(acc) },
    )
    val phoneStatusCache = PhoneStatusCache()
    private val tripCache = TripCache()

    /** 个性化设置与运行日志（私有目录，脱敏导出）。 */
    val settingsStore = SettingsStore(appContext)
    val logStore = LogStore(java.io.File(appContext.filesDir, "logs"))

    // ---- 计划：加密持久化 + 唯一 WorkManager 任务 ----
    private val scheduleStore = ScheduleStore(appContext)
    val scheduleRepository = ScheduleRepository(load = { scheduleStore.loadRaw() }, save = { scheduleStore.saveRaw(it) })
    val scheduleRunLog = ScheduleRunLog(scheduleStore)

    // ---- 手表：P2 选车与状态缓存（仅内存），GRIC 只读 ----
    val vehicles = VehicleSession()

    private val gricStore = AndroidGricSecretStore(appContext)
    @Volatile
    var gricSecrets: GricSecrets? = runCatching { gricStore.load() }.getOrNull()

    fun saveGricSecrets(value: GricSecrets) { gricStore.save(value); gricSecrets = value }

    /** 手机 GRIC 配置：独立于手表 GRIC 配置（手表缺项不阻塞手机列表）。 */
    private val phoneGricStore = PhoneGricSecretStore(appContext)
    @Volatile
    var phoneGricSecrets: GricSecrets? = phoneGricStore.load()

    fun savePhoneGricSecrets(value: GricSecrets) { phoneGricStore.save(value); phoneGricSecrets = value }

    @Volatile
    var gricJwt: String? = null

    val gricApi = GricApi(
        secrets = { gricSecrets },
        transport = UrlConnectionTransport(),
        appSecrets = { secrets },
    )

    /** 手机 GRIC 列表授权（phoneListMode：允许空 appsecret 头）。与手表 gricApi 分开实例与配置。 */
    val phoneGricApi = GricApi(
        secrets = { phoneGricSecrets },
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
                phoneStatusCache.clearAll()
                tripCache.clear()
                gricJwt = null
                gricApi.clearAuth(null)
                phoneGricApi.clearAuth(null)
                scheduleStore.clear()
                controlLedgerStore.clear()
                controlGate.emergencyDisable()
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

    /** 车控安全服务：默认 CONTROL_DISABLED；Worker 与页面都经它，无任意写入口。重启恢复账本。 */
    val controlGate = PhoneControlGate()
    private val controlLedgerStore = ControlLedgerStore(appContext)
    val controlService = PhoneControlService(
        gate = controlGate,
        channel = uspApi.controlChannel,
        tokenForRequest = { session.tokenForRequest() },
        deviceId = { session.deviceId() },
        persist = { controlLedgerStore.save(it) },
        load = { controlLedgerStore.load() },
    )

    /** 领域仓库（页面/ViewModel 只依赖这些契约）。 */
    val phoneVehicleRepository: dev.lynkco.probe.domain.repository.PhoneVehicleRepository = PhoneVehicleRepositoryImpl(
        gateway = phoneGricApi,
        session = phoneVehicles,
        accountId = { session.accountId() },
        tokenForRequest = { session.tokenForRequest() },
        deviceId = { session.deviceId() },
    )
    val phoneStatusRepository: dev.lynkco.probe.domain.repository.PhoneStatusRepository = PhoneStatusRepositoryImpl(
        gateway = uspApi,
        cache = phoneStatusCache,
        vehicleSession = phoneVehicles,
        accountId = { session.accountId() },
        sessionVersion = { session.generation() },
        tokenForRequest = { session.tokenForRequest() },
        deviceId = { session.deviceId() },
    )
    val tripRepository: dev.lynkco.probe.domain.repository.TripRepository = TripRepositoryImpl(
        gateway = uspApi,
        cache = tripCache,
        vehicleSession = phoneVehicles,
        accountId = { session.accountId() },
        sessionVersion = { session.generation() },
        tokenForRequest = { session.tokenForRequest() },
        deviceId = { session.deviceId() },
    )

    private val watchInvalidator: (String) -> Unit = { reason ->
        runCatching { Bridge.notifyWatchInvalidate(reason) }
    }

    init {
        vehicles.invalidateListener = watchInvalidator
        // 手机切车/换号/撤权：清关联缓存、停用旧车预约、取消待确认车控、失效手表授权上下文。
        phoneVehicles.changeListener = { reason ->
            val acc = session.accountId()
            if (acc != null) { phoneStatusCache.clearAccount(acc); tripCache.clearAccount(acc) }
            val cur = phoneVehicles.selectedKey()
            controlGate.setContext(acc, cur)
            val s = scheduleRepository.loadSettings()
            if (s != null && cur != null) {
                val next = s.copy(acSchedules = s.acSchedules.map { if (it.vehicleKey != cur) it.copy(enabled = false) else it })
                if (next.acSchedules != s.acSchedules) scheduleRepository.saveSettings(next)
            }
            if (reason != "account") runCatching { Bridge.notifyWatchInvalidate(reason) }
        }
    }

    /** 配置就绪状态（设置页展示，不回显保密值）。 */
    fun configResolution(group: ConfigGroup): ConfigResolution {
        val local: Map<String, String> = when (group) {
            ConfigGroup.LYNKCO -> secrets?.let { mapOf("nativeAppKey" to it.appKey, "nativeAppSecret" to it.appSecret, "nativeAppCode" to it.appCode, "loginAppCode" to it.loginAppCode) } ?: emptyMap()
            ConfigGroup.USP -> uspConfig?.let { mapOf("getAccessKeyIDNew" to it.appKey, "getAccessKeySecretNew" to it.appSecret, "getAppCodeNew" to it.appCode, "getXCaStageNew" to it.stage, "getApiBaseUrlNew" to it.baseUrl) } ?: emptyMap()
            ConfigGroup.GRIC -> gricSecrets?.let { mapOf("secret" to it.gricSecret, "appId" to it.appId, "appVersion" to it.appVersion, "tenantId" to it.tenantId, "salesPlatform" to it.salesPlatform, "tspPlatform" to it.tspPlatform) } ?: emptyMap()
            ConfigGroup.WATCH -> mapOf("sdkKey" to (KeyStoreBox.load(appContext) ?: ""))
        }
        return AppConfigResolver(bundled = emptyMap(), local = local).resolve(group)
    }

    /** B04：把状态应答器挂到应用级 SDK 接收器（进程内一次）。 */
    fun installBridge() {
        Bridge.statusHandler = { raw -> statusResponder.handleReply(raw) }
        Bridge.statusValidator = { reply -> statusResponder.stillValid(reply) }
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

    /** 登录成功后自动取车 / 恢复会话后按需刷新。 */
    suspend fun ensurePhoneVehicleSelection(): dev.lynkco.probe.domain.repository.PhoneVehicleRefreshResult {
        if (session.accountId() == null) return dev.lynkco.probe.domain.repository.PhoneVehicleRefreshResult.Failed("LOGIN_REQUIRED", "请先登录")
        return phoneVehicleRepository.refresh()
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