package dev.lynkco.probe.feature.today

import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.ShareState
import dev.lynkco.probe.domain.model.SignState
import dev.lynkco.probe.domain.model.TaskArticle
import dev.lynkco.probe.domain.repository.TaskGateway
import dev.lynkco.probe.domain.usecase.CheckinFlow
import dev.lynkco.probe.domain.usecase.ShareFlow
import dev.lynkco.probe.ui.ActionGate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class TodayUiState(
    val signState: SignState = SignState.UNKNOWN,
    val continueDays: Int? = null,
    val energy: Int? = null,
    val shareState: ShareState = ShareState.NOT_REPORTED,
    val article: TaskArticle? = null,
    val shareUrl: String? = null,
    val message: String = "",
    val loggedOut: Boolean = false,
)

/**
 * 今日页 ViewModel：签到/分享/积分/复制链接。只依赖领域契约 TaskGateway，不依赖已选车辆。
 * 首屏与恢复只读；写操作（签到/分享）必须手动触发且不自动重放。
 */
class TodayViewModel(
    private val taskApi: TaskGateway,
    private val tokenForRequest: suspend () -> LynkCoResult<String>,
    private val deviceId: () -> String?,
) {
    private val _state = MutableStateFlow(TodayUiState())
    val state: StateFlow<TodayUiState> = _state
    private val gate = ActionGate()
    private val signGate = ActionGate()
    private val shareGate = ActionGate()

    private suspend fun token(): String? = when (val t = tokenForRequest()) {
        is LynkCoResult.Ok -> t.value
        is LynkCoResult.Err -> { _state.value = _state.value.copy(message = t.error.hint, loggedOut = t.error.kind == LynkCoErrorKind.ACCOUNT); null }
    }

    /** 只读首屏：签到状态 + 连续天数 + 积分 + 最新文章（用于复制链接）。不执行任何写任务。 */
    suspend fun refresh() {
        if (!gate.tryStart()) return
        try {
            val tok = token() ?: return
            val dev = deviceId() ?: ""
            val info = taskApi.querySignInfo(dev, tok)
            val signState = (info as? LynkCoResult.Ok)?.value?.signState ?: SignState.UNKNOWN
            val days = (info as? LynkCoResult.Ok)?.value?.continueDays
            val energy = (taskApi.getEnergy(dev, tok) as? LynkCoResult.Ok)?.value
            val article = (taskApi.getLatestArticle(dev, tok) as? LynkCoResult.Ok)?.value
            _state.value = _state.value.copy(
                signState = signState, continueDays = days, energy = energy, article = article,
                shareUrl = article?.articleId?.let { ShareFlow.shareUrl(it) },
                message = when {
                    signState == SignState.SIGNED -> "今日已签到"
                    signState == SignState.NOT_SIGNED -> "今日未签到"
                    else -> "签到状态未知"
                },
            )
        } finally { gate.finish() }
    }

    /** 签到：仅明确未签才提交；未知状态零写入；成功后补拉积分。 */
    suspend fun sign() {
        if (!signGate.tryStart()) return
        try {
            val tok = token() ?: return
            val out = CheckinFlow(taskApi).run(deviceId() ?: "", tok)
            _state.value = _state.value.copy(
                signState = if (out.ok) SignState.SIGNED else _state.value.signState,
                energy = out.after ?: _state.value.energy,
                message = when {
                    out.already -> "今日已签到（无需重复）"
                    out.ok -> "签到成功" + (out.diff?.let { "，积分 +" + it } ?: "")
                    else -> out.message
                },
            )
        } finally { signGate.finish() }
    }

    /** 分享：缺码不报、幂等不重报、结果未知不重报；成功后 5 秒补拉积分。 */
    suspend fun share() {
        if (!shareGate.tryStart()) return
        try {
            val tok = token() ?: return
            val out = ShareFlow.run(taskApi, deviceId() ?: "", tok)
            _state.value = _state.value.copy(
                shareState = out.state, energy = out.energyAfter ?: _state.value.energy,
                message = out.message.ifBlank { out.state.name },
            )
        } finally { shareGate.finish() }
    }

    /** 复制链接：只读获取文章链接（无文章用兜底）；复制成功不算上报成功。 */
    suspend fun prepareShareUrl(): String? {
        val existing = _state.value.shareUrl ?: run {
            val tok = token() ?: return ShareFlow.shareUrl(ShareFlow.DEFAULT_ARTICLE_ID)
            val art = (taskApi.getLatestArticle(deviceId() ?: "", tok) as? LynkCoResult.Ok)?.value
            val url = ShareFlow.shareUrl(art?.articleId ?: ShareFlow.DEFAULT_ARTICLE_ID)
            _state.value = _state.value.copy(article = art, shareUrl = url)
            url
        }
        return existing
    }

    /** 补拉积分：只读，不产生任何写请求。 */
    suspend fun refreshEnergy() {
        val tok = token() ?: return
        val energy = (taskApi.getEnergy(deviceId() ?: "", tok) as? LynkCoResult.Ok)?.value
        _state.value = _state.value.copy(energy = energy, message = "积分已刷新")
    }
}