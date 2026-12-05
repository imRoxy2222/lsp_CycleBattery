package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.RingVisibilityPolicy
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ColorOS 15/16/17（OPPO / OnePlus / realme）流体云适配。
 *
 * 不用 `hasSystemCapsule` / `miniCapsuleShowing`：它们只表示“存在胶囊/媒体卡片”，
 * 后台挂着音乐 App 但未播放时也可能为 true，会导致电量环被误隐藏。
 * 也不能用 `CapsulePluginContainer` 的可见性：该容器在普通状态栏下始终是 VISIBLE。
 *
 * 这里改用插件真正显示/隐藏胶囊时会维护的“状态栏占位宽度”：
 * `CapsulePluginContainerController.capsuleWithMap`（location -> 占位宽度 px）。
 * 反编译确认插件在胶囊出现时发送 `placeholder_width`（linkage_animation_set_placeholder），
 * 胶囊消失时清零（linkage_animation_clear_placeholder）。宽度 > 0 即表示
 * 流体云正占据额头/状态栏区域，此时电量环让位隐藏。
 *
 * 通过 Hook 构造函数捕获控制器实例，主线程定时轮询，只在状态变化时回调。
 * 任何一步失败都静默降级为“不隐藏”，兼容没有这些类的 ColorOS 版本。
 */
class ColorOSFluidCloudPolicy : RingVisibilityPolicy {

    companion object {
        private const val TAG = "CycleBattery"

        private const val CAPSULE_CONTAINER_CONTROLLER =
            "com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController"

        private const val CAPSULE_WIDTH_MAP = "capsuleWithMap"

        private const val POLL_INTERVAL_MS = 250L
    }

    override val name: String = "ColorOS-FluidCloud"

    private var onChanged: (() -> Unit)? = null

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /** 已捕获的胶囊控制器（弱引用，避免影响 SystemUI 回收） */
    private val controllers = CopyOnWriteArrayList<WeakReference<Any>>()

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

        hookConstructors(xposed, hostClassLoader)

        try {
            handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        } catch (t: Throwable) {
            log(Log.WARN, "start polling failed", t)
        }
    }

    override fun shouldHide(): Boolean = readHiddenState()

    /** 轮询读取胶囊占位宽度，仅在变化时通知 MainHook */
    private val pollRunnable = object : Runnable {
        override fun run() {
            try {
                val hidden = readHiddenState()
                if (hidden != lastHidden) {
                    lastHidden = hidden
                    log(Log.INFO, "fluid cloud placeholder changed, hide ring = $hidden")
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
        val iterator = controllers.iterator()
        while (iterator.hasNext()) {
            val controller = iterator.next().get()
            if (controller == null) {
                iterator.remove()
                continue
            }
            val map = readField(controller, CAPSULE_WIDTH_MAP)
            if (map !is Map<*, *>) continue
            for (value in map.values) {
                if (value is Int && value > 0) return true
            }
        }
        return false
    }

    /**
     * Hook 控制器的所有构造函数以捕获实例。
     * 类不存在（非 ColorOS / 版本差异）时仅记录日志并跳过。
     */
    private fun hookConstructors(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
    ) {
        val cls = try {
            Class.forName(CAPSULE_CONTAINER_CONTROLLER, false, hostClassLoader)
        } catch (t: Throwable) {
            log(Log.WARN, "class not found, skip: $CAPSULE_CONTAINER_CONTROLLER")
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
                                    controllers.add(WeakReference(self))
                                    log(Log.INFO, "captured capsule controller: ${self.javaClass.name}")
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
        log(Log.INFO, "hooked $hooked constructor(s) of $CAPSULE_CONTAINER_CONTROLLER")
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

    private fun log(priority: Int, message: String, t: Throwable? = null) {
        try {
            if (t == null) Log.println(priority, TAG, "$name: $message")
            else Log.println(priority, TAG, "$name: $message: $t")
        } catch (_: Throwable) {
        }
    }
}
