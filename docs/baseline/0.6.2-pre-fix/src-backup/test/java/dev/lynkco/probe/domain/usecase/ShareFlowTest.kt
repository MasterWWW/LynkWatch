package dev.lynkco.probe.domain.usecase

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareFlowTest {
    @Test fun nestedArticleIsFound() {
        val j = JSONObject("{\"a\":{\"b\":[{\"articleId\":\"42\",\"title\":\"t\",\"contentType\":\"文章\"}]}}")
        assertEquals("42", ShareFlow.articleIdOf(j)?.articleId)
    }
    @Test fun nonArticleContentTypeIsIgnored() {
        val j = JSONObject("{\"articleId\":\"42\",\"contentType\":\"video\"}")
        assertNull(ShareFlow.articleIdOf(j))
    }
    @Test fun idempotentMessagesAndSuccessCodes() {
        assertTrue(ShareFlow.isIdempotentMessage("已分享过"))
        assertTrue(ShareFlow.isIdempotentMessage("今日已领取"))
        assertFalse(ShareFlow.isIdempotentMessage("网络出错"))
        assertTrue(ShareFlow.reportSucceeded("200", null))
        assertTrue(ShareFlow.reportSucceeded("success", null))
        assertTrue(ShareFlow.reportSucceeded("x", "已结束"))
        assertFalse(ShareFlow.reportSucceeded("x", "失败"))
    }
    @Test fun fallbackArticleIdAndUrl() {
        assertEquals("2075054309774663680", ShareFlow.DEFAULT_ARTICLE_ID)
        assertTrue(ShareFlow.shareUrl("42").contains("id=42"))
    }
}
