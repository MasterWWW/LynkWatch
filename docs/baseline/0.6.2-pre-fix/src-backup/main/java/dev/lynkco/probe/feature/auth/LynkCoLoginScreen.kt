package dev.lynkco.probe.feature.auth

import dev.lynkco.probe.core.common.LynkCoErrorKind
import dev.lynkco.probe.data.repository.LynkCoSessionState


import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.JavascriptInterface
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.util.UUID

internal fun newLynkCoDeviceId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

internal fun lynkCoKindLabel(kind: LynkCoErrorKind): String = when (kind) {
    LynkCoErrorKind.TIMEOUT -> "本地超时"
    LynkCoErrorKind.NETWORK -> "网络错误"
    LynkCoErrorKind.SERVICE -> "服务异常"
    LynkCoErrorKind.ACCOUNT -> "账号失效"
    LynkCoErrorKind.INPUT -> "输入有误"
    LynkCoErrorKind.CANCELLED -> "已取消"
    LynkCoErrorKind.PROTOCOL -> "响应异常"
    LynkCoErrorKind.UNKNOWN -> "未知错误"
}

@Composable
fun LynkCoLoginScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val runtime = remember { dev.lynkco.probe.app.di.LynkCoRuntime.shared(app) }
    val vm = remember { LynkCoLoginViewModel(runtime) }
    DisposableEffect(Unit) { onDispose { vm.close() } }
    LaunchedEffect(Unit) { vm.start() }
    val s by vm.state.collectAsState()
    val mint = Color(0xFF7CF3C8)

    val stateText = when (val st = s.sessionState) {
        is LynkCoSessionState.LoggedIn -> "已登录 · 账号 " + st.accountId
        is LynkCoSessionState.Unavailable -> "安全存储不可用 · " + st.reason
        LynkCoSessionState.LoggedOut -> "未登录"
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = mint, background = Color(0xFF0B1317))) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("X300   /   WATCH 5      ·      P1", color = mint)
                Text("车表联调 · 领克账号登录", style = MaterialTheme.typography.headlineMedium)
                Text("本页是车表联调项目的手机登录页，不是领克官方 App。", style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text("会话：" + stateText, color = mint, style = MaterialTheme.typography.titleMedium)

                if (s.sessionState is LynkCoSessionState.LoggedIn) {
                    Button(onClick = { vm.doLogout() }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) { Text("退出登录") }
                    OutlinedButton(onClick = { vm.checkSession() }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) { Text("检查会话并续期") }
                } else {
                    OutlinedTextField(
                        value = s.phone, onValueChange = { vm.setPhone(it) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("手机号") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), enabled = !s.busy,
                    )
                    Button(onClick = { vm.startVerify() }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy && s.countdown == 0) {
                        Text(if (s.countdown > 0) "重新获取（" + s.countdown + "s）" else "获取验证码")
                    }
                    OutlinedTextField(
                        value = s.code, onValueChange = { vm.setCode(it) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("短信验证码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = !s.busy,
                    )
                    Button(onClick = { vm.submitLogin() }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) { Text("登录") }
                }

                if (s.sessionState is LynkCoSessionState.Unavailable) {
                    OutlinedButton(onClick = { vm.doLogout() }, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) { Text("重试退出清理") }
                }

                Text(s.message)
                s.error?.let { e ->
                    Text(e.stage + " · " + lynkCoKindLabel(e.kind), color = Color(0xFFFFB4AB), style = MaterialTheme.typography.titleMedium)
                    e.code?.let { Text("错误码 " + it) }
                    if (e.hint.isNotBlank()) Text(e.hint)
                    if (e.requestId.isNotBlank()) Text("请求编号 " + e.requestId)
                }

                HorizontalDivider()
                TextButton(onClick = { vm.toggleShowSecrets() }) { Text(if (s.showSecrets) "收起签名配置" else "签名配置") }
                if (s.showSecrets) {
                    Text("领克 App 应用级签名密钥（4 项）", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(s.appKey, { vm.setAppKey(it) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("nativeAppKey") })
                    OutlinedTextField(s.appSecret, { vm.setAppSecret(it) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("nativeAppSecret") },
                        visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(s.appCode, { vm.setAppCode(it) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("nativeAppCode") })
                    OutlinedTextField(s.loginAppCode, { vm.setLoginAppCode(it) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text("loginAppCode") })
                    Button(onClick = { vm.saveSecrets() }, modifier = Modifier.fillMaxWidth()) { Text("保存签名配置") }
                    Text(s.secretMessage, style = MaterialTheme.typography.bodySmall)
                }

                TextButton(onClick = onBack) { Text("返回 BlueXlink 联调") }
            }
        }
    }

    val page = s.pageHtml
    val sourceRound = s.pageRound
    if (page != null && sourceRound != null) {
        Dialog(onDismissRequest = { vm.cancelVerifyFrom(sourceRound) }) {
            Surface(color = Color(0xFF0B1317)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("滑块验证", style = MaterialTheme.typography.titleLarge)
                    var note by remember { mutableStateOf("") }
                    GeetestWebView(
                        html = page,
                        onPayload = { vm.onGeetestPayload(sourceRound, it) },
                        onClosed = { vm.onGeetestClosed(sourceRound) },
                        onFailed = { vm.onGeetestFailed(sourceRound) },
                        onNote = { note = it },
                    )
                    if (note.isNotBlank()) Text(note, color = Color(0xFF94A3B8), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { vm.cancelVerifyFrom(sourceRound) }) { Text("取消") }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GeetestWebView(
    html: String,
    onPayload: (String) -> Unit,
    onClosed: () -> Unit,
    onFailed: () -> Unit,
    onNote: (String) -> Unit = {},
) {
    val main = remember { Handler(Looper.getMainLooper()) }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(480.dp),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                WebView.setWebContentsDebuggingEnabled(true)
                webViewClient = object : WebViewClient() {
                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                        main.post { onNote("加载失败 " + (error?.errorCode ?: "?") + " " + (error?.description ?: "") + " · " + (request?.url ?: "")) }
                    }
                    override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                        main.post { onNote("HTTP " + (errorResponse?.statusCode ?: "?") + " · " + (request?.url ?: "")) }
                    }
                    override fun onPageFinished(view: WebView?, url: String?) {
                        view?.evaluateJavascript("(function(){return typeof window.initGeetest})()") { r ->
                            main.post { onNote("页面已加载 · initGeetest=" + r) }
                        }
                    }
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface fun result(payload: String) = main.post { onPayload(payload) }
                        @JavascriptInterface fun closed(payload: String) = main.post { onClosed() }
                        @JavascriptInterface fun failed(payload: String) = main.post { onFailed() }
                    },
                    "LynkCoGeetest",
                )
                loadDataWithBaseURL("https://captcha4.geely.com/", html, "text/html", "utf-8", null)
            }
        },
    )
}
