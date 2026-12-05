package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.RingVisibilityPolicy
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ColorOS 状态栏下拉（通知中心 / 控制中心）适配。
 *
 * 从屏幕顶端下滑后，状态栏区域会被下拉面板覆盖，此时电量环让位隐藏：
 *  - 左侧下滑（通知中心）：`NotificationPanelViewController#isPanelExpanded()`
 *  - 右侧下滑（控制中心）：`OplusSeparateQSManager#isQsVisible()`，
 *    即 ColorOS 分离式 QS 插件当前是否可见
 * 旧版本缺少上述方法时回退为通知面板 `getExpandedFraction() > 0`。
 *
 * 通过 Hook 构造函数捕获上述实例，主线程定时轮询，只在状态变化时回调。
 */
class ColorOSShadePolicy : RingVisibilityPolicy {

    companion object {
        private const val TAG = "CycleBattery"

        private const val PANEL_VIEW_CONTROLLER =
            "com.android.systemui.shade.NotificationPanelViewController"

        /** ColorOS 分离式控制中心（右侧下滑）管理器 */
        private const val SEPARATE_QS_MANAGER =
            "com.oplus.systemui.separate.OplusSeparateQSManager"

        private const val POLL_INTERVAL_MS = 200L

        private const val MIN_VISIBLE_FRACTION = 0.01f
    }

    override val name: String = "ColorOS-Shade"

    private var onChanged: (() -> Unit)? = null

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /** 已捕获的面板控制器（弱引用，避免影响 SystemUI 回收） */
    private val panels = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的分离式控制中心管理器（弱引用） */
    private val separateQsManagers = CopyOnWriteArrayList<WeakReference<Any>>()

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
        hookConstructors(xposed, hostClassLoader, SEPARATE_QS_MANAGER, separateQsManagers)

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
        val panelIterator = panels.iterator()
        while (panelIterator.hasNext()) {
            val panel = panelIterator.next().get()
            if (panel == null) {
                panelIterator.remove()
                continue
            }
            if (readExpanded(panel)) return true
        }

        // 右侧下滑：ColorOS 分离式控制中心
        val qsIterator = separateQsManagers.iterator()
        while (qsIterator.hasNext()) {
            val manager = qsIterator.next().get()
            if (manager == null) {
                qsIterator.remove()
                continue
            }
            if (invokeBoolean(manager, "isQsVisible") == true) return true
            if (invokeBoolean(manager, "isFullyExpanded") == true) return true
        }
        return false
    }

    private fun readExpanded(panel: Any): Boolean {
        // 通知中心：通知面板展开状态
        if (invokeBoolean(panel, "isPanelExpanded") == true) return true
        // 控制中心：QS 面板的规范展开状态（ShadeRepository.legacyIsQsExpanded）
        val qsController = readField(panel, "mQsController")
        if (qsController != null) {
            if (invokeBoolean(qsController, "getExpanded") == true) return true
            if (invokeBoolean(qsController, "isQsVisible") == true) return true
        }
        // 兼容缺少上述方法的版本：用通知面板展开比例判断
        val fraction = invokeFloat(panel, "getExpandedFraction") ?: 0f
        return fraction > MIN_VISIBLE_FRACTION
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
        null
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
