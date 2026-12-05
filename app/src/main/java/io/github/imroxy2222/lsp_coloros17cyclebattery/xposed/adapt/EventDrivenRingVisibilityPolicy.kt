package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.RingVisibilityPolicy
import io.github.libxposed.api.XposedInterface

internal const val POLICY_TAG = "CycleBattery"

/**
 * 宿主状态事件源描述。
 *
 * @param className 宿主类名
 * @param methodNames 精确匹配的方法名（与 [methodPattern] 为「或」关系）
 * @param methodPattern 正则匹配的方法名
 * @param required 是否为必需事件源；必需事件源全部命中才关闭轮询兜底
 */
internal data class EventHookSpec(
    val className: String,
    val methodNames: Set<String> = emptySet(),
    val methodPattern: Regex? = null,
    val required: Boolean = true,
)

/**
 * 事件驱动的可见性策略基类。
 *
 * 各厂商只需实现：
 *  - [readHidden]：读取当前是否应隐藏；
 *  - [eventHookSpecs]：声明需要 Hook 的宿主状态变更方法。
 *
 * 基类统一负责：
 *  - 安装事件 Hook，事件发生后立即调用 [notifyIfChanged]；
 *  - `lastHidden` 去重，只在状态变化时回调 `onChanged`；
 *  - 必需事件源未全部命中时，自动回退到 [pollIntervalMs] 轮询兜底。
 *
 * 这样「适配了的机型走事件触发，没适配的机型走轮询」，新增机型无需再复制轮询代码。
 */
internal abstract class EventDrivenRingVisibilityPolicy(
    override val name: String,
    internal val pollIntervalMs: Long,
) : RingVisibilityPolicy {

    private var onChanged: (() -> Unit)? = null

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }

    private var lastHidden: Boolean = false

    private var attached: Boolean = false

    private var polling: Boolean = false

    /** 是否已回退到轮询兜底（事件源未全部命中），供模块 App 展示运行状态 */
    internal val isPolling: Boolean
        get() = polling

    /** 当前是否应隐藏电量环（各厂商状态读取） */
    protected abstract fun readHidden(): Boolean

    /** 需要 Hook 的宿主事件源（各厂商方法名） */
    protected abstract fun eventHookSpecs(): List<EventHookSpec>

    /** 可选的构造器捕获等前置 Hook，默认无操作 */
    protected open fun installCaptureHooks(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
    ) = Unit

    /** 状态变化日志前缀，便于日志区分具体策略 */
    protected open val stateChangeMessage: String
        get() = "visibility changed"

    protected val logTag: String
        get() = POLICY_TAG

    final override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        onChanged: () -> Unit,
    ) {
        if (attached) return
        attached = true
        this.onChanged = onChanged

        installCaptureHooks(xposed, hostClassLoader)

        val hooked = installEventHooks(xposed, hostClassLoader)
        if (hooked.requiredSatisfied) {
            log(Log.INFO, "event driven, hooked ${hooked.count} method(s)")
        } else {
            log(Log.WARN, "event hooks incomplete, fallback to ${pollIntervalMs}ms polling")
            startPolling()
        }

        // 首次状态同步：等 MainHook 收集完所有策略后再读取，避免 attach 期间
        // visibilityPolicies 尚未赋值导致初始隐藏状态丢失。
        try {
            handler.post { notifyIfChanged() }
        } catch (_: Throwable) {
        }
    }

    final override fun shouldHide(): Boolean = readHidden()

    /** 事件回调与兜底轮询共用的状态检查，只在布尔值变化时通知 MainHook */
    protected fun notifyIfChanged() {
        try {
            val hidden = readHidden()
            if (hidden != lastHidden) {
                lastHidden = hidden
                log(Log.INFO, "$stateChangeMessage, hide ring = $hidden")
                onChanged?.invoke()
            }
        } catch (_: Throwable) {
        }
    }

    protected fun log(priority: Int, message: String, t: Throwable? = null) =
        PolicyReflect.log(POLICY_TAG, priority, "$name: $message", t)

    private fun installEventHooks(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
    ): EventHookResult {
        var count = 0
        var requiredSatisfied = true
        for (spec in eventHookSpecs()) {
            val cls = PolicyReflect.findClass(hostClassLoader, spec.className)
            val hooked = if (cls == null) {
                0
            } else {
                PolicyReflect.hookMethods(
                    xposed = xposed,
                    cls = cls,
                    names = spec.methodNames,
                    pattern = spec.methodPattern,
                    tag = logTag,
                    onAfter = { notifyIfChanged() },
                )
            }
            count += hooked
            if (spec.required && hooked == 0) {
                requiredSatisfied = false
                log(Log.WARN, "event source not hooked: ${spec.className}")
            }
        }
        return EventHookResult(count, requiredSatisfied)
    }

    private fun startPolling() {
        if (polling) return
        polling = true
        try {
            handler.postDelayed(pollRunnable, pollIntervalMs)
        } catch (_: Throwable) {
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            notifyIfChanged()
            try {
                handler.postDelayed(this, pollIntervalMs)
            } catch (_: Throwable) {
            }
        }
    }

    private data class EventHookResult(
        val count: Int,
        val requiredSatisfied: Boolean,
    )
}
