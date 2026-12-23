package dev.lynkco.probe.domain.model

/** 手机 GRIC 列表结果信封（第 6.1.1 节）。TemporaryError 用于可恢复的临时网络失败。 */
sealed interface PhoneVehicleListResult {
    data class Ok(val vehicles: List<LynkCoVehicle>, val invalidCount: Int = 0) : PhoneVehicleListResult
    data object Empty : PhoneVehicleListResult
    data object NoValidVehicles : PhoneVehicleListResult
    data class FormatError(val reason: String) : PhoneVehicleListResult
    data class PermissionDenied(val code: String) : PhoneVehicleListResult
    data class TemporaryError(val message: String) : PhoneVehicleListResult
}

