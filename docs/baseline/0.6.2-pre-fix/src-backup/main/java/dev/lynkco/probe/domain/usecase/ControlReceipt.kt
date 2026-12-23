package dev.lynkco.probe.domain.usecase

import org.json.JSONObject

enum class ReceiptPhase { PENDING, SUCCESS, FAILED, REJECTED_IN_USE, UNKNOWN }

data class ReceiptInterpretation(val phase: ReceiptPhase, val terminal: Boolean, val descriptionCode: String? = null)

/** 第 6.5.2 节：受理编号、轮询节奏与 operationResult 解释。纯函数，不发送。 */
object ControlReceipt {
    const val POLL_INTERVAL_MS = 4_000L
    const val MAX_POLLS = 20

    /** code=success 后先取 data.sessionId，缺失再取 data.requestId。都缺 → null（结果未知，禁止轮询）。 */
    fun acceptanceId(data: JSONObject?): String? {
        if (data == null) return null
        val sid = data.optString("sessionId").trim()
        if (sid.isNotEmpty()) return sid
        val rid = data.optString("requestId").trim()
        return rid.ifEmpty { null }
    }

    private fun str(v: Any?): String = when (v) {
        null -> ""
        is Number -> if (v.toDouble() == v.toLong().toDouble()) v.toLong().toString() else v.toString()
        else -> v.toString().trim()
    }

    fun interpret(operationResult: Any?, descriptionCode: Any? = null): ReceiptInterpretation {
        val op = str(operationResult)
        val dc = str(descriptionCode).ifEmpty { null }
        if (op.isEmpty() || op == "3") return ReceiptInterpretation(ReceiptPhase.PENDING, false, dc)
        if (op == "1") return ReceiptInterpretation(ReceiptPhase.SUCCESS, true, dc)
        if (op == "2") {
            return if (dc == "2422") ReceiptInterpretation(ReceiptPhase.REJECTED_IN_USE, true, dc)
            else ReceiptInterpretation(ReceiptPhase.FAILED, true, dc)
        }
        return ReceiptInterpretation(ReceiptPhase.UNKNOWN, true, dc)
    }

    /** 20 次为上限：调用前已查询次数 pollsDone；仍应继续 → true。 */
    fun shouldContinue(pollsDone: Int): Boolean = pollsDone < MAX_POLLS
}
