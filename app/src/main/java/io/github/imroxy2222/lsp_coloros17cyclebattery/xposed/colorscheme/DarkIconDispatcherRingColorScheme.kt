package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 基于 AOSP `DarkIconDispatcherImpl` 的配色适配基类。
 *
 * ColorOS 与 Flyme 都使用 `com.android.systemui.statusbar.phone.DarkIconDispatcherImpl`，
 * 并通过 `mDarkIntensity` 表示状态栏背景明暗：
 * `darkIntensity > 0.5` 表示浅色背景（图标需变深），反之表示深色背景。
 *
 * 子类只需提供厂商自己的省电模式读取与监听方式。
 */
abstract class DarkIconDispatcherRingColorScheme(
    override val name: String,
) : RingColorScheme {

    companion object {
        private const val TAG = "CycleBattery"

        private const val DARK_ICON_DISPATCHER =
            "com.android.systemui.statusbar.phone.DarkIconDispatcherImpl"

        private const val FIELD_DARK_INTENSITY = "mDarkIntensity"

        private const val POLL_INTERVAL_MS = 250L

        /** darkIntensity 高于此值表示浅色背景（与 Flyme / AOSP 的判定一致） */
        private const val LIGHT_BACKGROUND_THRESHOLD = 0.5f
    }

    private var onChanged: (() -> Unit)? = null

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /** 已捕获的状态栏明暗分发器（弱引用，避免影响 SystemUI 回收） */
    private val dispatchers = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 上一次计算出的背景明暗，用于只在变化时回调 */
    private var lastDarkBackground: Boolean? = null

    @Volatile
    protected var powerSaveMode: Boolean = false
        private set

    private var attached: Boolean = false

    private var contextRegistered: Boolean = false

    final override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        onChanged: () -> Unit,
    ) {
        if (attached) return
        attached = true
        this.onChanged = onChanged

        hookConstructors(xposed, hostClassLoader, DARK_ICON_DISPATCHER, TAG) { dispatcher ->
            dispatchers.add(WeakReference(dispatcher))
            logMsg(Log.INFO, "captured dark icon dispatcher: ${dispatcher.javaClass.name}")
        }

        runCatching { handler.postDelayed(pollRunnable, POLL_INTERVAL_MS) }
            .onFailure { logMsg(Log.WARN, "start polling failed", it) }
    }

    final override fun onContextAvailable(context: Context, onChanged: () -> Unit) {
        this.onChanged = onChanged
        powerSaveMode = readPowerSaveMode(context)
        if (contextRegistered) return
        contextRegistered = true
        runCatching { registerPowerSaveObserver(context, onChanged) }
            .onFailure { logMsg(Log.WARN, "register power save observer failed", it) }
        onChanged()
    }

    final override fun currentEnvironment(): RingColorEnvironment = RingColorEnvironment(
        darkBackground = readDarkBackground(),
        powerSaveMode = powerSaveMode,
    )

    /** 读取厂商的省电模式状态；context 为空时返回当前缓存值 */
    protected abstract fun readPowerSaveMode(context: Context?): Boolean

    /** 注册厂商的省电模式变化监听 */
    protected abstract fun registerPowerSaveObserver(
        context: Context,
        onChanged: () -> Unit,
    )

    /** 子类监听回调里更新省电模式，并只在变化时通知 MainHook */
    protected fun setPowerSaveMode(value: Boolean, onChanged: () -> Unit) {
        if (powerSaveMode == value) return
        powerSaveMode = value
        onChanged()
    }

    /** 轮询状态栏背景明暗，仅在变化时通知 MainHook */
    private val pollRunnable = object : Runnable {
        override fun run() {
            try {
                val dark = readDarkBackground()
                if (dark != lastDarkBackground) {
                    lastDarkBackground = dark
                    logMsg(Log.INFO, "background dark changed, dark = $dark")
                    onChanged?.invoke()
                }
            } catch (_: Throwable) {
                // 轮询内部任何异常都不能影响 SystemUI
            }
            try {
                handler.postDelayed(this, POLL_INTERVAL_MS)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * 读取背景明暗。多个显示器各有一个分发器，取第一个能读到强度的实例
     * （主显示器最先构造）。返回 null 表示暂无可判断的实例。
     */
    private fun readDarkBackground(): Boolean? {
        val iterator = dispatchers.iterator()
        while (iterator.hasNext()) {
            val dispatcher = iterator.next().get()
            if (dispatcher == null) {
                iterator.remove()
                continue
            }
            val intensity = (readField(dispatcher, FIELD_DARK_INTENSITY) as? Number)?.toFloat()
                ?: continue
            // darkIntensity 高 = 图标变深 = 背景为浅色
            return intensity <= LIGHT_BACKGROUND_THRESHOLD
        }
        return null
    }

    private fun logMsg(priority: Int, message: String, t: Throwable? = null) =
        log(TAG, priority, "$name: $message", t)
}
