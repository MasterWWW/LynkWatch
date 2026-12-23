package dev.lynkco.probe.domain.usecase
import dev.lynkco.probe.domain.model.EnergyReconcile
import dev.lynkco.probe.domain.model.ShareOutcome
import dev.lynkco.probe.domain.model.ShareState
import dev.lynkco.probe.domain.model.TaskArticle
import dev.lynkco.probe.domain.repository.ShareReportOutcome
import dev.lynkco.probe.domain.repository.TaskGateway
import dev.lynkco.probe.core.common.LynkCoResult

import org.json.JSONArray
import org.json.JSONObject

object ShareFlow {
    const val DEFAULT_ARTICLE_ID = "2075054309774663680"
    const val H5_SHARE_ORIGIN = "https://h5.lynkco.com"

    /**
     * 分享编排（6.2）：取能量 → 找文章（缺省兜底）→ 取分享码（缺码不报）→ 上报 → 5 秒后补拉积分。
     * 写请求不经会话层自动重放；积分差值为零或负数不显示新增奖励。
     * 上报超时/结果无法判定 → UNKNOWN（不自动重报）；幂等提示 → ALREADY_HANDLED；已结束 → FAILED（不再补发）。
     */
    suspend fun run(
        api: TaskGateway,
        deviceId: String,
        token: String,
        sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    ): ShareOutcome {
        val before = (api.getEnergy(deviceId, token) as? LynkCoResult.Ok)?.value
        val article = when (val a = api.getLatestArticle(deviceId, token)) {
            is LynkCoResult.Ok -> a.value
            is LynkCoResult.Err -> return ShareOutcome(ShareState.FAILED, message = "文章获取失败 · " + a.error.hint, energyBefore = before)
        }
        val aid = article?.articleId ?: DEFAULT_ARTICLE_ID
        val shareCode = when (val c = api.getShareCode(deviceId, token, aid)) {
            is LynkCoResult.Ok -> c.value
            is LynkCoResult.Err -> return ShareOutcome(ShareState.FAILED, aid, "未取得分享码 · " + c.error.hint, before)
        }
        val rep = api.shareReporting(deviceId, token, shareCode, aid)
        val reported = when (rep) {
            is LynkCoResult.Err -> {
                // 取码/上报前的网络错误：结果未知，不重报。
                if (rep.error.kind == dev.lynkco.probe.core.common.LynkCoErrorKind.TIMEOUT ||
                    rep.error.kind == dev.lynkco.probe.core.common.LynkCoErrorKind.NETWORK) {
                    return ShareOutcome(ShareState.UNKNOWN, aid, "分享上报结果未知（网络异常），不自动重报", before)
                }
                return ShareOutcome(ShareState.FAILED, aid, "分享上报失败 · " + rep.error.hint, before)
            }
            is LynkCoResult.Ok -> rep.value
        }
        when (reported) {
            ShareReportOutcome.Ended -> return ShareOutcome(ShareState.FAILED, aid, "分享活动已结束，不再补发", before)
            ShareReportOutcome.Idempotent -> return ShareOutcome(ShareState.ALREADY_HANDLED, aid, "今日已分享/已领取（幂等）", before)
            ShareReportOutcome.Unknown -> return ShareOutcome(ShareState.UNKNOWN, aid, "分享上报结果未知", before)
            ShareReportOutcome.Reported -> Unit
        }
        sleep(5000)
        val after = (api.getEnergy(deviceId, token) as? LynkCoResult.Ok)?.value
        val rec = EnergyReconcile.reconcile(before, after, null)
        return ShareOutcome(
            if (rec.confirmedIncrease) ShareState.CONFIRMED else ShareState.REPORTED_UNVERIFIED,
            aid,
            rec.note,
            rec.before,
            rec.after,
            rec.diff,
        )
    }

    fun isIdempotentMessage(message: String?): Boolean {
        val m = message ?: return false
        return listOf("已分享", "已领取", "今日已").any { m.contains(it) }
    }

    fun isEndedMessage(message: String?): Boolean {
        val m = message ?: return false
        return m.contains("已结束") || m.contains("活动结束")
    }

    /** 上报成功：code 200 / success；或后端幂等提示。已结束单独提示、不再补发。 */
    fun reportSucceeded(code: String?, message: String?): Boolean = code == "200" || code == "success" || isIdempotentMessage(message) || isEndedMessage(message)

    fun articleIdOf(node: Any?): TaskArticle? {
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) articleIdOf(node.opt(i))?.let { return it }
            is JSONObject -> {
                val aid = node.optString("articleId")
                val ctype = node.optString("contentType").ifBlank { node.optString("contentTypeCode") }
                if (aid.isNotBlank() && (ctype.isBlank() || ctype == "文章" || ctype == "article")) {
                    return TaskArticle(aid, node.optString("title"))
                }
                val it = node.keys()
                while (it.hasNext()) articleIdOf(node.opt(it.next()))?.let { return it }
            }
        }
        return null
    }

    fun shareUrl(articleId: String): String =
        "https://h5.lynkco.com/app-h5/dist/web/pages/exploration/article/index.html?id=" + articleId +
            "&isShare=lynkco%3A%2F%2Fwx%2F%3FrouteUrl%3D%2Fpages%2Fexploration%2Farticle%2Findex.js%3Fid%3D" + articleId
}