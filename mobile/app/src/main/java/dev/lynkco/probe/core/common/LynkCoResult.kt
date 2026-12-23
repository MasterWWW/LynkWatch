package dev.lynkco.probe.core.common


enum class LynkCoErrorKind { TIMEOUT, NETWORK, SERVICE, ACCOUNT, INPUT, CANCELLED, PROTOCOL, UNKNOWN }

/** 只带可公开展示的阶段、错误码、建议与请求编号，绝不携带原始报文。 */
data class LynkCoError(
    val stage: String,
    val kind: LynkCoErrorKind,
    val code: String? = null,
    val hint: String = "",
    val requestId: String = "",
)

sealed interface LynkCoResult<out T> {
    data class Ok<T>(val value: T) : LynkCoResult<T>
    data class Err(val error: LynkCoError) : LynkCoResult<Nothing>
}

data class LynkCoTokens(
    val token: String,
    val refreshToken: String,
    val expireAt: Long?,
    val refreshExpireAt: Long?,
)

data class LynkCoSecurityConfig(val captchaId: String, val apiServer: String)

data class LynkCoGeetest(
    val lotNumber: String,
    val captchaOutput: String,
    val passToken: String,
    val genTime: String,
    val scene: String = "mobileLoginSendsms",
)

interface LynkCoRefreshGateway {
    suspend fun refresh(refreshToken: String, deviceId: String): LynkCoResult<LynkCoTokens>
}

