package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.RingVisibilityPolicy
import io.github.libxposed.api.XposedInterface

/**
 * 轮询型可见性策略基类，统一监听安装、状态变化通知与异常隔离。
 *
 * 子类只负责捕获宿主实例和读取当前是否应隐藏；事件驱动策略仍由各厂商实现自行扩展。
 */
abstract class PollingRingVisibilityPolicy(
    private val pollIntervalMs: Long,
) : RingVisibilityPolicy {

    private var onChanged: (() -> Unit)? = null
    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var attached = false
    private var lastHidden = false

    final override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        onChanged: () -> Unit,
    ) {
        if (attached) return
        attached = true
        this.onChanged = onChanged
        attachPolicy(xposed, hostClassLoader)
        runCatching { handler.postDelayed(pollRunnable, pollIntervalMs) }
            .onFailure { logPolicy(Log.WARN, "start polling failed", it) }
    }

    final override fun shouldHide(): Boolean = readHiddenState()

    protected abstract fun attachPolicy(xposed: XposedInterface, hostClassLoader: ClassLoader)

    protected abstract fun readHiddenState(): Boolean

    protected fun logPolicy(priority: Int, message: String, t: Throwable? = null) =
        PolicyReflect.log("CycleBattery", priority, "$name: $message", t)

    private val pollRunnable = object : Runnable {
        override fun run() {
            try {
                val hidden = readHiddenState()
                if (hidden != lastHidden) {
                    lastHidden = hidden
                    onChanged?.invoke()
                }
            } catch (_: Throwable) {
                // 轮询内部任何异常都不能影响 SystemUI。
            }
            try {
                handler.postDelayed(this, pollIntervalMs)
            } catch (_: Throwable) {
            }
        }
    }
}
