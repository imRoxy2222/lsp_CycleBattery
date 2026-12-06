package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide

import android.util.Log
import android.view.View
import android.widget.ImageView
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ColorOS 17 充电闪电图标隐藏。
 *
 * 充电图标由 `StatBatteryMeterView` 内的 ImageView（id `battery_charge_icon`）承载，
 * 每次充电状态 / 样式变化时由 `BatteryViewBinder.bind$updateChargingView(ImageView,
 * StatBatteryMeterView, ChargeIcon)` 统一刷新可见性与图标。该入口同时覆盖
 * 状态栏、锁屏、控制中心三处电量视图。
 *
 * 这里 Hook 上述静态方法：先放行宿主逻辑，再按开关把图标改为 GONE；同时记录
 * 控件与最近一次 `ChargeIcon.isVisible`，开关关闭后可立即恢复，无需等下一次刷新。
 * 类 / 方法不存在时静默跳过，不影响其他功能。
 */
class ColorOSChargingIconHidePolicy : StatusBarHidePolicy {

    companion object {
        private const val TAG = "CycleBattery"

        private const val BINDER_CLASS =
            "com.oplus.systemui.statusbar.pipeline.battery.ui.binder.BatteryViewBinder"

        private const val METHOD_NAME = "bind\$updateChargingView"

        /** R8 调整方法名时的模糊匹配片段 */
        private const val METHOD_HINT = "updateChargingView"

        private const val CHARGE_VISIBLE = "isVisible"
    }

    override val name: String = "ColorOS-HideChargingIcon"

    override val feature: HideFeature = HideFeatures.COLOROS_CHARGING_ICON

    private var isEnabled: (() -> Boolean)? = null

    private var attached: Boolean = false

    /** 已绑定的充电图标（弱引用，避免影响 SystemUI 回收）及最近一次显示状态 */
    private class TrackedIcon(
        val ref: WeakReference<ImageView>,
        @Volatile var chargeVisible: Boolean,
    )

    private val tracked = CopyOnWriteArrayList<TrackedIcon>()

    override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        isEnabled: () -> Boolean,
    ) {
        if (attached) return
        attached = true
        this.isEnabled = isEnabled

        val cls = runCatching { Class.forName(BINDER_CLASS, false, hostClassLoader) }.getOrNull()
        if (cls == null) {
            log(Log.WARN, "binder class not found, skip")
            return
        }
        val method = cls.declaredMethods.firstOrNull {
            it.name == METHOD_NAME && it.parameterTypes.size == 3
        } ?: cls.declaredMethods.firstOrNull {
            it.name.contains(METHOD_HINT) && it.parameterTypes.size == 3
        }
        if (method == null) {
            log(Log.WARN, "charging icon binder method not found, skip")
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
                            val icon = chain.getArg(0) as? ImageView
                            if (icon != null) {
                                val chargeVisible = readChargeVisible(chain.getArg(2))
                                track(icon, chargeVisible)
                                applyVisibility(icon, chargeVisible, isEnabled?.invoke() == true)
                            }
                        } catch (t: Throwable) {
                            // 隐藏逻辑异常不能影响宿主充电图标刷新
                            log(Log.WARN, "apply charging icon state failed", t)
                        }
                        return result
                    }
                })
            log(Log.INFO, "hooked ${method.name}")
        }.onFailure { log(Log.WARN, "hook charging icon binder failed", it) }
    }

    override fun onToggleChanged() {
        val enabled = isEnabled?.invoke() == true
        log(Log.INFO, "onToggleChanged: enabled=$enabled")
        // CopyOnWriteArrayList 的迭代器不支持 remove，用快照遍历 + 显式移除
        tracked.toList().forEach { entry ->
            val icon = entry.ref.get()
            if (icon == null) {
                tracked.remove(entry)
                return@forEach
            }
            runCatching { applyVisibility(icon, entry.chargeVisible, enabled) }
                .onFailure { log(Log.WARN, "apply on toggle failed", it) }
        }
    }

    private fun applyVisibility(icon: ImageView, chargeVisible: Boolean, enabled: Boolean) {
        val target = when {
            enabled -> View.GONE
            chargeVisible -> View.VISIBLE
            else -> View.GONE
        }
        if (icon.visibility != target) {
            icon.visibility = target
            log(Log.DEBUG, "charging icon visibility -> $target (enabled=$enabled, chargeVisible=$chargeVisible)")
        }
    }

    private fun track(icon: ImageView, chargeVisible: Boolean) {
        val existing = tracked.firstOrNull { it.ref.get() === icon }
        if (existing != null) {
            existing.chargeVisible = chargeVisible
            return
        }
        tracked.add(TrackedIcon(WeakReference(icon), chargeVisible))
    }

    /** 读取 ChargeIcon.isVisible；Kotlin val 反编译后可能是方法或字段 */
    private fun readChargeVisible(chargeIcon: Any?): Boolean {
        if (chargeIcon == null) return false
        return PolicyReflect.invokeBoolean(chargeIcon, CHARGE_VISIBLE)
            ?: PolicyReflect.readField(chargeIcon, CHARGE_VISIBLE) as? Boolean
            ?: false
    }

    private fun log(priority: Int, message: String, t: Throwable? = null) =
        PolicyReflect.log(TAG, priority, "$name: $message", t)
}
