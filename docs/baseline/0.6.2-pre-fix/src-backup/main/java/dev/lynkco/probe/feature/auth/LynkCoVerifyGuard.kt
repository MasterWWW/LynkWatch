package dev.lynkco.probe.feature.auth


/**
 * 滑块验证轮次守卫（F5）。
 *
 * 每次「获取验证码」通过 [begin] 开一轮：返回一次性编号，并绑定当时的手机号。
 * - [consume] 只有当前轮次的第一次调用成功（返回该轮 Round），其余重复/迟到回调一律 null；
 * - [cancel] 用于取消 / 离页，当前轮次立即失效，之后到达的回调不产生任何发送。
 */
class LynkCoVerifyGuard {
    data class Round(val id: Long, val phone: String)

    private var counter = 0L
    private var active: Round? = null

    @Synchronized
    fun begin(phone: String): Round {
        val round = Round(++counter, phone.trim())
        active = round
        return round
    }

    @Synchronized
    fun current(): Round? = active

    @Synchronized
    fun consume(id: Long): Round? {
        val round = active ?: return null
        if (round.id != id) return null
        active = null
        return round
    }

    @Synchronized
    fun isCurrent(id: Long): Boolean = active?.id == id

    /** 带来源编号的消费（页面回调绑定）：来源不是当前轮次时返回 null，且不动当前轮次。 */
    @Synchronized
    fun consumeFrom(sourceId: Long): Round? {
        val round = active ?: return null
        if (round.id != sourceId) return null
        active = null
        return round
    }

    /** 带来源编号的取消（页面关闭/失败/取消）：旧轮次的事件不能取消新轮次。 */
    @Synchronized
    fun cancelFrom(sourceId: Long): Boolean {
        if (active?.id != sourceId) return false
        active = null
        return true
    }

    @Synchronized
    fun cancel() {
        active = null
    }
}
