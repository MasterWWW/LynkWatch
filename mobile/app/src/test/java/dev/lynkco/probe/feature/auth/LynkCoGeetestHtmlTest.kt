package dev.lynkco.probe.feature.auth

import dev.lynkco.probe.core.common.*
import dev.lynkco.probe.core.network.*
import dev.lynkco.probe.core.security.*
import dev.lynkco.probe.domain.model.*
import dev.lynkco.probe.domain.usecase.*
import dev.lynkco.probe.data.repository.*
import dev.lynkco.probe.data.local.*
import dev.lynkco.probe.data.remote.lynkco.*
import dev.lynkco.probe.data.remote.gric.*
import dev.lynkco.probe.data.watch.*
import dev.lynkco.probe.app.di.*
import dev.lynkco.probe.feature.auth.*
import dev.lynkco.probe.feature.watch.*

import org.junit.Assert.assertTrue
import org.junit.Test

class LynkCoGeetestHtmlTest {
    @Test fun javascriptCallbacksAlwaysPassOneStringArgument() {
        val html = geetestHtml(LynkCoSecurityConfig("captcha-id", "https://captcha4.geely.com"), "mobileLoginSendsms")
        // 原生三个 @JavascriptInterface 方法都接收一个 String 参数，JS 侧统一 __report(name, payload)。
        assertTrue(html.contains("window.LynkCoGeetest[name](payload || '')"))
        assertTrue(html.contains("__report('closed', '')"))
        assertTrue(html.contains("__report('failed', '')"))
        assertTrue(html.contains("__report('result', JSON.stringify("))
        // 真机发现：gt4.js makeURL = protocol + domain，protocol 必须带 //（Python 参考是 "https://"）。
        assertTrue(html.contains("protocol: 'https://'"))
        assertTrue(!html.contains("protocol: 'https:' }")) // 不能再出现缺 // 的写法
        // apiServers 只能是纯域名（不能带协议头）
        assertTrue(html.contains("apiServers: [\"captcha4.geely.com\"]"))
    }
}