package dev.lynkco.probe.data.remote.gric
import dev.lynkco.probe.core.network.HttpRequest
import dev.lynkco.probe.data.remote.lynkco.LynkCoSign
import dev.lynkco.probe.core.network.HttpResponse
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.core.network.HttpTransport
import dev.lynkco.probe.domain.model.LynkCoVehicle
import dev.lynkco.probe.domain.model.PhoneVehicleListResult
import dev.lynkco.probe.domain.repository.PhoneVehicleGateway
import dev.lynkco.probe.core.common.LynkCoResult


import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 吉利 GRIC 网关的配置（gricSecret / lynkcoAppsecret / VIN AES key 均为本机输入，不写死）。 */
data class GricSecrets(
    val gricSecret: String = "",
    val appId: String = "GEELYCNCH001M0001",
    val appVersion: String = "4.2.6",
    val tenantId: String = "LYNKCO",
    val salesPlatform: String = "LYNKCO",
    val tspPlatform: String = "2",
    val vehicleBrand: String = "LYNKCO",
    val lynkcoAppsecret: String = "",
    val vehicleAesKey: String = "",
    val vehicleAesIv: String = "",
) {
    val complete: Boolean get() = gricSecret.isNotBlank() && lynkcoAppsecret.isNotBlank()
}

object VehicleIdentifier {
    /** X-VEHICLE-IDENTIFIER = Base64(AES-128-CBC-PKCS5(vin))，key/iv 为用户本机输入的 16 字节。 */
    fun encrypt(vin: String, key: String, iv: String): String? {
        if (key.length != 16 || iv.length != 16) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"), IvParameterSpec(iv.toByteArray(Charsets.UTF_8)))
            Base64.getEncoder().encodeToString(cipher.doFinal(vin.toByteArray(Charsets.UTF_8)))
        }.getOrNull()
    }

    fun series(seriesCode: String): String = Base64.getEncoder().encodeToString(seriesCode.toByteArray(Charsets.UTF_8))
}

/** P2 车辆数据网关。生产实现 [GricApi] 走真实 HTTP；测试用 Fake。 */
interface VehicleGateway {
    suspend fun getAccessCode(lynkcoToken: String): LynkCoResult<String>
    suspend fun getGricJwt(authCode: String, deviceId: String): LynkCoResult<String>
    suspend fun favoriteVehicles(gricJwt: String, deviceId: String): LynkCoResult<List<LynkCoVehicle>>
    suspend fun vehicleDetail(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<Boolean>
    suspend fun vehicleStatusLatest(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<String>
}

/**
 * 对照 LynkCoHelper/geely_gric.py：get_access_code、get_gric_jwt、favorite_vehicles、vehicle_detail、
 * vehicle_status_latest，以及 X-SIGNATURE v2.1 的 GRIC 请求头。签名算法见 [GricSignature]。
 *
 * B02：getAccessCode 第一步的原生签名必须用本机已保存的领克签名配置（[appSecrets]，即 LynkCoSecrets
 * 的 appKey/appSecret），缺配置明确提示并停止，绝不带空密钥发起请求。
 * B05：HTTP 2xx 不等于业务成功：按响应信封（success/code）判定；401/403 归为 ACCOUNT（授权失效），
 * 只读状态查询还会被 StatusResponder 禁止回显旧缓存。
 *
 * C02：favoriteVehicles 的 HTTP 正文里 data 直接是车辆数组（Python 的 {"status","data"} 是本地包装，
 * 不是线上正文）；不再读 data.data。
 * C03：vehicleDetail / vehicleStatusLatest 先核对车辆身份构建所需配置（VIN、16 字节 AES key/iv），
 * 缺失就停在该请求之前（0 次传输），提示具体缺项，不回显原始值。
 * C07：ensureAuth 按账号复用有效 GRIC 授权；换取次数带「窗口到期恢复」；临时故障按请求有限重试。
 *
 * 未联网校验：路径、头、返回结构照 Python 参考，在线结果一律待真机验证。
 */
class GricApi(
    private val secrets: () -> GricSecrets?,
    private val transport: HttpTransport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newRequestId: () -> String = { "G" + UUID.randomUUID().toString().take(6) },
    /** 已授权的领克应用签名配置来源（LynkCoRuntime.secrets 的同一份本机输入）。 */
    private val appSecrets: () -> LynkCoSecrets? = { null },
    /** P2-1：GRIC JWT 换取次数上限（每个恢复窗口）。 */
    private val jwtIssueBudget: Int = 6,
    /** C07：换取次数的恢复窗口（毫秒）；窗口到期计数归零，「稍后再试」真的能再试。 */
    private val jwtWindowMs: Long = 10 * 60_000L,
    /** C07：按账号缓存的 GRIC JWT 有效期（毫秒，默认 20 分钟；远短于真实 JWT 的约 7 天，保守复用）。 */
    private val authTtlMs: Long = 20 * 60_000L,
    /** C07：单个请求内对临时故障（NETWORK/TIMEOUT）的重试次数。 */
    private val retryTransient: Int = 1,
    /** 手机 GRIC 列表授权路径：允许空 appsecret 头；手表原路径保持缺项拦截。 */
    private val phoneListMode: Boolean = false,
) : VehicleGateway, PhoneVehicleGateway {
    // 真机反馈（BATCH-fix-05）：4.2.9 官方 App 的 vehicle-detail / status/latest 走 gric-g-api.geely.com；
    // gric-hf-api（Python 旧参考）对同一签名请求回 8040「不存在该vin码以及该uid绑定的车辆信息」。
    private val hfBase = "https://gric-g-api.geely.com"
    private val apiBase = "https://gric-api.geely.com"
    private val accessCodeUrl = "https://app-services.lynkco.com.cn/auth/oauth2/access-code"
    private val accessCodePath = "/auth/oauth2/access-code"
    private val getTokenPath = "/ms-midground-user/api/v1.0/user/auth/get/token"
    private val jwtIssued = AtomicInteger(0)
    private var jwtWindowStart = 0L

    private data class CachedJwt(val jwt: String, val expiresAt: Long)
    private val jwtByAccount = HashMap<String, CachedJwt>()
    private val issueCountByAccount = HashMap<String, Int>()
    private val issueWindowByAccount = HashMap<String, Long>()

    private fun message(stage: String, kind: LynkCoErrorKind, hint: String, code: String? = null) =
        LynkCoResult.Err(LynkCoError(stage, kind, code, hint, newRequestId()))

    /**
     * C09（真机反馈）：GRIC 网关校验 X-DEVICE-ID 至少 18 字符（否则 HTTP 400 · 00A02
     * "header property 'X-DEVICE-ID' validation failed: string too short, expected at least 18, got 16"）。
     * 本 App 的 deviceId 是 UUID 去横线取 16 位 → GRIC 头里补齐到 32 位再用（其它接口仍用原值）。
     */
    private fun gricDeviceId(deviceId: String): String = deviceId.padEnd(32, '0')

    private fun isTransient(kind: LynkCoErrorKind): Boolean =
        kind == LynkCoErrorKind.NETWORK || kind == LynkCoErrorKind.TIMEOUT

    private fun commonHeaders(jwt: String?, deviceId: String, s: GricSecrets, vehicle: LynkCoVehicle?): LinkedHashMap<String, String> {
        val h = linkedMapOf(
            "accept-language" to "zh_CN",
            "x-api-signature-nonce" to UUID.randomUUID().toString(),
            "x-api-signature-version" to "2.1",
            "x-app-id" to s.appId,
            "x-app-version" to s.appVersion,
            "x-device-brand" to "google",
            "x-device-id" to gricDeviceId(deviceId),
            "x-device-model" to "sdk_gphone64_arm64",
            "x-device-os-version" to "Android 13 (API 33)",
            "x-platform" to "Android",
            "x-sales-platform" to s.salesPlatform,
            "x-tenant-id" to s.tenantId,
            "x-timestamp" to clock().toString(),
            "x-tsp-platform" to s.tspPlatform,
            "x-vehicle-brand" to s.vehicleBrand,
        )
        if (!jwt.isNullOrEmpty()) h["authorization"] = jwt
        if (vehicle != null) {
            val identifier = VehicleIdentifier.encrypt(vehicle.vin, s.vehicleAesKey, s.vehicleAesIv)
            if (identifier != null) h["x-vehicle-identifier"] = identifier
            if (vehicle.seriesCode.isNotBlank()) h["x-vehicle-series"] = VehicleIdentifier.series(vehicle.seriesCode)
        }
        return h
    }

    /** C03：车辆身份（x-vehicle-identifier）构建所需配置；缺失/构建失败 → 具体缺项（不回显原始值）。 */
    private fun vehicleBindingError(stage: String, s: GricSecrets, vehicle: LynkCoVehicle): LynkCoResult.Err? {
        if (vehicle.vin.isBlank()) return message(stage, LynkCoErrorKind.INPUT, "缺少车辆 VIN，无法构建车辆身份（x-vehicle-identifier）")
        if (s.vehicleAesKey.length != 16 || s.vehicleAesIv.length != 16) {
            return message(stage, LynkCoErrorKind.INPUT, "缺少车辆身份配置：请先填写 16 字节的 vehicleAesKey 与 vehicleAesIv")
        }
        if (VehicleIdentifier.encrypt(vehicle.vin, s.vehicleAesKey, s.vehicleAesIv) == null) {
            return message(stage, LynkCoErrorKind.INPUT, "车辆身份构建失败：请核对 vehicleAesKey / vehicleAesIv（16 字节）")
        }
        return null
    }

    private suspend fun <T> guarded(stage: String, block: suspend () -> LynkCoResult<T>): LynkCoResult<T> = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (e: java.io.IOException) { message(stage, LynkCoErrorKind.NETWORK, "网络不可用，请检查网络后重试") }
    catch (e: Exception) { message(stage, LynkCoErrorKind.UNKNOWN, "请求异常，请稍后重试") }

    private fun signedHeaders(method: String, path: String, h: Map<String, String>, body: String, query: String, s: GricSecrets): LinkedHashMap<String, String> {
        val out = LinkedHashMap(h)
        out["x-signature"] = GricSignature.build(method, path, h, body, query, s.gricSecret)
        out["accept"] = "application/json"
        if (body.isNotEmpty()) out["content-type"] = "application/json"
        return out
    }

    /** B05：HTTP 层。401/403 就是授权被拒（ACCOUNT），其它非 2xx 是服务错误。 */
    private fun httpFailure(stage: String, res: HttpResponse): LynkCoResult.Err? = when {
        res.status == 401 || res.status == 403 -> message(stage, LynkCoErrorKind.ACCOUNT, "登录或车辆授权已失效，请重新登录", res.status.toString())
        res.status !in 200..299 -> message(stage, LynkCoErrorKind.SERVICE, "服务返回异常，请稍后重试", res.status.toString())
        else -> null
    }

    /** B05：业务信封。success=false 或 code 非成功值都是失败，即使 HTTP 200。 */
    private fun envelopeFailure(stage: String, res: HttpResponse): LynkCoResult.Err? {
        val json = runCatching { JSONObject(res.body) }.getOrNull()
            ?: return message(stage, LynkCoErrorKind.PROTOCOL, "响应格式异常，请稍后重试")
        if (json.has("success") && !json.optBoolean("success", true)) {
            val c = json.optString("code")
            val kind = if (c == "401" || c == "403") LynkCoErrorKind.ACCOUNT else LynkCoErrorKind.SERVICE
            return message(stage, kind, "业务失败", c.takeIf { it.isNotBlank() })
        }
        val code = json.opt("code")
        if (code != null && code != JSONObject.NULL) {
            val c = code.toString()
            if (c !in setOf("0", "200", "success", "SUCCESS")) {
                val kind = if (c == "401" || c == "403") LynkCoErrorKind.ACCOUNT else LynkCoErrorKind.SERVICE
                return message(stage, kind, "业务失败", c)
            }
        }
        return null
    }

    override suspend fun getAccessCode(lynkcoToken: String): LynkCoResult<String> = guarded("车辆授权") {
        val s = secrets() ?: return@guarded message("车辆授权", LynkCoErrorKind.INPUT, "请先填写 GRIC 配置")
        if (!phoneListMode && s.lynkcoAppsecret.isBlank()) return@guarded message("车辆授权", LynkCoErrorKind.INPUT, "请先填写 lynkcoAppsecret")
        // B02：原生 x-ca-* 签名用本机已保存的领克签名配置（LynkCoSecrets.appKey/appSecret）。
        // 配了就按 Python 口径签名；未配（如仅配置 lynkcoAppsecret）时不再用空密钥构造签名头，
        // 只发已配置的 appsecret/token 头发起第一步（是否被服务端接受待真机，见 BATCH-fix-01）。
        val app = appSecrets()
        val appKey = app?.appKey?.takeIf { it.isNotBlank() }
        val appSecret = app?.appSecret?.takeIf { it.isNotBlank() }
        // 第 1 步：领克登录态（bearer token）→ 一次性 accessCode。按 Python 的 query 与 appsecret/token 头。
        val query = "scope=openid&state=vehiclenet"
        val token = if (lynkcoToken.startsWith("bearer")) lynkcoToken else "bearer$lynkcoToken"
        val h = linkedMapOf(
            "appsecret" to s.lynkcoAppsecret,
            "token" to token,
            "ca_version" to "1",
            "appVersionCode" to LynkCoSign.APP_VERSION,
            "appVersionName" to LynkCoSign.APP_BUILD,
        )
        val native: Map<String, String> = if (appKey != null && appSecret != null) {
            LynkCoSign.nativeAccessCodeHeaders(
                appKey = appKey, appSecret = appSecret, method = "GET", path = accessCodePath,
                query = mapOf("scope" to "openid", "state" to "vehiclenet"),
                accept = "application/json; charset=utf-8",
                contentType = "application/x-www-form-urlencoded; charset=utf-8",
                stamp = LynkCoSign.stamp(clock),
            )
        } else emptyMap()
        val out = linkedMapOf<String, String>()
        out.putAll(native); out.putAll(h); out.putAll(LynkCoSign.nativeAppHeaders(token = token))
        val res = transport.execute(HttpRequest("GET", accessCodeUrl + "?" + query, out, null))
        httpFailure("车辆授权", res)?.let { return@guarded it }
        envelopeFailure("车辆授权", res)?.let { return@guarded it }
        val json = runCatching { JSONObject(res.body) }.getOrNull()
        val code = json?.optJSONObject("data")?.optString("accessCode") ?: ""
        if (code.isBlank()) message("车辆授权", LynkCoErrorKind.SERVICE, "accessCode 获取失败")
        else LynkCoResult.Ok(code)
    }

    override suspend fun getGricJwt(authCode: String, deviceId: String): LynkCoResult<String> = guarded("车辆授权") {
        val now = clock()
        if (jwtIssued.get() >= jwtIssueBudget) {
            // C07：窗口到期 → 计数归零，可再试（明确可恢复条件）。
            if (now - jwtWindowStart >= jwtWindowMs) {
                jwtIssued.set(0)
                jwtWindowStart = now
            } else {
                val leftMs = jwtWindowMs - (now - jwtWindowStart)
                val mins = ((leftMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                return@guarded message("车辆授权", LynkCoErrorKind.SERVICE, "GRIC 授权换取次数已达上限，约 " + mins + " 分钟后可重试")
            }
        }
        if (jwtIssued.get() == 0) jwtWindowStart = now
        jwtIssued.incrementAndGet()
        fetchGricJwt(authCode, deviceId)
    }

    /** 实际换 GRIC JWT 的 HTTP 步骤（不计数）；getGricJwt（全局预算）与 ensureAuth（分账号预算）共用。 */
    private suspend fun fetchGricJwt(authCode: String, deviceId: String): LynkCoResult<String> {
        val s = secrets() ?: return message("车辆授权", LynkCoErrorKind.INPUT, "请先填写 GRIC 配置")
        val body = "{\"authCode\":" + JSONObject.quote(authCode) + ",\"identityType\":\"1\"}"
        val h = commonHeaders(null, deviceId, s, null)
        val signed = signedHeaders("POST", getTokenPath, h, body, "", s)
        val res = transport.execute(HttpRequest("POST", apiBase + getTokenPath, signed, body.toByteArray(Charsets.UTF_8)))
        httpFailure("车辆授权", res)?.let { return it }
        envelopeFailure("车辆授权", res)?.let { return it }
        val json = runCatching { JSONObject(res.body) }.getOrNull()
        val data = json?.optJSONObject("data")
        val jwt = data?.optString("token")?.takeIf { it.isNotBlank() }
            ?: data?.optString("accessToken")?.takeIf { it.isNotBlank() }
            ?: data?.optString("access_token")?.takeIf { it.isNotBlank() }
        return if (jwt == null) message("车辆授权", LynkCoErrorKind.SERVICE, "GRIC JWT 换取失败")
        else LynkCoResult.Ok(jwt)
    }

    /**
     * C07：分账号复用有效 GRIC 授权（accessCode → GRIC JWT 只换一次，之后同账号直接复用）。
     * - 该账号有未过期 JWT → 直接 Ok（不再消耗换取次数）。
     * - 否则换一次；遇到临时故障（NETWORK/TIMEOUT）按请求最多重试 [retryTransient] 次。
     * - 换号 → 按账号各自缓存；ACCOUNT 拒绝 → [clearAuth] 清掉该账号缓存，下次重新授权。
     */
    suspend fun ensureAuth(accountId: String, lynkcoToken: String, deviceId: String): LynkCoResult<String> {
        synchronized(this) {
            jwtByAccount[accountId]?.let { if (clock() < it.expiresAt) return LynkCoResult.Ok(it.jwt) }
        }
        // C07：换取次数按账号计（分账号窗口；成功才计次 → 失败不消耗预算）。窗口到期自动归零、可再试。
        synchronized(this) {
            var count = issueCountByAccount[accountId] ?: 0
            val win = issueWindowByAccount[accountId] ?: 0L
            if (count >= jwtIssueBudget) {
                if (clock() - win >= jwtWindowMs) {
                    count = 0; issueCountByAccount[accountId] = 0; issueWindowByAccount[accountId] = clock()
                } else {
                    val mins = ((jwtWindowMs - (clock() - win) + 59_999L) / 60_000L).coerceAtLeast(1L)
                    return message("车辆授权", LynkCoErrorKind.SERVICE, "GRIC 授权换取次数已达上限，约 " + mins + " 分钟后可重试")
                }
            }
        }
        var last: LynkCoResult<String>? = null
        for (attempt in 0..retryTransient) {
            val ac = getAccessCode(lynkcoToken)
            if (ac is LynkCoResult.Err) {
                last = ac
                if (!isTransient(ac.error.kind)) return ac
                continue
            }
            val jwt = guarded("车辆授权") { fetchGricJwt((ac as LynkCoResult.Ok).value, deviceId) }
            if (jwt is LynkCoResult.Ok) {
                synchronized(this) {
                    jwtByAccount[accountId] = CachedJwt((jwt as LynkCoResult.Ok).value, clock() + authTtlMs)
                    if ((issueCountByAccount[accountId] ?: 0) == 0) issueWindowByAccount[accountId] = clock()
                    issueCountByAccount[accountId] = (issueCountByAccount[accountId] ?: 0) + 1
                }
                return jwt
            }
            last = jwt
            if (!isTransient((jwt as LynkCoResult.Err).error.kind)) return jwt
        }
        return last ?: message("车辆授权", LynkCoErrorKind.UNKNOWN, "车辆授权失败")
    }

    /** C07：清掉某账号（或全部）缓存的授权。换号 / ACCOUNT 拒绝时调用。 */
    override fun clearAuth(accountId: String?) {
        synchronized(this) { if (accountId == null) jwtByAccount.clear() else jwtByAccount.remove(accountId) }
    }

    override suspend fun favoriteVehicles(gricJwt: String, deviceId: String): LynkCoResult<List<LynkCoVehicle>> = guarded("车辆列表") {
        val s = secrets() ?: return@guarded message("车辆列表", LynkCoErrorKind.INPUT, "请先填写 GRIC 配置")
        val path = "/ms-vehicle-core/api/v1.0/vehicle/favorite-vehicles"
        val signed = signedHeaders("GET", path, commonHeaders(gricJwt, deviceId, s, null), "", "", s)
        val res = transport.execute(HttpRequest("GET", apiBase + path, signed, null))
        httpFailure("车辆列表", res)?.let { return@guarded it }
        envelopeFailure("车辆列表", res)?.let { return@guarded it }
        val json = runCatching { JSONObject(res.body) }.getOrNull()
            ?: return@guarded message("车辆列表", LynkCoErrorKind.PROTOCOL, "车辆列表响应格式异常")
        // C02：HTTP 正文里 data 直接是数组（Python 的 {status, data} 是本地包装，不是线上正文）。
        // 不接受 data.data 双层（那是把本地包装当成正文的证据，见 P2-vehicle-fields.md）。
        val arr = json.optJSONArray("data")
            ?: return@guarded message("车辆列表", LynkCoErrorKind.PROTOCOL, "车辆列表响应缺少 data 数组")
        val list = ArrayList<LynkCoVehicle>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val vin = o.optString("vin").trim()
            if (vin.isBlank()) continue
            list += LynkCoVehicle(
                vin = vin,
                seriesCode = o.optString("seriesCode").trim(),
                plateNo = o.optString("plateNo").takeIf { it.isNotBlank() },
                modelName = o.optString("modelName").takeIf { it.isNotBlank() },
                isDefault = o.optBoolean("defaultCarFlag", false),
            )
        }
        LynkCoResult.Ok(list)
    }

    // ---- PhoneVehicleGateway（手机列表链路） ----
    override suspend fun authorize(accountId: String, token: String, deviceId: String): LynkCoResult<String> =
        ensureAuth(accountId, token, deviceId)

    override suspend fun listVehicles(jwt: String, deviceId: String): LynkCoResult<PhoneVehicleListResult> =
        phoneFavoriteVehicles(jwt, deviceId)

    /** 手机 GRIC 列表（6.1.1）：与手表共用签名，采用手机授权路径并把 VIN 严格解析（大写/17 位/去重）。 */
    suspend fun phoneFavoriteVehicles(gricJwt: String, deviceId: String): LynkCoResult<PhoneVehicleListResult> = guarded("车辆列表") {
        val s = secrets() ?: return@guarded message("车辆列表", LynkCoErrorKind.INPUT, "请先填写 GRIC 配置")
        val path = "/ms-vehicle-core/api/v1.0/vehicle/favorite-vehicles"
        val signed = signedHeaders("GET", path, commonHeaders(gricJwt, deviceId, s, null), "", "", s)
        val res = transport.execute(HttpRequest("GET", apiBase + path, signed, null))
        httpFailure("车辆列表", res)?.let { return@guarded it }
        envelopeFailure("车辆列表", res)?.let { return@guarded it }
        val json = runCatching { JSONObject(res.body) }.getOrNull() ?: return@guarded message("车辆列表", LynkCoErrorKind.PROTOCOL, "车辆列表响应格式异常")
        LynkCoResult.Ok(PhoneVehicleListParser.parse(json))
    }

    override suspend fun vehicleDetail(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<Boolean> = guarded("车辆详情") {
        val s = secrets() ?: return@guarded message("车辆详情", LynkCoErrorKind.INPUT, "请先填写 GRIC 配置")
        // C03：车辆身份构建失败/缺配置 → 停止在传输之前，提示具体缺项。
        vehicleBindingError("车辆详情", s, vehicle)?.let { return@guarded it }
        val path = "/ms-vehicle-account/api/v1.0/vehicle-detail"
        val signed = signedHeaders("GET", path, commonHeaders(gricJwt, deviceId, s, vehicle), "", "os=1", s)
        val res = transport.execute(HttpRequest("GET", hfBase + path + "?os=1", signed, null))
        httpFailure("车辆详情", res)?.let { return@guarded it }
        envelopeFailure("车辆详情", res)?.let { return@guarded it }
        LynkCoResult.Ok(true)
    }

    override suspend fun vehicleStatusLatest(gricJwt: String, vehicle: LynkCoVehicle, deviceId: String): LynkCoResult<String> = guarded("车辆状态") {
        val s = secrets() ?: return@guarded message("车辆状态", LynkCoErrorKind.INPUT, "请先填写 GRIC 配置")
        // C03：车辆身份构建失败/缺配置 → 停止在传输之前，提示具体缺项。
        vehicleBindingError("车辆状态", s, vehicle)?.let { return@guarded it }
        val path = "/ms-vehicle-status/api/v2.0/vehicle/status/latest"
        val signed = signedHeaders("GET", path, commonHeaders(gricJwt, deviceId, s, vehicle), "", "", s)
        val res = transport.execute(HttpRequest("GET", hfBase + path, signed, null))
        httpFailure("车辆状态", res)?.let { return@guarded it }
        envelopeFailure("车辆状态", res)?.let { return@guarded it }
        LynkCoResult.Ok(res.body)
    }
}