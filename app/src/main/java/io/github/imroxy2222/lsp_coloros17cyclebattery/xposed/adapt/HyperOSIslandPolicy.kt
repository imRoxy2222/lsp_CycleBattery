package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.RingVisibilityPolicy
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * HyperOS / MIUI 灵动岛（焦点通知 / 媒体岛）适配。
 *
 * 状态源为 SystemUI 的 `IslandMonitor` 实现：
 * `IslandMonitor$RealContainerIslandMonitor#getIslandShowing()`。
 * 状态栏容器与控制中心容器各有一个实例，任意一个显示岛时都隐藏电量环。
 *
 * 通过 Hook 构造函数捕获实例，主线程定时轮询，只在状态变化时回调。
 */
class HyperOSIslandPolicy : RingVisibilityPolicy {

    companion object {
        private const val TAG = "CycleBattery"

        private const val REAL_ISLAND_MONITOR =
            "com.android.systemui.statusbar.IslandMonitor\$RealContainerIslandMonitor"

        private const val CC_ISLAND_MONITOR =
            "com.android.systemui.statusbar.IslandMonitor\$ControlCenterIslandMonitor"

        private const val POLL_INTERVAL_MS = 200L
    }

    override val name: String = "HyperOS-Island"

    private var onChanged: (() -> Unit)? = null

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /** 已捕获的 IslandMonitor 实例（弱引用） */
    private val monitors = CopyOnWriteArrayList<WeakReference<Any>>()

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

        hookConstructors(xposed, hostClassLoader, REAL_ISLAND_MONITOR)
        // ControlCenterIslandMonitor 继承 RealContainerIslandMonitor，
        // 上面的 hook 已能捕获它；此处保留显式注册以兼容结构变化。
        hookConstructors(xposed, hostClassLoader, CC_ISLAND_MONITOR)

        try {
            handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        } catch (t: Throwable) {
            log(Log.WARN, "start polling failed", t)
        }
    }

    override fun shouldHide(): Boolean = readHiddenState()

    /** 轮询灵动岛显示状态，仅在变化时通知 MainHook */
    private val pollRunnable = object : Runnable {
        override fun run() {
            try {
                val hidden = readHiddenState()
                if (hidden != lastHidden) {
                    lastHidden = hidden
                    log(Log.INFO, "island showing changed, hide ring = $hidden")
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
        val iterator = monitors.iterator()
        while (iterator.hasNext()) {
            val monitor = iterator.next().get()
            if (monitor == null) {
                iterator.remove()
                continue
            }
            if (readIslandShowing(monitor)) return true
        }
        return false
    }

    private fun readIslandShowing(monitor: Any): Boolean {
        if (invokeBoolean(monitor, "getIslandShowing") == true) return true
        return readField(monitor, "islandShowing") as? Boolean == true
    }

    private fun invokeBoolean(target: Any, name: String): Boolean? = try {
        target.javaClass.getMethod(name).invoke(target) as? Boolean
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
                                    monitors.add(WeakReference(self))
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
