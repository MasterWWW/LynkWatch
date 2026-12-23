package dev.lynkco.probe.domain.repository

import dev.lynkco.probe.domain.model.PhoneControlIntent
import dev.lynkco.probe.domain.usecase.PhoneControlRecord
import dev.lynkco.probe.domain.usecase.PhoneControlState
import dev.lynkco.probe.domain.usecase.PhoneGateOutcome

/** 手机车控仓库契约（第 6.5 节）。实现位于 data.repository.PhoneControlService。 */
interface PhoneControlRepository {
    val enabled: Boolean
    val readOnly: Boolean
    fun setContext(accountId: String?, vehicleKey: String?, sessionVersion: Long, authEpoch: Long)
    fun request(intent: PhoneControlIntent, accountId: String, vehicleKey: String, sessionVersion: Long, authEpoch: Long): PhoneGateOutcome
    suspend fun confirm(id: String, intent: PhoneControlIntent, accountId: String, vehicleKey: String, sessionVersion: Long, authEpoch: Long, vin: String): PhoneGateOutcome
    fun state(id: String): PhoneControlState?
    fun record(id: String): PhoneControlRecord?
}
