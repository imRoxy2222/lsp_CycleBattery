package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.BatteryManager
import android.view.DisplayCutout
import android.view.View

/**
 * 摄像头环形电量 View（Kotlin 实现）。
 *
 * 由 MainHook 在 SystemUI 进程内通过 WindowManager 添加为一个
 * 不可触摸、不获焦、全屏透明的系统内部窗口（TYPE_STATUS_BAR_SUB_PANEL），
 * 以屏幕摄像头切孔（DisplayCutout）的中心为圆心自绘电量环。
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
    private var sizeDp = 60f

    @Volatile
    private var offsetXDp = 0f

    @Volatile
    private var offsetYDp = 0f

    @Volatile
    private var strokeWidthDp = 2.5f

    @Volatile
    private var colorNormal = 0xFFFFFFFF.toInt()

    @Volatile
    private var colorCharging = 0xFF34C759.toInt()

    @Volatile
    private var colorLow = 0xFFFF3B30.toInt()

    @Volatile
    private var lowLevelThreshold = 20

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

    private val ringRect = RectF()

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.let { readBattery(it) }
        }
    }

    /** 由 MainHook 通过反射调用，推送最新配置（即时生效） */
    fun applyConfig(
        sizeDp: Float,
        offsetXDp: Float,
        offsetYDp: Float,
        strokeWidthDp: Float,
        colorNormal: Int,
        colorCharging: Int,
        colorLow: Int,
        lowLevelThreshold: Int,
    ) {
        this.sizeDp = sizeDp
        this.offsetXDp = offsetXDp
        this.offsetYDp = offsetYDp
        this.strokeWidthDp = strokeWidthDp
        this.colorNormal = colorNormal
        this.colorCharging = colorCharging
        this.colorLow = colorLow
        this.lowLevelThreshold = lowLevelThreshold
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

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            // 系统广播，sticky 注册返回值即为当前电池状态
            val sticky = context.registerReceiver(
                batteryReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED,
            )
            if (sticky != null) {
                readBattery(sticky)
            }
        } catch (_: Throwable) {
            try {
                context.registerReceiver(
                    batteryReceiver,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                )
            } catch (_: Throwable) {
            }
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
            level = if (raw >= 0 && scale > 0) Math.round(raw * 100f / scale) else raw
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
        // 顶部应用隐藏了状态栏（沉浸式全屏内容）时不显示电量环
        if (topAppHidesStatusBar) {
            return
        }
        // 机型策略要求隐藏（如流体云胶囊正在显示）时不显示电量环
        if (policyHidden) {
            return
        }
        // 横屏时不显示电量环
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            return
        }
        // -1 表示电量未知：不绘制
        if (level < 0) return
        if (width == 0 || height == 0) return

        val density = resources.displayMetrics.density
        val center = cameraCenter()
        val cx = center[0] + offsetXDp * density
        val cy = center[1] + offsetYDp * density
        val stroke = Math.max(strokeWidthDp * density, 1f)
        val radius = Math.max(sizeDp * density / 2f - stroke / 2f, 1f)

        val color = if (charging) {
            colorCharging
        } else if (level <= lowLevelThreshold) {
            colorLow
        } else {
            colorNormal
        }

        ringRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // 未充电部分不绘制任何轨道：进度弧以外区域 100% 透明

        // 进度环：从顶部顺时针，level * 3.6 度
        val clamped = Math.max(0, Math.min(level, 100))
        levelPaint.strokeWidth = stroke
        levelPaint.color = color
        canvas.drawArc(ringRect, -90f, clamped * 3.6f, false, levelPaint)
    }

    /** 计算摄像头切孔中心（当前屏幕坐标系），找不到切孔时回退到屏幕顶部中央 */
    private fun cameraCenter(): FloatArray {
        try {
            val cutout = display?.cutout
            val rect = cutoutRect(cutout)
            if (rect != null && rect.width() > 0 && rect.height() > 0) {
                return floatArrayOf(rect.exactCenterX(), rect.exactCenterY())
            }
        } catch (_: Throwable) {
        }
        return floatArrayOf(width / 2f, dp(24f))
    }

    /** 取四边中第一个非空的切孔矩形 */
    private fun cutoutRect(cutout: DisplayCutout?): Rect? {
        if (cutout == null) return null
        var rect = cutout.boundingRectTop
        if (rect != null && rect.width() > 0 && rect.height() > 0) return rect
        rect = cutout.boundingRectLeft
        if (rect != null && rect.width() > 0 && rect.height() > 0) return rect
        rect = cutout.boundingRectRight
        if (rect != null && rect.width() > 0 && rect.height() > 0) return rect
        rect = cutout.boundingRectBottom
        if (rect != null && rect.width() > 0 && rect.height() > 0) return rect
        return null
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
