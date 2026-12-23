package dev.lynkco.probe.data.watch


import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.time.LocalTime

data class Status(
    val title: String = "准备就绪",
    val detail: String = "先点手表测试连接，再在手机选择已配对手表。",
    val running: Boolean = false,
    val reply: Protocol.Reply? = null
)

// Each round gets its own callbacks, so late events cannot complete another round.
// MainActivity checks both permissions before start. A revocation stops the round.
@SuppressLint("MissingPermission")
class BleProbe(private val context: Context, private val show: (Status) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var scanner: BluetoothLeScanner? = null
    private var connection: BluetoothGatt? = null
    private var reply: Protocol.Reply? = null
    private var ended = false
    private var stage = "扫描"
    private var packets = 0
    private var invalid = 0
    private fun counts() = "广播 $packets 条 · 本应用格式异常 $invalid 条"
    private val timeout = Runnable {
        if (scanner != null) finish("扫描超时", counts() + "\n未识别到请求，请保持两端亮屏。")
        else finish(stage + "超时", "请让两台设备靠近，重新开始测试。")
    }

    fun start(device: BluetoothDevice? = null) = guarded {
        if (device != null) {
            stage = "配对直连"
            show(Status("正在直连", "请保持手表测试页面打开。", true))
            main.postDelayed(timeout, 18_000)
            connection = device.connectGatt(context, false, gatt, BluetoothDevice.TRANSPORT_LE)
            if (connection == null) finish("无法直连", "请确认已选择 WATCH 5。")
            return@guarded
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val ble = adapter?.bluetoothLeScanner
        if (ble == null) {
            finish("蓝牙不可用", "请打开手机蓝牙后重试。")
            return@guarded
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner = ble
        show(Status("等待手表", "保持亮屏，60 秒内点手表测试连接。", true))
        main.postDelayed(timeout, 60_000)
        ble.startScan(null, settings, scan)
    }

    fun cancel() = finish("已停止", "本次测试已结束，可以重新开始。")

    private fun stopScan() {
        val current = scanner
        scanner = null
        runCatching { current?.stopScan(scan) }
    }

    private fun finish(title: String, detail: String) {
        if (ended) return
        ended = true
        main.removeCallbacks(timeout)
        stopScan()
        runCatching { connection?.close() }
        connection = null
        // Keep the ID when only the watch-to-phone direction worked.
        show(Status(title, detail, reply = reply))
    }

    private fun guarded(action: () -> Unit) {
        if (ended) return
        try {
            action()
        } catch (_: SecurityException) {
            finish("没有蓝牙权限", "请在设置中允许访问附近设备。")
        } catch (_: IllegalStateException) {
            finish("蓝牙不可用", "请确认手机蓝牙已开启。")
        }
    }

    private val scan = object : ScanCallback() {
        override fun onScanFailed(errorCode: Int) {
            main.post { if (scanner != null) finish("扫描失败 · $errorCode", "稍等片刻后重试。") }
        }

        override fun onScanResult(callbackType: Int, result: ScanResult) {
            main.post {
                guarded {
                    if (scanner == null) return@guarded
                    packets++
                    val record = result.scanRecord
                    val legacy = record?.getServiceData(ParcelUuid(Protocol.service))
                    val token = record?.serviceUuids?.firstOrNull { Protocol.isToken(it.uuid) }
                    val now = LocalTime.now()
                    val data = token?.let { Protocol.fromToken(it.uuid, now) }
                        ?: legacy?.let { Protocol.receive(it, now) }
                    if (data == null) {
                        if (legacy != null || token != null) invalid++
                        show(Status("等待手表", counts() + "\n保持亮屏，请点手表测试连接。", true))
                        return@guarded
                    }
                    reply = data
                    stopScan()
                    main.removeCallbacks(timeout)
                    main.postDelayed(timeout, 12_000)
                    stage = "连接"
                    show(Status("已收到广播", "正在连接，请保持手表应用打开。", true, data))
                    connection = result.device.connectGatt(context, false, gatt, BluetoothDevice.TRANSPORT_LE)
                    if (connection == null) finish("无法建立连接", "请检查手机蓝牙。")
                }
            }
        }
    }

    private val gatt = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(device: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                guarded {
                    if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finish("连接中断 · $status", "在${stage}阶段中断，未收到手表确认。")
                    } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                        stage = "服务发现"
                        show(Status("已连接", "正在查找手表测试服务。", true, reply))
                        if (!device.discoverServices()) finish("服务发现失败", "请重新打开手表应用。")
                    }
                }
            }
        }

        override fun onServicesDiscovered(device: BluetoothGatt, status: Int) {
            main.post {
                guarded {
                    val channel = device.getService(Protocol.service)?.getCharacteristic(Protocol.exchange)
                    if (status != BluetoothGatt.GATT_SUCCESS || channel == null) {
                        finish("未找到测试通道 · $status", "发现 ${device.services.size} 个服务，测试服务" +
                            if (device.getService(Protocol.service) == null) "缺失" else "存在但缺少特征")
                        return@guarded
                    }
                    val data = reply
                    if (data != null) writeReply(device, channel, data)
                    else {
                        stage = "读取编号"
                        show(Status("已找到服务", "正在读取手表编号。", true))
                        if (!device.readCharacteristic(channel)) finish("读取启动失败", "请确认手表为 0.1.2。")
                    }
                }
            }
        }

        override fun onCharacteristicRead(device: BluetoothGatt, channel: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            main.post {
                guarded {
                    if (stage != "读取编号" || channel.uuid != Protocol.exchange) return@guarded
                    val data = Protocol.receive(value, LocalTime.now())
                    if (status != BluetoothGatt.GATT_SUCCESS || data == null) {
                        finish("读取编号失败 · $status", "请确认手表为 0.1.2 且正在测试。")
                        return@guarded
                    }
                    reply = data
                    writeReply(device, channel, data)
                }
            }
        }

        private fun writeReply(device: BluetoothGatt, channel: BluetoothGattCharacteristic, data: Protocol.Reply) {
            stage = "写入回复"
            show(Status("已连接", "正在向手表写入回复。", true, data))
            val code = device.writeCharacteristic(channel, data.bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            if (code != BluetoothStatusCodes.SUCCESS) finish("写入失败 · $code", "请重新开始测试。")
        }

        override fun onCharacteristicWrite(device: BluetoothGatt, channel: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (channel.uuid != Protocol.exchange || reply == null) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    finish("手表已确认", "请核对手表上的编号和手机时间。")
                } else {
                    finish("手表未确认 · $status", "请检查手表上的测试结果。")
                }
            }
        }
    }
}
