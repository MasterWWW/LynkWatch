package dev.lynkco.probe.feature.today

import dev.lynkco.probe.core.common.LynkCoResult
import dev.lynkco.probe.domain.model.SignInfo
import dev.lynkco.probe.domain.model.SignReward
import dev.lynkco.probe.domain.model.SignState
import dev.lynkco.probe.domain.model.TaskArticle
import dev.lynkco.probe.domain.repository.ShareReportOutcome
import dev.lynkco.probe.domain.repository.TaskGateway
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewModelLayerTest {
    private class FakeGateway(var signState: SignState = SignState.NOT_SIGNED) : TaskGateway {
        var signCalls = 0
        var shareCalls = 0
        override suspend fun querySignInfo(deviceId: String, token: String): LynkCoResult<SignInfo> =
            LynkCoResult.Ok(SignInfo(signState, 3))
        override suspend fun doSign(deviceId: String, token: String): LynkCoResult<SignReward> { signCalls++; signState = SignState.SIGNED; return LynkCoResult.Ok(SignReward(1)) }
        override suspend fun getEnergy(deviceId: String, token: String): LynkCoResult<Int> = LynkCoResult.Ok(100)
        override suspend fun getLatestArticle(deviceId: String, token: String): LynkCoResult<TaskArticle?> = LynkCoResult.Ok(null)
        override suspend fun getShareCode(deviceId: String, token: String, articleId: String): LynkCoResult<String> = LynkCoResult.Ok("code")
        override suspend fun shareReporting(deviceId: String, token: String, shareCode: String, articleId: String): LynkCoResult<ShareReportOutcome> { shareCalls++; return LynkCoResult.Ok(ShareReportOutcome.Reported) }
    }

    private fun vm(g: FakeGateway) = TodayViewModel(
        taskApi = g,
        tokenForRequest = { LynkCoResult.Ok("tok") },
        deviceId = { "dev" },
    )

    @Test fun refreshIsReadOnlyAndShowsSignState() = runBlocking {
        val g = FakeGateway(SignState.SIGNED)
        val v = vm(g)
        v.refresh()
        assertEquals(SignState.SIGNED, v.state.value.signState)
        assertEquals(3, v.state.value.continueDays)
        assertEquals(100, v.state.value.energy)
        assertEquals(0, g.signCalls); assertEquals(0, g.shareCalls) // 首屏/恢复不执行写任务
    }

    @Test fun unknownSignStateNeverPostsSign() = runBlocking {
        val g = FakeGateway(SignState.UNKNOWN)
        val v = vm(g)
        v.refresh()
        v.sign()
        assertEquals(0, g.signCalls) // 缺字段/未知状态零写入
        assertTrue(v.state.value.message.contains("未知"))
    }

    @Test fun notSignedPostsExactlyOnceAndRebuildDoesNotResubmit() = runBlocking {
        val g = FakeGateway(SignState.NOT_SIGNED)
        val v = vm(g)
        v.refresh()
        v.sign()
        assertEquals(1, g.signCalls)
        v.sign() // 快速连点：ActionGate 只允许一次
        assertEquals(1, g.signCalls)
    }
}