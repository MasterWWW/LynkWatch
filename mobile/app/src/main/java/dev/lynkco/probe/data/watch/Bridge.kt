package dev.lynkco.probe.data.watch
import dev.lynkco.probe.core.security.KeyStoreBox


import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import android.os.Handler
import android.os.Looper
import com.vivo.health.deviceRpcSdk.*
import com.vivo.health.deviceRpcSdk.client.RpcClient
import com.vivo.health.deviceRpcSdk.data.*
import com.vivo.health.deviceRpcSdk.service.IDataReceiver
import com.vivo.health.deviceRpcSdk.util.Util
import org.json.JSONObject

internal object Bridge : IDataReceiver {
    /** P3/B04：STATUS_GET 的处理入口，由 LynkCoRuntime.installBridge() 在应用级安装（不随页面销毁）。 */
    var statusHandler: (suspend (String) -> StatusReply?)? = null
    /** B01：发送前再次校验（排队期间换号/切车则作废）。 */
    var statusValidator: ((StatusReply) -> Boolean)? = null

    private val main = Handler(Looper.getMainLooper())
    private val statusScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
    )
    private val manager by lazy { DeviceRpcManager.getInstance() }
    var state by mutableStateOf("等待鉴权")
    var incoming by mutableStateOf("尚未收到 PING")
    var outgoing by mutableStateOf("等待请求")
    var busy by mutableStateOf(false)
    var ready by mutableStateOf(false)
    private var attempt = 0
    private var current = ""

    fun connect(context: Context, key: String) {
        if (busy || ready) return
        val round = ++attempt
        busy = true
        state = "正在连接 vivo 健康"
        main.postDelayed({
            if (round == attempt && busy) {
                busy = false
                state = "鉴权 15 秒无回调，请确认 vivo 健康已连接"
            }
        }, 15000)
        try {
            RpcLogger.setLevel(android.util.Log.ASSERT)
            manager.init(context, key) { ok, reason ->
                main.post {
                    if (attempt != round || ready) return@post
                    busy = false
                    if (!ok) {
                        val code = reason?.takeIf { it.matches(Regex("-?[0-9]{1,8}")) }
                        state = "鉴权失败" + (code?.let { " · $it" } ?: " · 请核对应用和密钥")
                        return@post
                    }
                    try {
                        manager.registerDataReceiver(this)
                        ready = true
                        state = "鉴权通过 · 监听已注册"
                        runCatching { KeyStoreBox.save(context, key) }
                            .onFailure { state += " · 本机保存失败" }
                    } catch (e: Exception) {
                        state = "注册失败 · " + e.javaClass.simpleName
                    }
                }
            }
        } catch (e: Exception) {
            busy = false
            state = "初始化失败 · " + e.javaClass.simpleName
        }
    }

    override fun onReceiveRequest(request: Request) = receive(request)
    override fun onReceiveNotification(notification: Notification) = receive(notification)

    /** PEER-2：状态查询在后台协程完成（不在 SDK 回调线程里 runBlocking），结果回主线程回包。 */
    private fun deliverStatus(message: Message, reply: StatusReply?) {
        if (reply == null) {
            incoming = "已收到消息 · 编号或格式不符"
            if (message is Request) runCatching { manager.onResponse(Util.responseError(message, ErrorCode.DATA_ERROR)) }
            return
        }
        // B01：发送前最后一次复核。排队期间若已换号/切车/清空，本应答作废，改回同编号的 CANCELLED。
        val json = if (statusValidator?.invoke(reply) == false) {
            val id = runCatching { JSONObject(reply.json).optString("id") }.getOrNull()
            StatusProtocol.error(id, "account", "CANCELLED")
        } else reply.json
        try {
            if (message is Request) manager.onResponse(Util.responseData(message, json))
            val body = JSONObject().put("msg", json).toString()
            val outbound = Request.Builder().action(Constant.Action.ACTION_DEVICE_BUSINESS_DATA)
                .pkgName(DeviceRpcManager.getHealthPackageName()).data(body).timeout(5000L).build()
            RpcClient.getInstance().callAsync(outbound) { response ->
                val code = runCatching { JSONObject(response.data).getInt("code") }.getOrNull()
                main.post { outgoing = "状态回传 SDK ${response.code}" + (code?.let { " · 业务码 $it" } ?: "") }
            }
        } catch (e: Exception) {
            outgoing = "状态回传异常 · " + e.javaClass.simpleName
        }
    }

    /**
     * C05：主动通知表端失效（退出/换车/授权撤销）。发一条 STATUS_INVALIDATE 业务数据；
     * 表端收到后丢 ctx、取消在途请求并要求重新同步。送达前提是 SDK 能路由无请求的业务数据 —— 真机待验。
     */
    fun notifyWatchInvalidate(reason: String) {
        val json = StatusProtocol.invalidate(reason)
        val body = JSONObject().put("msg", json).toString()
        val outbound = Request.Builder().action(Constant.Action.ACTION_DEVICE_BUSINESS_DATA)
            .pkgName(DeviceRpcManager.getHealthPackageName()).data(body).timeout(5000L).build()
        RpcClient.getInstance().callAsync(outbound) { response ->
            main.post { outgoing = "已通知表端失效 · SDK ${response.code}" }
        }
    }

    private fun receive(message: Message) {
        if (message.action != Constant.Action.ACTION_DEVICE_BUSINESS_DATA) return
        val id = pingId(message.data)
        if (id == null) {
            val handler = statusHandler
            if (handler == null) {
                main.post { incoming = "已收到消息 · 编号或格式不符" }
                if (message is Request) manager.onResponse(Util.responseError(message, ErrorCode.DATA_ERROR))
                return
            }
            val raw = message.data
            val qid = (StatusProtocol.parseInbound(raw) as? StatusProtocol.Inbound.Get)?.id ?: "?"
            main.post { incoming = "已收到状态查询 · 单 $qid"; outgoing = "状态处理中…" }
            statusScope.launch {
                val reply = runCatching { handler(raw) }.getOrNull()
                main.post { deliverStatus(message, reply) }
            }
            return
        }
        main.post {
            current = id
            incoming = "已收到 PING · $id"
            outgoing = "提交 PONG 中"
        }
        val pong = pongBody(id)
        fun result(text: String) {
            main.post { if (current == id) outgoing = text }
        }
        try {
            if (message is Request) manager.onResponse(Util.responseData(message, pong))
            val body = JSONObject().put("msg", pong).toString()
            val reply = Request.Builder().action(Constant.Action.ACTION_DEVICE_BUSINESS_DATA)
                .pkgName(DeviceRpcManager.getHealthPackageName()).data(body).timeout(5000L).build()
            RpcClient.getInstance().callAsync(reply) { response ->
                val code = runCatching { JSONObject(response.data).getInt("code") }.getOrNull()
                result("SDK 返回 ${response.code}" + (code?.let { " · 业务码 $it" } ?: "") + " · 以手表为准")
            }
            main.postDelayed({
                if (current == id && outgoing == "提交 PONG 中") outgoing = "回传无回调 · 请看手表"
            }, 6500)
        } catch (e: Exception) {
            result("回传异常 · " + e.javaClass.simpleName)
        }
    }
}
