package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Build
import android.view.View
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig

/**
 * 摄像头环形电量 View（Kotlin 实现）。
 *
 * 由 MainHook 在 SystemUI 进程内通过 WindowManager 添加为一个
 * 仅覆盖摄像头切孔周围的透明小窗口（TYPE_STATUS_BAR_SUB_PANEL），
 * 窗口中心即切孔中心（MainHook 负责定位），本 View 在自身中心绘制电量环。
 * 小窗口 + 空触摸区域可避免部分 ROM（如 HyperOS）忽略 NOT_TOUCHABLE 时锁死整屏触摸。
 *
 * 状态来源：ACTION_BATTERY_CHANGED 系统广播（电量、是否充电）；
 *           顶部应用请求隐藏状态栏（沉浸式全屏内容）时由 MainHook 经
 *           setTopAppHidesStatusBar() 推送，此时电量环同步隐藏；
 *           机型策略（如 ColorOS 流体云/下拉面板）经 setPolicyHidden() 推送。
 * 配置来源：MainHook 通过反射调用 applyConfig() 推送（volatile 字段）。
 *
 * 该类运行在 SystemUI 进程，任何异常都必须内部消化，不允许抛出。
 */
class CameraRingView(context: Context) : View(context) {

    // ---- 用户配置（volatile，由 MainHook 线程推送） ----
    @Volatile
    private var sizeDp = BatteryConfig.DEFAULT_SIZE_DP

    @Volatile
    private var offsetXDp = BatteryConfig.DEFAULT_OFFSET_X_DP

    @Volatile
    private var offsetYDp = BatteryConfig.DEFAULT_OFFSET_Y_DP

    @Volatile
    private var strokeWidthDp = BatteryConfig.DEFAULT_STROKE_DP

    @Volatile
    private var colorNormal = BatteryConfig.DEFAULT_COLOR_NORMAL

    /** 深色背景下的普通色，仅配色适配机型使用 */
    @Volatile
    private var colorNormalDark = BatteryConfig.DEFAULT_COLOR_NORMAL_DARK

    @Volatile
    private var colorCharging = BatteryConfig.DEFAULT_COLOR_CHARGING

    @Volatile
    private var colorLow = BatteryConfig.DEFAULT_COLOR_LOW

    /** 省电模式色，仅配色适配机型使用 */
    @Volatile
    private var colorPowerSave = BatteryConfig.DEFAULT_COLOR_POWER_SAVE

    @Volatile
    private var colorTrack = BatteryConfig.DEFAULT_COLOR_TRACK

    /** 深色背景下的轨道色，仅配色适配机型使用 */
    @Volatile
    private var colorTrackDark = BatteryConfig.DEFAULT_COLOR_TRACK_DARK

    @Volatile
    private var lowLevelThreshold = BatteryConfig.DEFAULT_LOW_LEVEL

    // ---- 配色环境：由机型配色适配（xposed.colorscheme）推送 ----
    /** 环所在区域（状态栏/额头）背景是否为深色 */
    @Volatile
    private var darkBackground = false

    /** 系统省电模式是否开启 */
    @Volatile
    private var powerSaveMode = false

    // ---- 电池状态 ----
    @Volatile
    private var level = -1

    @Volatile
    private var charging = false

    // ---- 全屏状态：顶部应用请求隐藏状态栏（沉浸式全屏内容）时为 true，电量环不绘制 ----
    @Volatile
    private var topAppHidesStatusBar = false

    // ---- 机型策略状态：由 MainHook 按 RingVisibilityPolicy 计算（如流体云显示）时为 true，电量环不绘制 ----
    @Volatile
    private var policyHidden = false

    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    /** 未充电部分轨道：整圆绘制在进度弧下方 */
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val ringRect = RectF()

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.let(::readBattery)
        }
    }

    /** 由 MainHook 通过反射调用，推送最新配置（即时生效） */
    fun applyConfig(
        sizeDp: Float,
        offsetXDp: Float,
        offsetYDp: Float,
        strokeWidthDp: Float,
        colorNormal: Int,
        colorNormalDark: Int,
        colorCharging: Int,
        colorLow: Int,
        colorPowerSave: Int,
        colorTrack: Int,
        colorTrackDark: Int,
        lowLevelThreshold: Int,
    ) {
        this.sizeDp = sizeDp
        this.offsetXDp = offsetXDp
        this.offsetYDp = offsetYDp
        this.strokeWidthDp = strokeWidthDp
        this.colorNormal = colorNormal
        this.colorNormalDark = colorNormalDark
        this.colorCharging = colorCharging
        this.colorLow = colorLow
        this.colorPowerSave = colorPowerSave
        this.colorTrack = colorTrack
        this.colorTrackDark = colorTrackDark
        this.lowLevelThreshold = lowLevelThreshold
        postInvalidate()
    }

    /**
     * 由 MainHook 通过反射调用：推送机型配色适配提供的环境。
     * 非适配机型不会收到该调用，`darkBackground` / `powerSaveMode` 保持 false，
     * 始终使用基础四色。
     */
    fun setColorEnvironment(darkBackground: Boolean, powerSaveMode: Boolean) {
        this.darkBackground = darkBackground
        this.powerSaveMode = powerSaveMode
        postInvalidate()
    }

    /**
     * 由 MainHook 通过反射调用（来自 hook CommandQueue#setTopAppHidesStatusBar）：
     * 顶部应用请求隐藏状态栏（相册沉浸式看图、视频全屏、阅读等）时置 true，
     * 电量环随状态栏一起隐藏；状态栏恢复显示时置 false。
     */
    fun setTopAppHidesStatusBar(hides: Boolean) {
        topAppHidesStatusBar = hides
        postInvalidate()
    }

    /**
     * 由 MainHook 通过反射调用：按当前机型的 RingVisibilityPolicy 计算，
     * 状态栏区域被其他内容占用（如 ColorOS 流体云胶囊）时为 true，电量环让位隐藏。
     */
    fun setPolicyHidden(hidden: Boolean) {
        policyHidden = hidden
        postInvalidate()
    }

    @Suppress("UnspecifiedRegisterReceiverFlag")
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            // 系统广播，sticky 注册返回值即为当前电池状态
            val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    batteryReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED,
                )
            } else {
                context.registerReceiver(batteryReceiver, filter)
            }
            if (sticky != null) {
                readBattery(sticky)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onDetachedFromWindow() {
        try {
            context.unregisterReceiver(batteryReceiver)
        } catch (_: Throwable) {
        }
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 旋转等尺寸变化后重算摄像头位置
        postInvalidate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 横竖屏切换后重绘（横屏不绘制）
        postInvalidate()
    }

    private fun readBattery(intent: Intent) {
        try {
            val raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            level = if (raw >= 0 && scale > 0) {
                (raw * 100 + scale / 2) / scale
            } else {
                raw
            }
            charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            postInvalidate()
        } catch (_: Throwable) {
        }
    }

    override fun onDraw(canvas: Canvas) {
        try {
            drawRing(canvas)
        } catch (_: Throwable) {
            // SystemUI 进程内禁止抛出异常
        }
    }

    private fun drawRing(canvas: Canvas) {
        val batteryLevel = level
        val isCharging = charging
        // 全屏沉浸式、机型策略（如流体云）要求隐藏、横屏或电量未知时不绘制
        if (topAppHidesStatusBar || policyHidden) return
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return
        if (batteryLevel < 0 || width == 0 || height == 0) return

        val density = resources.displayMetrics.density
        // 窗口由 MainHook 定位并缩放到切孔中心，直接使用窗口中心绘制
        val cx = width / 2f
        val cy = height / 2f
        val stroke = (strokeWidthDp * density).coerceAtLeast(1f)
        val radius = (sizeDp * density / 2f - stroke / 2f).coerceAtLeast(1f)

        val color = when {
            isCharging -> colorCharging
            // 省电模式优先于低电量（仿 Flyme：充电 > 省电 > 低电量 > 普通）
            powerSaveMode -> colorPowerSave
            batteryLevel <= lowLevelThreshold -> colorLow
            darkBackground -> colorNormalDark
            else -> colorNormal
        }

        ringRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // 轨道：未充电部分绘制为灰色整圆（仿 Flyme），进度弧覆盖在上方
        trackPaint.strokeWidth = stroke
        trackPaint.color = if (darkBackground) colorTrackDark else colorTrack
        if (batteryLevel < 100) {
            canvas.drawCircle(cx, cy, radius, trackPaint)
        }

        // 进度环：从顶部顺时针，level * 3.6 度
        levelPaint.strokeWidth = stroke
        levelPaint.color = color
        canvas.drawArc(ringRect, -90f, batteryLevel.coerceIn(0, 100) * 3.6f, false, levelPaint)
    }
}
