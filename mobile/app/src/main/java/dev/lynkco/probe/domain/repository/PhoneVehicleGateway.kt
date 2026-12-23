package dev.lynkco.probe.domain.repository

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.PhoneVehicleListResult

/** 手机 GRIC 列表授权链路（第 6.1.1 节）：accessCode → JWT → favorite-vehicles。实现位于 data.remote.gric。 */
interface PhoneVehicleGateway {
    /** 按账号复用有效 GRIC JWT；无效时经 accessCode 换一次。 */
    suspend fun authorize(accountId: String, token: String, deviceId: String): LynkCoResult<String>
    /** 手机列表：VIN 严格解析，不请求 vehicleDetail、不依赖车辆绑定 AES。 */
    suspend fun listVehicles(jwt: String, deviceId: String): LynkCoResult<PhoneVehicleListResult>
    /** 授权失效/换号时清空对应账号缓存。 */
    fun clearAuth(accountId: String?)
}

