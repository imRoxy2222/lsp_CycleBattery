package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide

import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * HyperOS 电量图标自动隐藏。
 *
 * 状态栏 / 锁屏状态栏的电量区域来自 `system_icons` 布局：
 *  - `MiuiStatusBatteryContainer` 内的 `MiuiBatteryMeterView` 承载电量图标与百分比；
 *  - 细条电量样式（battery style = 2）改由同级的 `BatteryIndicator` 显示。
 *
 * 这里在构造时登记两类视图，并在可见性变化 / 电量样式刷新后按开关与屏幕方向
 * 决定可见性：竖屏强制 GONE，由环形电量显示电量；横屏恢复宿主期望值，
 * 方便查看电量。关闭开关时同样恢复到宿主最近一次期望的可见性。
 * 类不存在时静默跳过。
 */
class HyperOSBatteryIconHidePolicy : StatusBarHidePolicy {

    companion object {
        private const val TAG = "CycleBattery"

        private const val BATTERY_VIEW_CLASS =
            "com.android.systemui.statusbar.views.MiuiBatteryMeterView"

        private const val INDICATOR_CLASS =
            "com.android.systemui.statusbar.views.BatteryIndicator"

        /** Framework 方法名不会被 R8 重命名 */
        private const val VISIBILITY_METHOD = "onVisibilityChanged"
        private const val CONFIG_METHOD = "onConfigurationChanged"

        /** MiuiBatteryMeterView 实现的 ConfigurationListener 回调 */
        private const val HOST_CONFIG_METHOD = "onConfigChanged"

        /** BatteryIndicator 内部刷新可见性的方法名片段 */
        private const val UPDATE_HINT = "update"
    }

    override val name: String = "HyperOS-AutoHideBatteryIcon"

    override val feature: HideFeature = HideFeatures.HYPEROS_BATTERY_ICON

    private lateinit var isEnabled: () -> Boolean

    private var attached: Boolean = false

    /** 已登记的视图（弱引用）、宿主期望的可见性、以及本策略最近写入的可见性 */
    private class TrackedView(
        val ref: WeakReference<View>,
        @Volatile var hostVisibility: Int,
        @Volatile var selfVisibility: Int = View.NO_ID,
    )

    private val tracked = CopyOnWriteArrayList<TrackedView>()

    /** 正在由本策略改写可见性，用于忽略自身触发的 onVisibilityChanged 回调 */
    private val forcing = ThreadLocal.withInitial { false }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 旋转后 DisplayManager 回调早于 Configuration 更新，延迟一拍再读取方向 */
    private var displayListenerRegistered: Boolean = false

    @Volatile
    private var lastDisplayLandscape: Boolean? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            mainHandler.postDelayed({
                val sample = tracked.firstOrNull()?.ref?.get() ?: return@postDelayed
                val landscape = isLandscape(sample)
                if (lastDisplayLandscape == landscape) return@postDelayed
                lastDisplayLandscape = landscape
                reapplyOrientation("displayChanged")
            }, 250)
        }
    }

    override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        isEnabled: () -> Boolean,
    ) {
        if (attached) return
        attached = true
        this.isEnabled = isEnabled

        val batteryCls = loadClass(hostClassLoader, BATTERY_VIEW_CLASS)
        val indicatorCls = loadClass(hostClassLoader, INDICATOR_CLASS)
        if (batteryCls == null && indicatorCls == null) {
            log(Log.WARN, "battery views not found, skip")
            return
        }

        // 构造完成即登记：新实例在首次显示前就被隐藏
        listOfNotNull(batteryCls, indicatorCls).forEach { cls ->
            runCatching {
                PolicyReflect.hookConstructors(xposed, hostClassLoader, cls.name, TAG) { instance ->
                    (instance as? View)?.let(::track)
                }
            }.onFailure { log(Log.WARN, "hook ${cls.name} constructors failed", it) }
        }

        // 电量容器根视图的可见性（状态栏 / 锁屏切换、极简模式、灵动岛等）
        batteryCls?.declaredMethods
            ?.firstOrNull { it.name == VISIBILITY_METHOD && it.parameterTypes.size == 2 }
            ?.let { method ->
                runCatching {
                    xposed.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(object : XposedInterface.Hooker {
                            override fun intercept(chain: XposedInterface.Chain): Any? {
                                val result = try {
                                    chain.proceed()
                                } catch (_: Throwable) {
                                    null
                                }
                                try {
                                    (chain.getThisObject() as? View)?.let(::onHostVisibility)
                                } catch (t: Throwable) {
                                    log(Log.WARN, "apply battery visibility failed", t)
                                }
                                return result
                            }
                        })
                    log(Log.INFO, "hooked ${method.name}")
                }.onFailure { log(Log.WARN, "hook ${method.name} failed", it) }
            }

        // 细条电量图标由内部刷新方法统一控制可见性
        indicatorCls?.declaredMethods
            ?.filter { method ->
                method.parameterTypes.isEmpty() &&
                    method.returnType == Void.TYPE &&
                    method.name.contains(UPDATE_HINT, ignoreCase = true)
            }
            ?.forEach { method ->
                runCatching {
                    xposed.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(object : XposedInterface.Hooker {
                            override fun intercept(chain: XposedInterface.Chain): Any? {
                                val result = try {
                                    chain.proceed()
                                } catch (_: Throwable) {
                                    null
                                }
                                try {
                                    (chain.getThisObject() as? View)?.let(::onHostVisibility)
                                } catch (t: Throwable) {
                                    log(Log.WARN, "apply indicator visibility failed", t)
                                }
                                return result
                            }
                        })
                    log(Log.INFO, "hooked ${method.name}")
                }.onFailure { log(Log.WARN, "hook ${method.name} failed", it) }
            }

        // 旋转时的方向变化：宿主 ConfigurationListener + View 回调 + DisplayManager 三重兜底
        batteryCls?.let { hookHostConfigChanged(xposed, it) }
        hookViewConfigurationChanged(xposed)
    }

    /** MiuiBatteryMeterView 作为 ConfigurationListener 会收到 onConfigChanged */
    private fun hookHostConfigChanged(xposed: XposedInterface, cls: Class<*>) {
        val method = cls.declaredMethods.firstOrNull {
            it.name == HOST_CONFIG_METHOD && it.parameterTypes.size == 1
        } ?: run {
            log(Log.WARN, "method not found: $HOST_CONFIG_METHOD/1")
            return
        }

        runCatching {
            xposed.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val result = try {
                            chain.proceed()
                        } catch (_: Throwable) {
                            null
                        }
                        try {
                            val view = chain.getThisObject() as? View
                            val config = chain.getArg(0) as? Configuration
                            if (view != null && config != null) {
                                onConfigurationEvent(view, config, HOST_CONFIG_METHOD)
                            }
                        } catch (t: Throwable) {
                            log(Log.WARN, "apply on host config changed failed", t)
                        }
                        return result
                    }
                })
            log(Log.INFO, "hooked $HOST_CONFIG_METHOD")
        }.onFailure { log(Log.WARN, "hook $HOST_CONFIG_METHOD failed", it) }
    }

    /** 监听 Framework 的 View#onConfigurationChanged，只处理已登记的电池视图 */
    private fun hookViewConfigurationChanged(xposed: XposedInterface) {
        val method = runCatching {
            View::class.java.getDeclaredMethod(
                CONFIG_METHOD,
                Configuration::class.java,
            )
        }.getOrNull() ?: run {
            log(Log.WARN, "View#$CONFIG_METHOD not found, skip")
            return
        }

        runCatching {
            xposed.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val result = try {
                            chain.proceed()
                        } catch (_: Throwable) {
                            null
                        }
                        try {
                            val view = chain.getThisObject() as? View
                            val config = chain.getArg(0) as? Configuration
                            if (view != null && config != null) {
                                onViewConfigurationChanged(view, config)
                            }
                        } catch (t: Throwable) {
                            log(Log.WARN, "apply on configuration changed failed", t)
                        }
                        return result
                    }
                })
            log(Log.INFO, "hooked View#$CONFIG_METHOD")
        }.onFailure { log(Log.WARN, "hook View#$CONFIG_METHOD failed", it) }
    }

    private fun onViewConfigurationChanged(view: View, config: Configuration) {
        onConfigurationEvent(view, config, CONFIG_METHOD)
    }

    private fun onConfigurationEvent(view: View, config: Configuration, source: String) {
        val entry = tracked.firstOrNull { it.ref.get() === view } ?: return
        val enabled = isEnabled()
        val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        log(
            Log.DEBUG,
            "$source: ${view.javaClass.simpleName} landscape=$landscape " +
                "host=${entry.hostVisibility} cur=${view.visibility} enabled=$enabled",
        )
        if (!enabled) return
        applyVisibility(view, if (landscape) entry.hostVisibility else View.GONE)
    }

    private fun reapplyOrientation(source: String) {
        val enabled = isEnabled()
        tracked.toList().forEach { entry ->
            val view = entry.ref.get()
            if (view == null) {
                tracked.remove(entry)
                return@forEach
            }
            val landscape = isLandscape(view)
            log(
                Log.DEBUG,
                "$source: ${view.javaClass.simpleName} landscape=$landscape " +
                    "host=${entry.hostVisibility} cur=${view.visibility} enabled=$enabled",
            )
            if (enabled) {
                runCatching { applyVisibility(view, if (landscape) entry.hostVisibility else View.GONE) }
                    .onFailure { log(Log.WARN, "apply on display changed failed", it) }
            }
        }
    }

    override fun onToggleChanged() {
        val enabled = isEnabled()
        log(Log.INFO, "onToggleChanged: enabled=$enabled")
        // CopyOnWriteArrayList 的迭代器不支持 remove，用快照遍历 + 显式移除
        tracked.toList().forEach { entry ->
            val view = entry.ref.get()
            if (view == null) {
                tracked.remove(entry)
                return@forEach
            }
            val target = if (enabled && !isLandscape(view)) View.GONE else entry.hostVisibility
            runCatching { applyVisibility(view, target) }
                .onFailure { log(Log.WARN, "apply on toggle failed", it) }
        }
    }

    /** 宿主刚更新完可见性：记录其期望值，再按开关与方向覆盖 */
    private fun onHostVisibility(view: View) {
        val entry = track(view, applyNow = false)
        if (forcing.get() == true) return
        // 部分宿主分支会提前返回、不改可见性，此时读到的是本策略写入的值，不能当成宿主期望
        if (view.visibility != entry.selfVisibility) {
            entry.hostVisibility = view.visibility
        }
        if (isEnabled() && !isLandscape(view)) {
            applyVisibility(view, View.GONE)
        }
    }

    private fun applyVisibility(view: View, target: Int) {
        if (view.visibility == target) return
        val entry = tracked.firstOrNull { it.ref.get() === view }
        entry?.selfVisibility = target
        forcing.set(true)
        try {
            view.visibility = target
        } finally {
            forcing.set(false)
        }
        log(
            Log.DEBUG,
            "battery view visibility -> $target (${view.javaClass.simpleName})",
        )
    }

    private fun track(view: View, applyNow: Boolean = true): TrackedView {
        val existing = tracked.firstOrNull { it.ref.get() === view }
        if (existing != null) return existing
        val entry = TrackedView(WeakReference(view), view.visibility)
        tracked.add(entry)
        registerDisplayListener(view)
        if (applyNow && isEnabled() && !isLandscape(view)) {
            applyVisibility(view, View.GONE)
        }
        return entry
    }

    private fun registerDisplayListener(view: View) {
        if (displayListenerRegistered) return
        displayListenerRegistered = true
        runCatching {
            val manager = view.context.getSystemService(DisplayManager::class.java)
            if (manager != null) {
                manager.registerDisplayListener(displayListener, mainHandler)
            } else {
                displayListenerRegistered = false
            }
        }.onFailure {
            displayListenerRegistered = false
            log(Log.WARN, "register display listener failed", it)
        }
    }

    private fun isLandscape(view: View): Boolean =
        view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun loadClass(hostClassLoader: ClassLoader, className: String): Class<*>? =
        runCatching { Class.forName(className, false, hostClassLoader) }.getOrNull()

    private fun log(priority: Int, message: String, t: Throwable? = null) =
        PolicyReflect.log(TAG, priority, "$name: $message", t)
}
