package dev.lynkco.probe.ui

/** 页面通用不可变 UI 状态：加载、空、错误、内容、未登录分别建模。 */
sealed interface ScreenState<out T> {
    data object LoggedOut : ScreenState<Nothing>
    data object Loading : ScreenState<Nothing>
    data object Empty : ScreenState<Nothing>
    data class Content<T>(val value: T) : ScreenState<T>
    data class Error(val message: String, val code: String? = null) : ScreenState<Nothing>
}

/** 快速连点 / 页面重建的一次性动作闸门：同一次作业只允许启动一次。 */
class ActionGate {
    private var busy = false
    fun tryStart(): Boolean { if (busy) return false; busy = true; return true }
    fun finish() { busy = false }
    fun isBusy(): Boolean = busy
}
