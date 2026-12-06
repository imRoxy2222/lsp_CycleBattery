package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ColorOS 15/16/17（OPPO / OnePlus / realme）配色适配。
 *
 * 背景明暗来源：`DarkIconDispatcherImpl#mDarkIntensity`。
 * ColorOS 的状态栏图标黑白由该值驱动（`setIconsDark(true)` → 1.0f），
 * 语义与 Flyme 一致：`darkIntensity > 0.5f` 表示浅色背景（图标需变深），
 * 反之为深色背景。反编译确认字段名在各 ColorOS 版本稳定。
 *
 * 省电模式来源：标准 `PowerManager.isPowerSaveMode()` + `ACTION_POWER_SAVE_MODE_CHANGED`，
 * 只在拿到 Application 上下文后注册。
 *
 * 通过 Hook 构造函数捕获 `DarkIconDispatcherImpl` 实例，主线程定时轮询
 * `mDarkIntensity`，只在背景明暗变化时回调；任何一步失败都静默降级为
 * “无法判断”，电量环回退到通用颜色。
 */
class ColorOSRingColorScheme : RingColorScheme {

    companion object {
        private const val TAG = "CycleBattery"

        private const val DARK_ICON_DISPATCHER =
            "com.android.systemui.statusbar.phone.DarkIconDispatcherImpl"

        private const val FIELD_DARK_INTENSITY = "mDarkIntensity"

        private const val POLL_INTERVAL_MS = 250L

        /** darkIntensity 高于此值表示浅色背景（与 Flyme / AOSP 的判定一致） */
        private const val LIGHT_BACKGROUND_THRESHOLD = 0.5f
    }

    override val name: String = "ColorOS-ColorScheme"

    private var onChanged: (() -> Unit)? = null

    private val handler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /** 已捕获的状态栏明暗分发器（弱引用，避免影响 SystemUI 回收） */
    private val dispatchers = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 上一次计算出的背景明暗，用于只在变化时回调 */
    private var lastDarkBackground: Boolean? = null

    @Volatile
    private var powerSaveMode: Boolean = false

    private var attached: Boolean = false

    private var contextRegistered: Boolean = false

    override fun attach(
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

    @Suppress("UnspecifiedRegisterReceiverFlag")
    override fun onContextAvailable(context: Context, onChanged: () -> Unit) {
        this.onChanged = onChanged
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        powerSaveMode = powerManager?.isPowerSaveMode ?: false
        if (contextRegistered) return
        contextRegistered = true
        runCatching {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    try {
                        powerSaveMode = readPowerSaveMode(context)
                        onChanged?.invoke()
                    } catch (_: Throwable) {
                    }
                }
            }
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        }.onFailure { logMsg(Log.WARN, "register power save receiver failed", it) }
        onChanged()
    }

    override fun currentEnvironment(): RingColorEnvironment = RingColorEnvironment(
        darkBackground = readDarkBackground(),
        powerSaveMode = powerSaveMode,
    )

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

    private fun readPowerSaveMode(context: Context?): Boolean {
        if (context == null) return powerSaveMode
        return runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode
        }.getOrNull() ?: false
    }

    private fun logMsg(priority: Int, message: String, t: Throwable? = null) =
        log(TAG, priority, "$name: $message", t)
}
