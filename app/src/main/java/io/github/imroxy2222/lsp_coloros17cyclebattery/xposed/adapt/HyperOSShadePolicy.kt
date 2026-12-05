package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.RingVisibilityPolicy
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * HyperOS / MIUI 状态栏下拉（通知中心 / 控制中心）适配。
 *
 * HyperOS 从顶部左侧下滑为通知中心、右侧下滑为控制中心，两者状态源不同：
 *  - 通知中心：`NotificationPanelExpandController#getVisible()`（面板规范化可见状态），
 *    并兼容 `MiuiNotificationPanelViewController#isPanelExpanded()` / 展开比例
 *  - 控制中心：`ControlCenterHeaderExpandController.controlCenter`（ControlCenterImpl）
 *    的 `getExpanded()`；旧版本缺少该字段时回退到 `isControlCenterExpanding`
 *
 * 通过 Hook 构造函数捕获实例，主线程定时轮询，只在状态变化时回调。
 */
class HyperOSShadePolicy : RingVisibilityPolicy {

    companion object {
        private const val TAG = "CycleBattery"

        private const val PANEL_VIEW_CONTROLLER =
            "com.android.systemui.shade.MiuiNotificationPanelViewController"

        private const val PANEL_EXPAND_CONTROLLER =
            "com.android.systemui.shade.NotificationPanelExpandController"

        private const val CC_HEADER_CONTROLLER =
            "com.android.systemui.controlcenter.shade.ControlCenterHeaderExpandController"

        private const val POLL_INTERVAL_MS = 200L

        private const val MIN_VISIBLE_FRACTION = 0.01f
    }

    override val name: String = "HyperOS-Shade"

    private var onChanged: (() -> Unit)? = null

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /** 已捕获的通知面板控制器（弱引用，避免影响 SystemUI 回收） */
    private val panels = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的面板展开控制器（通知中心规范状态） */
    private val expandControllers = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的控制中心头部控制器（弱引用） */
    private val ccHeaders = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 上一次计算出的隐藏状态，用于只在变化时回调 */
    private var lastHidden: Boolean = false

    private var attached: Boolean = false

    override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        onChanged: () -> Unit,
    ) {
        if (attached) return
        attached = true
        this.onChanged = onChanged

        hookConstructors(xposed, hostClassLoader, PANEL_VIEW_CONTROLLER, panels)
        hookConstructors(xposed, hostClassLoader, PANEL_EXPAND_CONTROLLER, expandControllers)
        hookConstructors(xposed, hostClassLoader, CC_HEADER_CONTROLLER, ccHeaders)

        try {
            handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        } catch (t: Throwable) {
            log(Log.WARN, "start polling failed", t)
        }
    }

    override fun shouldHide(): Boolean = readHiddenState()

    /** 轮询面板展开状态，仅在变化时通知 MainHook */
    private val pollRunnable = object : Runnable {
        override fun run() {
            try {
                val hidden = readHiddenState()
                if (hidden != lastHidden) {
                    lastHidden = hidden
                    log(Log.INFO, "shade expanded changed, hide ring = $hidden")
                    onChanged?.invoke()
                }
            } catch (_: Throwable) {
                // 轮询内部任何异常都不能影响 SystemUI
            } finally {
                try {
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun readHiddenState(): Boolean {
        // 通知中心：面板展开控制器的规范化可见状态
        val expandIterator = expandControllers.iterator()
        while (expandIterator.hasNext()) {
            val controller = expandIterator.next().get()
            if (controller == null) {
                expandIterator.remove()
                continue
            }
            if (invokeBoolean(controller, "getVisible") == true) return true
            if (readField(controller, "visible") as? Boolean == true) return true
        }

        val panelIterator = panels.iterator()
        while (panelIterator.hasNext()) {
            val panel = panelIterator.next().get()
            if (panel == null) {
                panelIterator.remove()
                continue
            }
            if (readPanelExpanded(panel)) return true
        }

        val headerIterator = ccHeaders.iterator()
        while (headerIterator.hasNext()) {
            val header = headerIterator.next().get()
            if (header == null) {
                headerIterator.remove()
                continue
            }
            if (readControlCenterExpanded(header)) return true
        }
        return false
    }

    private fun readPanelExpanded(panel: Any): Boolean {
        if (invokeBoolean(panel, "isPanelExpanded") == true) return true
        val fraction = invokeFloat(panel, "getExpandedFraction") ?: 0f
        return fraction > MIN_VISIBLE_FRACTION
    }

    private fun readControlCenterExpanded(header: Any): Boolean {
        // ControlCenterImpl#getExpanded() 是控制中心的规范展开状态
        val controlCenter = readField(header, "controlCenter")
        if (controlCenter != null) {
            if (invokeBoolean(controlCenter, "getExpanded") == true) return true
        }
        // 兼容旧版本：header 展开过程中该字段为 true
        return readField(header, "isControlCenterExpanding") as? Boolean == true
    }

    private fun invokeBoolean(target: Any, name: String): Boolean? = try {
        target.javaClass.getMethod(name).invoke(target) as? Boolean
    } catch (_: Throwable) {
        null
    }

    private fun invokeFloat(target: Any, name: String): Float? = try {
        (target.javaClass.getMethod(name).invoke(target) as? Number)?.toFloat()
    } catch (_: Throwable) {
        null
    }

    private fun readField(target: Any, name: String): Any? = try {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        field.get(target)
    } catch (_: Throwable) {
        try {
            target.javaClass.getField(name).get(target)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Hook 目标类的所有构造函数以捕获实例。
     * 类不存在（版本差异）时仅记录日志并跳过。
     */
    private fun hookConstructors(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        className: String,
        target: CopyOnWriteArrayList<WeakReference<Any>>,
    ) {
        val cls = try {
            Class.forName(className, false, hostClassLoader)
        } catch (t: Throwable) {
            log(Log.WARN, "class not found, skip: $className")
            return
        }

        var hooked = 0
        for (ctor in cls.declaredConstructors) {
            try {
                xposed.hook(ctor)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(object : XposedInterface.Hooker {
                        override fun intercept(chain: XposedInterface.Chain): Any? {
                            val result = chain.proceed()
                            try {
                                val self = chain.getThisObject()
                                if (self != null) {
                                    target.add(WeakReference(self))
                                    log(Log.INFO, "captured: ${self.javaClass.name}")
                                }
                            } catch (_: Throwable) {
                            }
                            return result
                        }
                    })
                hooked++
            } catch (t: Throwable) {
                log(Log.WARN, "hook constructor failed: ${ctor.toGenericString()}", t)
            }
        }
        log(Log.INFO, "hooked $hooked constructor(s) of $className")
    }

    private fun log(priority: Int, message: String, t: Throwable? = null) {
        try {
            if (t == null) Log.println(priority, TAG, "$name: $message")
            else Log.println(priority, TAG, "$name: $message: $t")
        } catch (_: Throwable) {
        }
    }
}
