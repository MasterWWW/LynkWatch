package dev.lynkco.probe.feature.auth

import dev.lynkco.probe.app.di.LynkCoRuntime
import dev.lynkco.probe.core.common.LynkCoError
import dev.lynkco.probe.core.common.LynkCoGeetest
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.data.remote.lynkco.LynkCoSecrets
import dev.lynkco.probe.data.repository.LynkCoCredentials
import dev.lynkco.probe.data.repository.LynkCoSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

data class LynkCoLoginUiState(
    val phone: String = "",
    val code: String = "",
    val message: String = "输入手机号，完成滑块并获取短信验证码。",
    val error: LynkCoError? = null,
    val busy: Boolean = false,
    val countdown: Int = 0,
    val pageHtml: String? = null,
    val pageRound: Long? = null,
    val sessionState: LynkCoSessionState = LynkCoSessionState.LoggedOut,
    val deviceId: String = newLynkCoDeviceId(),
    val showSecrets: Boolean = false,
    val appKey: String = "",
    val appSecret: String = "",
    val appCode: String = "",
    val loginAppCode: String = "",
    val secretMessage: String = "四个字段只保存在本机（Android Keystore 加密）。",
)

/**
 * 登录页 ViewModel：页面不再直接访问 LynkCoApi / 会话 / 存储。
 * 极验轮次守卫（F5/R4）与计数都在 VM 内；页面只渲染与回传事件。
 */
class LynkCoLoginViewModel(private val runtime: LynkCoRuntime) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val verifyGuard = LynkCoVerifyGuard()
    private val _state = MutableStateFlow(
        LynkCoLoginUiState(
            showSecrets = runtime.secrets?.complete != true,
            appKey = runtime.secrets?.appKey ?: "",
            appSecret = runtime.secrets?.appSecret ?: "",
            appCode = runtime.secrets?.appCode ?: "",
            loginAppCode = runtime.secrets?.loginAppCode ?: "",
        ),
    )
    val state: StateFlow<LynkCoLoginUiState> = _state

    fun close() { scope.cancel(); verifyGuard.cancel() }

    private fun update(f: (LynkCoLoginUiState) -> LynkCoLoginUiState) { _state.value = f(_state.value) }

    fun start() {
        scope.launch {
            val st = runtime.session.restore()
            update { it.copy(sessionState = st, deviceId = runtime.session.deviceId() ?: newLynkCoDeviceId()) }
        }
    }

    private fun showError(e: LynkCoError) {
        update { it.copy(error = e, message = e.stage + "失败 · " + lynkCoKindLabel(e.kind)) }
    }

    fun setPhone(v: String) = update { it.copy(phone = v.filter(Char::isDigit).take(11)) }
    fun setCode(v: String) = update { it.copy(code = v.filter(Char::isDigit).take(8)) }
    fun setAppKey(v: String) = update { it.copy(appKey = v.trim()) }
    fun setAppSecret(v: String) = update { it.copy(appSecret = v.trim()) }
    fun setAppCode(v: String) = update { it.copy(appCode = v.trim()) }
    fun setLoginAppCode(v: String) = update { it.copy(loginAppCode = v.trim()) }
    fun toggleShowSecrets() = update { it.copy(showSecrets = !it.showSecrets) }

    private fun startCountdown() {
        update { it.copy(countdown = 60) }
        scope.launch {
            while (_state.value.countdown > 0) {
                delay(1000)
                update { it.copy(countdown = (it.countdown - 1).coerceAtLeast(0)) }
            }
        }
    }

    fun startVerify() {
        val st = _state.value
        if (st.busy || st.countdown > 0) return
        val phoneForRound = st.phone.trim()
        if (!Regex("1\\d{10}").matches(phoneForRound)) { update { it.copy(message = "请输入 11 位手机号") }; return }
        if (runtime.secrets?.complete != true) { update { it.copy(showSecrets = true, message = "请先填写并保存签名配置") }; return }
        update { it.copy(busy = true, error = null, message = "正在获取滑块配置…") }
        val round = verifyGuard.begin(phoneForRound)
        scope.launch {
            when (val r = runtime.api.getSecurityConfig(_state.value.deviceId)) {
                is LynkCoResult.Ok -> {
                    if (verifyGuard.current()?.id != round.id) return@launch
                    update { it.copy(pageHtml = geetestHtml(r.value, "mobileLoginSendsms"), pageRound = round.id, message = "请完成滑块验证", busy = false) }
                }
                is LynkCoResult.Err -> {
                    if (verifyGuard.current()?.id != round.id) return@launch
                    verifyGuard.cancel()
                    update { it.copy(pageRound = null, pageHtml = null) }
                    showError(r.error)
                    update { it.copy(busy = false) }
                }
            }
        }
    }

    fun cancelVerifyFrom(sourceRound: Long) {
        if (verifyGuard.cancelFrom(sourceRound)) {
            update { it.copy(pageRound = null, pageHtml = null, busy = false, message = "已取消滑块验证，可重新获取验证码") }
        }
    }

    fun onGeetestClosed(sourceRound: Long) = cancelVerifyFrom(sourceRound)

    fun onGeetestFailed(sourceRound: Long) {
        if (verifyGuard.cancelFrom(sourceRound)) {
            update { it.copy(pageRound = null, pageHtml = null, busy = false, message = "极验 SDK 加载失败，请检查网络后重试") }
        }
    }

    fun onGeetestPayload(sourceRound: Long, payload: String) {
        val round = verifyGuard.consumeFrom(sourceRound) ?: return
        update { it.copy(pageRound = null, pageHtml = null) }
        val o = runCatching { JSONObject(payload) }.getOrNull()
        val g = o?.let {
            LynkCoGeetest(
                lotNumber = it.optString("lotNumber"),
                captchaOutput = it.optString("captchaOutput"),
                passToken = it.optString("passToken"),
                genTime = it.optString("genTime"),
                scene = it.optString("scene").ifBlank { "mobileLoginSendsms" },
            )
        }
        if (g == null || g.lotNumber.isBlank() || g.captchaOutput.isBlank() || g.passToken.isBlank() || g.genTime.isBlank()) {
            update { it.copy(message = "滑块结果无效，请重试", busy = false) }
            return
        }
        update { it.copy(busy = true, message = "正在校验滑块…") }
        scope.launch {
            val deviceId = _state.value.deviceId
            when (val v = runtime.api.validateGeetest(deviceId, g)) {
                is LynkCoResult.Ok -> {
                    update { it.copy(message = "正在发送验证码…") }
                    when (val s = runtime.api.sendLoginSms(deviceId, round.phone, v.value)) {
                        is LynkCoResult.Ok -> { startCountdown(); update { it.copy(message = "验证码已发送，60 秒内有效", busy = false) } }
                        is LynkCoResult.Err -> { showError(s.error); update { it.copy(busy = false) } }
                    }
                }
                is LynkCoResult.Err -> { showError(v.error); update { it.copy(busy = false) } }
            }
        }
    }

    fun submitLogin() {
        val st = _state.value
        if (st.busy || st.sessionState is LynkCoSessionState.LoggedIn) return
        if (!Regex("\\d{4,8}").matches(st.code.trim())) { update { it.copy(message = "请输入 4-8 位短信验证码") }; return }
        update { it.copy(busy = true, error = null, message = "正在登录…") }
        scope.launch {
            val deviceId = _state.value.deviceId
            val phone = _state.value.phone.trim()
            val code = _state.value.code.trim()
            val login = runtime.api.loginByMobileCode(deviceId, phone, code)
            when (login) {
                is LynkCoResult.Err -> { showError(login.error); update { it.copy(busy = false) } }
                is LynkCoResult.Ok -> {
                    update { it.copy(message = "正在读取账号信息…") }
                    when (val user = runtime.api.getUserInfo(deviceId, login.value.token)) {
                        is LynkCoResult.Err -> { showError(user.error); update { it.copy(busy = false) } }
                        is LynkCoResult.Ok -> {
                            runtime.session.signIn(
                                LynkCoCredentials(
                                    accountId = user.value,
                                    deviceId = deviceId,
                                    token = login.value.token,
                                    refreshToken = login.value.refreshToken,
                                    tokenExpireAt = login.value.expireAt ?: 0L,
                                    refreshExpireAt = login.value.refreshExpireAt ?: 0L,
                                ),
                            )
                            val st2 = runtime.session.state
                            if (st2 is LynkCoSessionState.LoggedIn) {
                                update { it.copy(sessionState = st2, message = "已登录 · 账号 " + user.value, countdown = 0, code = "", busy = false) }
                            } else {
                                val why = (st2 as? LynkCoSessionState.Unavailable)?.reason ?: "未知"
                                update { it.copy(sessionState = st2, message = "登录结果未保存 · " + why + "，请重试", busy = false) }
                            }
                        }
                    }
                }
            }
        }
    }

    fun doLogout() {
        scope.launch {
            runtime.session.signOut()
            val st = runtime.session.state
            update {
                it.copy(
                    sessionState = st,
                    deviceId = runtime.session.deviceId() ?: newLynkCoDeviceId(),
                    countdown = 0,
                    error = null,
                    message = when (st) {
                        is LynkCoSessionState.Unavailable -> "退出未完成 · " + st.reason + "，请重试退出清理"
                        else -> "已退出登录，账号缓存与待处理请求已清理"
                    },
                )
            }
        }
    }

    fun checkSession() {
        val st = _state.value
        if (st.busy) return
        update { it.copy(busy = true) }
        scope.launch {
            val dev = runtime.session.deviceId() ?: _state.value.deviceId
            when (val r = runtime.session.authorized { tok -> runtime.api.getUserInfo(dev, tok) }) {
                is LynkCoResult.Ok -> update { it.copy(message = "会话有效 · 账号 " + r.value) }
                is LynkCoResult.Err -> showError(r.error)
            }
            update { it.copy(sessionState = runtime.session.state, busy = false) }
        }
    }

    fun saveSecrets() {
        val st = _state.value
        val candidate = LynkCoSecrets(st.appKey.trim(), st.appSecret.trim(), st.appCode.trim(), st.loginAppCode.trim())
        if (!candidate.complete) {
            update { it.copy(secretMessage = "四项都要填写") }
            return
        }
        val saved = runCatching { runtime.saveSecrets(candidate) }
        if (saved.isSuccess) {
            update { it.copy(showSecrets = false, message = "签名配置已保存（本机加密）") }
        } else {
            update { it.copy(secretMessage = "保存失败 · " + (saved.exceptionOrNull()?.javaClass?.simpleName ?: "未知")) }
        }
    }
}
