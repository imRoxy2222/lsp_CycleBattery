package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide

import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.util.Log
import android.view.View
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ColorOS 17 电池图标自动隐藏。
 *
 * 状态栏 / 锁屏电量区域的根视图是 `StatBatteryMeterView`（id `battery`），
 * 控制中心头部的同类视图 id 为 `batteryRemainingIcon`，这里只处理前者。
 *
 * 竖屏时把根视图置为 GONE，由摄像头周围的环形电量替代；横屏时恢复宿主原本的
 * 可见性，让用户在横屏（电量环不绘制）也能看到系统电量。宿主通过
 * `disable(boolean)` / `onHiddenChanged(...)` 维护根视图可见性，这里在其后接管
 * 并记录宿主期望值；屏幕方向变化时按当前方向重新应用。
 */
class ColorOSBatteryIconAutoHidePolicy : StatusBarHidePolicy {

    companion object {
        private const val TAG = "CycleBattery"

        private const val BATTERY_VIEW_CLASS =
            "com.oplus.systemui.statusbar.pipeline.battery.ui.view.StatBatteryMeterView"

        /** 状态栏 / 锁屏电量区域根视图的 id 名（控制中心头部为 batteryRemainingIcon） */
        private const val BATTERY_VIEW_ID_NAME = "battery"

        /** Framework 方法名不会被 R8 重命名 */
        private const val FINISH_INFLATE_METHOD = "onFinishInflate"
        private const val CONFIG_CHANGED_METHOD = "onConfigurationChanged"

        /** 宿主内部维护根视图可见性的方法名 */
        private const val DISABLE_METHOD = "disable"
        private const val HIDDEN_CHANGED_METHOD = "onHiddenChanged"
    }

    override val name: String = "ColorOS-AutoHideBatteryIcon"

    override val feature: HideFeature = HideFeatures.COLOROS_AUTO_HIDE_BATTERY_ICON

    private lateinit var isEnabled: () -> Boolean

    private var attached: Boolean = false

    /** 已登记的电池视图（弱引用）、宿主期望的可见性、以及本策略最近写入的可见性 */
    private class TrackedView(
        val ref: WeakReference<View>,
        @Volatile var hostVisibility: Int,
        @Volatile var selfVisibility: Int = View.NO_ID,
    )

    private val tracked = CopyOnWriteArrayList<TrackedView>()

    /** 正在由本策略改写可见性，用于忽略自身触发的回调 */
    private val forcing = ThreadLocal.withInitial { false }

    /** 应用级配置回调只需注册一次（与具体视图实例无关） */
    private var configCallbacksRegistered: Boolean = false

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            val landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
            tracked.toList().forEach { entry ->
                val view = entry.ref.get()
                if (view == null) {
                    tracked.remove(entry)
                    return@forEach
                }
                runCatching { applyVisibility(view, entry, landscape) }
                    .onFailure { log(Log.WARN, "apply on config change failed", it) }
            }
        }

        override fun onLowMemory() = Unit
    }

    override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        isEnabled: () -> Boolean,
    ) {
        if (attached) return
        attached = true
        this.isEnabled = isEnabled

        val cls = runCatching { Class.forName(BATTERY_VIEW_CLASS, false, hostClassLoader) }.getOrNull()
        if (cls == null) {
            log(Log.WARN, "battery view class not found, skip")
            return
        }

        // 布局完成即登记，并立即按当前方向决定是否隐藏
        hookVisibilityMethod(xposed, cls, FINISH_INFLATE_METHOD, 0)
        // 宿主刷新根视图可见性的两个入口
        hookVisibilityMethod(xposed, cls, DISABLE_METHOD, 1)
        hookVisibilityMethod(xposed, cls, HIDDEN_CHANGED_METHOD, 2)
        // 视图级方向变化回调（作为应用级 ComponentCallbacks 的兜底）
        hookConfigurationChanged(xposed, cls)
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
            runCatching { applyVisibility(view, entry) }
                .onFailure { log(Log.WARN, "apply on toggle failed", it) }
        }
    }

    private fun hookVisibilityMethod(
        xposed: XposedInterface,
        cls: Class<*>,
        methodName: String,
        parameterCount: Int,
    ) {
        val method = cls.declaredMethods.firstOrNull {
            it.name == methodName && it.parameterTypes.size == parameterCount
        } ?: run {
            log(Log.WARN, "method not found: $methodName/$parameterCount")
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
                            (chain.getThisObject() as? View)?.let(::onHostVisibility)
                        } catch (t: Throwable) {
                            log(Log.WARN, "apply battery visibility failed", t)
                        }
                        return result
                    }
                })
            log(Log.INFO, "hooked $methodName")
        }.onFailure { log(Log.WARN, "hook $methodName failed", it) }
    }

    /** 视图级方向变化：按新配置重新应用（GONE 的视图可能收不到，另有应用级回调兜底） */
    private fun hookConfigurationChanged(xposed: XposedInterface, cls: Class<*>) {
        val method = cls.declaredMethods.firstOrNull {
            it.name == CONFIG_CHANGED_METHOD && it.parameterTypes.size == 1
        } ?: run {
            log(Log.WARN, "method not found: $CONFIG_CHANGED_METHOD/1")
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
                                onConfigurationChanged(view, config)
                            }
                        } catch (t: Throwable) {
                            log(Log.WARN, "apply on configuration changed failed", t)
                        }
                        return result
                    }
                })
            log(Log.INFO, "hooked $CONFIG_CHANGED_METHOD")
        }.onFailure { log(Log.WARN, "hook $CONFIG_CHANGED_METHOD failed", it) }
    }

    private fun onConfigurationChanged(view: View, config: Configuration) {
        val entry = track(view) ?: return
        applyVisibility(view, entry, config.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    /** 宿主刚更新完可见性：记录其期望值，再按开关与方向覆盖 */
    private fun onHostVisibility(view: View) {
        val entry = track(view) ?: return
        if (forcing.get() == true) return
        // 宿主某些分支会提前返回、不改可见性，此时读到的仍是本策略写入的值，不能当作宿主期望
        if (view.visibility != entry.selfVisibility) {
            entry.hostVisibility = view.visibility
        }
        applyVisibility(view, entry)
    }

    private fun applyVisibility(
        view: View,
        entry: TrackedView,
        landscape: Boolean = isLandscape(view),
    ) {
        val enabled = isEnabled()
        val target = if (enabled && !landscape) View.GONE else entry.hostVisibility
        if (view.visibility == target) return

        entry.selfVisibility = target
        forcing.set(true)
        try {
            view.visibility = target
        } finally {
            forcing.set(false)
        }
        log(
            Log.DEBUG,
            "battery view visibility -> $target (enabled=$enabled, landscape=$landscape)",
        )
    }

    private fun track(view: View): TrackedView? {
        if (!isTarget(view)) return null
        val existing = tracked.firstOrNull { it.ref.get() === view }
        if (existing != null) return existing

        registerConfigCallbacks(view)
        val entry = TrackedView(WeakReference(view), view.visibility)
        tracked.add(entry)
        return entry
    }

    /** 只处理状态栏 / 锁屏的电池根视图，避免影响控制中心头部的电池图标 */
    private fun isTarget(view: View): Boolean {
        if (view.id == View.NO_ID) return false
        return runCatching {
            view.resources.getResourceEntryName(view.id) == BATTERY_VIEW_ID_NAME
        }.getOrDefault(false)
    }

    private fun registerConfigCallbacks(view: View) {
        if (configCallbacksRegistered) return
        configCallbacksRegistered = true
        runCatching {
            view.context.applicationContext.registerComponentCallbacks(configCallbacks)
        }.onFailure {
            configCallbacksRegistered = false
            log(Log.WARN, "register config callbacks failed", it)
        }
    }

    private fun isLandscape(view: View): Boolean =
        view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun log(priority: Int, message: String, t: Throwable? = null) =
        PolicyReflect.log(TAG, priority, "$name: $message", t)
}
