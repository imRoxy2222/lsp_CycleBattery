package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed

import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.SharedPreferences
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import dalvik.system.PathClassLoader
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme.RingColorEnvironment
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme.RingColorScheme
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme.RingColorSchemes
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.compat.CutoutCompat
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide.HidePolicies
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide.StatusBarHidePolicy
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Method

/**
 * 模块入口（libxposed API 102，META-INF/xposed/java_init.list 注册）。
 *
 * 作用域（META-INF/xposed/scope.list + module.prop 的 staticScope=true）被静态锁定为
 * com.android.systemui，用户无法在 LSPosed 中勾选其他应用。
 *
 * 实现方式：对宿主的依赖收敛到**唯一一个 AOSP 上游类**上：
 *  - Hook 1：框架 Instrumentation#callApplicationOnCreate（永不混淆），
 *    在 SystemUI 进程内拿到 Application 上下文和启动时机。
 *  - Hook 2：com.android.systemui.statusbar.CommandQueue#setTopAppHidesStatusBar(boolean)
 *    —— CommandQueue 是 AOSP 上游代码（非 ColorOS 私有），system_server 在
 *    顶部应用请求隐藏状态栏（沉浸式全屏：相册看图、视频、阅读等）时推送此回调。
 *    电量环随之隐藏，状态栏恢复时恢复显示。
 *  - 随后在 SystemUI 进程内通过 WindowManager 添加一个**仅覆盖摄像头切孔周围**的
 *    小尺寸透明窗口（TYPE_STATUS_BAR_SUB_PANEL），由 CameraRingView 在窗口中心绘制电量环。
 *    不用全屏窗口：部分 ROM（如 HyperOS）会忽略 FLAG_NOT_TOUCHABLE，全屏窗口会吃掉
 *    导航栏与状态栏之外的所有触摸；小窗口即使被误判为可触摸，也只影响摄像头附近。
 *  - 隐藏系统电池图标请使用 ColorOS 自带的设置项，其他状态栏图标会自然补位。
 *
 * 该方案不需要 DexKit；Hook 设置 ExceptionMode.PROTECTIVE 并逐层 try-catch，
 * 保证 SystemUI 不崩溃。
 */
class MainHook : XposedModule() {

    companion object {
        private const val TAG = "CycleBattery"
        private const val TARGET_PACKAGE = "com.android.systemui"

        /** 模块自绘视图类（由模块 dex 经 PathClassLoader 加载） */
        private const val RING_VIEW_CLASS =
            "io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.CameraRingView"

        /** AOSP 上游的 SystemUI CommandQueue（非 ColorOS 私有），承载沉浸式状态回调 */
        private const val COMMAND_QUEUE_CLASS = "com.android.systemui.statusbar.CommandQueue"

        /** 悬浮窗在电量环外径之外额外留出的总边距（dp） */
        private const val OVERLAY_PADDING_DP = 8f
    }

    private val prefs: SharedPreferences by lazy {
        getRemotePreferences(BatteryConfig.PREF_GROUP)
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** 模块 dex 中的 CameraRingView 类及其反射方法（加载时解析一次） */
    private var ringViewClass: Class<*>? = null
    private var ringApplyConfig: Method? = null
    private var ringSetTopAppHides: Method? = null
    private var ringSetPolicyHidden: Method? = null
    private var ringSetColorEnvironment: Method? = null

    /** 系统内部窗口类型（反射读取一次，失败回退到应用悬浮窗类型） */
    private val statusBarSubPanelType: Int by lazy {
        runCatching {
            WindowManager.LayoutParams::class.java
                .getField("TYPE_STATUS_BAR_SUB_PANEL")
                .getInt(null)
        }.getOrDefault(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
    }

    /** 配置变化监听器（需强引用：RemotePreferences 内部用 WeakHashMap 保存监听器） */
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == BatteryConfig.KEY_RESTART_SYSTEMUI) {
            log(Log.INFO, TAG, "restart systemui requested, killing SystemUI process")
            // 模块运行在 SystemUI 进程内，结束自身进程即可；系统会自动重新拉起
            Process.killProcess(Process.myPid())
            return@OnSharedPreferenceChangeListener
        }
        appContext?.let(::syncOverlay)
        refreshHidePolicies(key)
    }

    /** SystemUI Application 上下文（Application onCreate 后可用） */
    private var appContext: Context? = null

    /** 当前已添加的悬浮窗视图 */
    private var overlayView: View? = null

    /** 宿主（SystemUI）类加载器，用于解析 CommandQueue */
    private var hostClassLoader: ClassLoader? = null

    /** 最近一次收到的"顶部应用隐藏状态栏"状态（悬浮窗重建时回放） */
    @Volatile
    private var lastTopAppHidesStatusBar: Boolean = false

    /** 当前机型适配的可见性策略（空表示仅全屏时隐藏） */
    private var visibilityPolicies: List<RingVisibilityPolicy> = emptyList()

    /** 当前机型适配的配色方案（空表示使用通用四色，不随背景明暗变色） */
    private var colorScheme: RingColorScheme? = null

    /** 当前机型适配的状态栏元素隐藏策略 */
    private var hidePolicies: List<StatusBarHidePolicy> = emptyList()

    /** 按策略当前是否应隐藏电量环（悬浮窗重建时回放） */
    @Volatile
    private var policyHidden: Boolean = false

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        super.onModuleLoaded(param)
        log(Log.INFO, TAG, "module loaded, process=${param.processName}")
    }

    // defaultClassLoader 是 libxposed 提供的宿主类加载器，Lint 误判为 Android 29 API
    @SuppressLint("NewApi")
    override fun onPackageLoaded(param: PackageLoadedParam) {
        super.onPackageLoaded(param)
        if (param.packageName != TARGET_PACKAGE) return
        try {
            val moduleInfo = moduleApplicationInfo
            // 模块 APK 的类加载器（父加载器指向宿主，便于将来解析宿主类）
            val moduleCl = PathClassLoader(
                moduleInfo.sourceDir,
                moduleInfo.nativeLibraryDir,
                param.defaultClassLoader,
            )
            val cls = try {
                moduleCl.loadClass(RING_VIEW_CLASS)
            } catch (t: Throwable) {
                log(Log.ERROR, TAG, "cannot load CameraRingView from module apk", t)
                return
            }
            ringViewClass = cls
            cacheRingMethods(cls)

            registerPrefsListener()
            hostClassLoader = param.defaultClassLoader
            attachVisibilityPolicies(param.defaultClassLoader)
            attachColorScheme(param.defaultClassLoader)
            attachHidePolicies(param.defaultClassLoader)
            hookApplicationCreate()
            hookCommandQueueTopAppHides()
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "hookSystemUI failed", t)
        }
    }

    /** 解析 CameraRingView 的反射方法，避免每次推送配置/状态时重复查找 */
    private fun cacheRingMethods(cls: Class<*>) {
        ringSetTopAppHides = runCatching {
            cls.getMethod("setTopAppHidesStatusBar", Boolean::class.javaPrimitiveType)
        }.getOrNull()
        ringSetPolicyHidden = runCatching {
            cls.getMethod("setPolicyHidden", Boolean::class.javaPrimitiveType)
        }.getOrNull()
        ringSetColorEnvironment = runCatching {
            cls.getMethod(
                "setColorEnvironment",
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            )
        }.getOrNull()
        ringApplyConfig = runCatching {
            cls.getMethod(
                "applyConfig",
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        }.getOrNull()
    }

    // ------------------------------------------------------------------
    // Hook：SystemUI Application 创建完成（拿到上下文的启动时机）
    // ------------------------------------------------------------------

    private fun hookApplicationCreate() {
        try {
            val method = Instrumentation::class.java.getDeclaredMethod(
                "callApplicationOnCreate",
                Application::class.java,
            )
            hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val result = try {
                            chain.proceed()
                        } catch (t: Throwable) {
                            null
                        }
                        try {
                            val app = chain.getArg(0) as? Application
                            if (app != null) {
                                appContext = app.applicationContext
                                attachColorSchemeContext(app.applicationContext)
                                syncOverlay(app.applicationContext)
                            }
                        } catch (t: Throwable) {
                            log(Log.WARN, TAG, "sync overlay failed", t)
                        }
                        return result
                    }
                })
            log(Log.INFO, TAG, "hooked Instrumentation#callApplicationOnCreate")
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "hook application create failed", t)
        }
    }

    // ------------------------------------------------------------------
    // Hook：CommandQueue#setTopAppHidesStatusBar（沉浸式全屏信号）
    // ------------------------------------------------------------------

    /**
     * hook AOSP 上游的 CommandQueue#setTopAppHidesStatusBar(boolean)。
     * system_server 在顶部应用请求隐藏状态栏（顶部全屏应用进入沉浸式）时经 binder
     * 推送该回调，先放行宿主原有逻辑，再把状态推送给 CameraRingView。
     * 失败仅影响"全屏时隐藏电量环"这一增强功能，不影响主体功能。
     */
    private fun hookCommandQueueTopAppHides() {
        try {
            val cl = hostClassLoader
                ?: run {
                    log(Log.WARN, TAG, "host classloader not ready, skip CommandQueue hook")
                    return
                }
            val method = cl.loadClass(COMMAND_QUEUE_CLASS)
                .getDeclaredMethod("setTopAppHidesStatusBar", Boolean::class.javaPrimitiveType)
            hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val result = try {
                            chain.proceed()
                        } catch (t: Throwable) {
                            null
                        }
                        try {
                            val hides = chain.getArg(0) as? Boolean
                            if (hides != null) {
                                lastTopAppHidesStatusBar = hides
                                pushFullscreenState(hides)
                            }
                        } catch (t: Throwable) {
                            log(Log.WARN, TAG, "handle topAppHidesStatusBar failed", t)
                        }
                        return result
                    }
                })
            log(Log.INFO, TAG, "hooked CommandQueue#setTopAppHidesStatusBar")
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "hook CommandQueue failed", t)
        }
    }

    /** 把全屏状态推送到当前悬浮窗（切回主线程） */
    private fun pushFullscreenState(hides: Boolean) {
        mainHandler.post { overlayView?.let { applyFullscreenState(it, hides) } }
    }

    /** 悬浮窗（重新）创建时回放最近一次全屏状态 */
    private fun applyFullscreenState(
        view: View,
        hides: Boolean = lastTopAppHidesStatusBar,
    ) = invokeRingMethod(ringSetTopAppHides, view, "apply fullscreen state failed", hides)

    // ------------------------------------------------------------------
    // 机型可见性策略（RingVisibilityPolicy）
    // ------------------------------------------------------------------

    /**
     * 按机型安装可见性策略。策略在 SystemUI 启动早期安装 Hook，
     * 以便捕获宿主启动阶段创建的胶囊状态对象。
     */
    private fun attachVisibilityPolicies(hostClassLoader: ClassLoader) {
        try {
            val policies = RingVisibilityPolicies.forDevice()
            if (policies.isEmpty()) {
                log(Log.INFO, TAG, "no ring visibility policy for this device")
                return
            }
            policies.forEach { policy ->
                runCatching { policy.attach(this, hostClassLoader) { refreshPolicyHiddenState() } }
                    .onSuccess { log(Log.INFO, TAG, "attached ring visibility policy: ${policy.name}") }
                    .onFailure { log(Log.WARN, TAG, "attach policy ${policy.name} failed", it) }
            }
            visibilityPolicies = policies
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "attach visibility policies failed", t)
        }
    }

    /** 策略状态可能变化：切回主线程重算并推送给悬浮窗 */
    private fun refreshPolicyHiddenState() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            pushPolicyHiddenState()
        } else {
            mainHandler.post { pushPolicyHiddenState() }
        }
    }

    private fun pushPolicyHiddenState() {
        val hide = visibilityPolicies.any { runCatching { it.shouldHide() }.getOrDefault(false) }
        policyHidden = hide
        overlayView?.let { applyPolicyHiddenState(it, hide) }
    }

    /** 悬浮窗（重新）创建时回放当前策略状态 */
    private fun applyPolicyHiddenState(
        view: View,
        hidden: Boolean = policyHidden,
    ) = invokeRingMethod(ringSetPolicyHidden, view, "apply policy hidden state failed", hidden)

    /** 反射调用 CameraRingView 的公开方法，异常内部消化 */
    private fun invokeRingMethod(method: Method?, view: View, errorMessage: String, vararg args: Any?) {
        if (method == null) return
        try {
            method.invoke(view, *args)
        } catch (t: Throwable) {
            log(Log.WARN, TAG, errorMessage, t)
        }
    }

    // ------------------------------------------------------------------
    // 机型配色方案（RingColorScheme）
    // ------------------------------------------------------------------

    /**
     * 按机型安装配色方案。与可见性策略一样，在 SystemUI 启动早期安装 Hook，
     * 以便捕获宿主启动阶段创建的状态栏明暗分发器。
     */
    private fun attachColorScheme(hostClassLoader: ClassLoader) {
        try {
            val scheme = RingColorSchemes.forDevice()
            if (scheme == null) {
                log(Log.INFO, TAG, "no ring color scheme for this device")
                return
            }
            runCatching { scheme.attach(this, hostClassLoader) { refreshColorEnvironment() } }
                .onSuccess {
                    colorScheme = scheme
                    log(Log.INFO, TAG, "attached ring color scheme: ${scheme.name}")
                }
                .onFailure { log(Log.WARN, TAG, "attach color scheme ${scheme.name} failed", it) }
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "attach color scheme failed", t)
        }
    }

    /** Application 上下文可用后，让配色方案注册需要 Context 的监听（如省电模式广播） */
    private fun attachColorSchemeContext(ctx: Context) {
        val scheme = colorScheme ?: return
        runCatching { scheme.onContextAvailable(ctx) { refreshColorEnvironment() } }
            .onFailure { log(Log.WARN, TAG, "attach color scheme context failed", it) }
    }

    /** 配色环境可能变化：切回主线程重算并推送给悬浮窗 */
    private fun refreshColorEnvironment() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            pushColorEnvironment()
        } else {
            mainHandler.post { pushColorEnvironment() }
        }
    }

    private fun pushColorEnvironment() {
        val env = readColorEnvironment() ?: return
        overlayView?.let { applyColorEnvironment(it, env) }
    }

    private fun readColorEnvironment(): RingColorEnvironment? =
        colorScheme?.let { scheme ->
            runCatching { scheme.currentEnvironment() }.getOrNull()
        }

    /** 悬浮窗（重新）创建时回放当前配色环境 */
    private fun applyColorEnvironment(
        view: View,
        env: RingColorEnvironment? = readColorEnvironment(),
    ) {
        if (env == null) return
        invokeRingMethod(
            ringSetColorEnvironment,
            view,
            "apply color environment failed",
            env.darkBackground == true,
            env.powerSaveMode,
        )
    }

    // ------------------------------------------------------------------
    // 状态栏元素隐藏策略（StatusBarHidePolicy）
    // ------------------------------------------------------------------

    /**
     * 按机型安装隐藏策略。策略在 SystemUI 启动早期安装 Hook，
     * 以便在宿主创建电量视图前接管充电图标刷新逻辑。
     */
    private fun attachHidePolicies(hostClassLoader: ClassLoader) {
        try {
            val policies = HidePolicies.forDevice()
            if (policies.isEmpty()) {
                log(Log.INFO, TAG, "no status bar hide policy for this device")
                return
            }
            policies.forEach { policy ->
                runCatching {
                    policy.attach(this, hostClassLoader) {
                        runCatching {
                            BatteryConfig.isHideEnabled(readCfg(), policy.feature.key)
                        }.getOrDefault(false)
                    }
                }
                    .onSuccess { log(Log.INFO, TAG, "attached status bar hide policy: ${policy.name}") }
                    .onFailure { log(Log.WARN, TAG, "attach hide policy ${policy.name} failed", it) }
            }
            hidePolicies = policies
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "attach hide policies failed", t)
        }
    }

    /** 开关变化：切回主线程让对应策略立即恢复 / 重新隐藏已捕获的控件 */
    private fun refreshHidePolicies(changedKey: String?) {
        if (hidePolicies.none { it.feature.key == changedKey }) return
        mainHandler.post {
            hidePolicies.forEach { policy ->
                runCatching { policy.onToggleChanged() }
                    .onFailure {
                        log(Log.WARN, TAG, "refresh hide policy ${policy.name} failed", it)
                    }
            }
        }
    }

    // ------------------------------------------------------------------
    // 悬浮窗管理
    // ------------------------------------------------------------------

    private fun registerPrefsListener() {
        try {
            prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        } catch (t: Throwable) {
            log(Log.WARN, TAG, "register prefs listener failed", t)
        }
    }

    /** 按当前配置同步悬浮窗：开启则创建/更新，关闭则移除 */
    private fun syncOverlay(context: Context) {
        mainHandler.post {
            runCatching { syncOverlayInternal(context.applicationContext) }
                .onFailure { log(Log.WARN, TAG, "sync overlay internal failed", it) }
        }
    }

    private fun syncOverlayInternal(ctx: Context) {
        val cfg = readCfg()
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        if (!cfg.enabled) {
            overlayView?.let { view ->
                try {
                    wm.removeView(view)
                } catch (_: Throwable) {
                }
            }
            overlayView = null
            return
        }

        overlayView?.let { view ->
            applyViewConfig(view, cfg)
            updateOverlayLayout(ctx, view, cfg)
            return
        }

        val cls = ringViewClass ?: return
        val created = try {
            val ctor = cls.getConstructor(Context::class.java)
            ctor.newInstance(ctx) as View
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "create CameraRingView failed", t)
            return
        }

        try {
            wm.addView(created, buildParams(ctx, cfg))
            overlayView = created
            log(Log.INFO, TAG, "camera ring overlay added")
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "addView failed", t)
            return
        }
        applyViewConfig(created, cfg)
        applyFullscreenState(created)
        applyPolicyHiddenState(created)
        applyColorEnvironment(created)
    }

    /** 配置变化后按最新的环大小/偏移重排小窗口 */
    private fun updateOverlayLayout(ctx: Context, view: View, cfg: BatteryConfig.Cfg) {
        try {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.updateViewLayout(view, buildParams(ctx, cfg))
        } catch (t: Throwable) {
            log(Log.WARN, TAG, "update overlay layout failed", t)
        }
    }

    /**
     * 摄像头切孔周围的透明小窗口：
     *  - 类型用系统内部窗口（SystemUI 进程持有 INTERNAL_SYSTEM_WINDOW 权限），
     *    不走 TYPE_APPLICATION_OVERLAY，不占悬浮窗权限、不出现在"显示在应用上层"列表
     *  - 窗口只覆盖电量环绘制区域，避免部分 ROM 忽略 NOT_TOUCHABLE 时锁死整屏触摸
     *  - NOT_TOUCHABLE 保证在正常 ROM 上不遮挡触摸事件，其他应用的
     *    FLAG_WINDOW_IS_OBSCURED 检测不会触发
     */
    private fun buildParams(ctx: Context, cfg: BatteryConfig.Cfg): WindowManager.LayoutParams {
        val density = ctx.resources.displayMetrics.density
        val screenWidth = ctx.resources.displayMetrics.widthPixels
        val center = cutoutCenter(ctx, screenWidth, density)
        val cx = center[0] + cfg.offsetXDp * density
        val cy = center[1] + cfg.offsetYDp * density
        val sizePx = ((cfg.sizeDp + cfg.strokeWidthDp + OVERLAY_PADDING_DP) * density)
            .toInt()
            .coerceAtLeast(1)

        val type = statusBarSubPanelType
        return WindowManager.LayoutParams(
            sizePx,
            sizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "CycleBatteryRing"
            gravity = Gravity.TOP or Gravity.LEFT
            x = (cx - sizePx / 2f).toInt()
            y = (cy - sizePx / 2f).toInt()
            // 允许进入摄像头切孔区域，且不被状态栏/导航栏 inset 推移
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setFitInsetsTypes(0)
                setFitInsetsSides(0)
            }
        }
    }

    /**
     * 摄像头切孔中心（屏幕坐标）。优先使用系统上报的实际切孔位置，
     * 这样左上/右上角打孔也能直接对准；仅在 ROM 不暴露切孔时才回退到顶部中央，
     * 此时用户可用水平偏移手动对齐。
     */
    private fun cutoutCenter(
        ctx: Context,
        screenWidth: Int,
        density: Float,
    ): FloatArray {
        val rect = CutoutCompat.findCutoutRect(ctx)
        return if (rect != null) {
            floatArrayOf(rect.exactCenterX(), rect.exactCenterY())
        } else {
            floatArrayOf(screenWidth / 2f, 24f * density)
        }
    }

    /** 通过反射把配置推送到 CameraRingView */
    private fun applyViewConfig(view: View, cfg: BatteryConfig.Cfg) {
        invokeRingMethod(
            ringApplyConfig,
            view,
            "apply view config failed",
            cfg.sizeDp,
            cfg.offsetXDp,
            cfg.offsetYDp,
            cfg.strokeWidthDp,
            cfg.colorNormal,
            cfg.colorNormalDark,
            cfg.colorCharging,
            cfg.colorLow,
            cfg.colorPowerSave,
            cfg.colorTrack,
            cfg.colorTrackDark,
            cfg.lowLevelThreshold,
        )
    }

    // ------------------------------------------------------------------
    // 配置
    // ------------------------------------------------------------------

    private fun readCfg(): BatteryConfig.Cfg =
        runCatching { BatteryConfig.read(prefs) }.getOrNull() ?: BatteryConfig.defaults()
}
