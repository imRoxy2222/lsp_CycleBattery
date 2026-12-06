package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed

import android.content.SharedPreferences
import android.os.Build

/**
 * 环形电量配置键与默认值。
 * 同一份代码同时被模块 App（写入 RemotePreferences）和
 * SystemUI 进程内的 Hook（只读 RemotePreferences）使用。
 */
object BatteryConfig {

    /** RemotePreferences 分组名，两端必须一致 */
    const val PREF_GROUP = "ring_battery_settings"

    const val KEY_ENABLED = "enabled"
    const val KEY_SIZE_DP = "size_dp"
    const val KEY_OFFSET_X_DP = "offset_x_dp"
    const val KEY_OFFSET_Y_DP = "offset_y_dp"
    const val KEY_STROKE_DP = "stroke_width_dp"
    const val KEY_COLOR_NORMAL = "color_normal"
    const val KEY_COLOR_NORMAL_DARK = "color_normal_dark"
    const val KEY_COLOR_CHARGING = "color_charging"
    const val KEY_COLOR_LOW = "color_low"
    const val KEY_COLOR_POWER_SAVE = "color_power_save"
    const val KEY_COLOR_TRACK = "color_track"
    const val KEY_COLOR_TRACK_DARK = "color_track_dark"
    const val KEY_LOW_LEVEL = "low_level_threshold"

    const val DEFAULT_ENABLED = true
    const val DEFAULT_SIZE_DP = 27f
    const val DEFAULT_OFFSET_X_DP = 0f
    const val DEFAULT_OFFSET_Y_DP = 1.5f
    const val DEFAULT_STROKE_DP = 3.5f

    /** 普通色：通用机型直接使用；适配机型表示浅色背景下的颜色（仿 Flyme 的蓝色） */
    const val DEFAULT_COLOR_NORMAL = 0xFF088BFF.toInt()

    /** 普通色·深色背景：仅适配机型使用（仿 Flyme 的白色） */
    const val DEFAULT_COLOR_NORMAL_DARK = 0xFFFFFFFF.toInt()

    const val DEFAULT_COLOR_CHARGING = 0xFF20D013.toInt()
    const val DEFAULT_COLOR_LOW = 0xFFF6400F.toInt()

    /** 省电模式色：仅适配机型使用 */
    const val DEFAULT_COLOR_POWER_SAVE = 0xFFFFAC26.toInt()

    /** 未充电部分轨道色：半透明黑（30/255），浅色背景下接近 Flyme 的浅灰轨道 */
    const val DEFAULT_COLOR_TRACK = 0x1E000000

    /** 未充电部分轨道色·深色背景：半透明白（30/255），仅适配机型使用 */
    const val DEFAULT_COLOR_TRACK_DARK = 0x1EFFFFFF

    const val DEFAULT_LOW_LEVEL = 30

    /** 已具备配色适配能力的厂商（与 xposed.colorscheme 注册表保持一致） */
    private val COLOR_SCHEME_BRANDS = setOf("oppo", "oneplus", "realme", "oplus")

    /** 小米系厂商 */
    private val XIAOMI_BRANDS = setOf("xiaomi", "redmi", "poco")

    /** vivo 系厂商 */
    private val VIVO_BRANDS = setOf("vivo", "iqoo")

    /** 当前系统的 OS 名称，用于“未适配”提示（如 ColorOS / HyperOS / OriginOS） */
    fun systemOsName(): String {
        val brand = Build.BRAND.orEmpty().lowercase()
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        return when {
            brand in COLOR_SCHEME_BRANDS || manufacturer in COLOR_SCHEME_BRANDS -> "ColorOS"
            brand in XIAOMI_BRANDS || manufacturer in XIAOMI_BRANDS -> "HyperOS"
            brand in VIVO_BRANDS || manufacturer in VIVO_BRANDS -> "OriginOS"
            else -> "Android"
        }
    }

    /**
     * 当前机型是否已适配配色（浅色/深色背景两套颜色 + 省电模式色）。
     * 供模块 App 决定配置界面是否显示扩展颜色项，不依赖宿主 / libxposed 类。
     */
    fun isRingColorAdapted(): Boolean {
        val brand = Build.BRAND.orEmpty().lowercase()
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        return brand in COLOR_SCHEME_BRANDS || manufacturer in COLOR_SCHEME_BRANDS
    }

    /** 电量环外径上下限（dp，圆心为摄像头切孔中心） */
    const val SIZE_MIN_DP = 10f
    const val SIZE_MAX_DP = 40f

    /** 相对摄像头切孔中心的位置偏移上下限（dp） */
    const val OFFSET_MIN_DP = -120f
    const val OFFSET_MAX_DP = 120f

    /** 线条粗细上下限（dp） */
    const val STROKE_MIN_DP = 1f
    const val STROKE_MAX_DP = 5f

    /** 低电量阈值上下限（百分比） */
    const val LOW_LEVEL_MIN = 5
    const val LOW_LEVEL_MAX = 50

    data class Cfg(
        val enabled: Boolean = DEFAULT_ENABLED,
        val sizeDp: Float = DEFAULT_SIZE_DP,
        val offsetXDp: Float = DEFAULT_OFFSET_X_DP,
        val offsetYDp: Float = DEFAULT_OFFSET_Y_DP,
        val strokeWidthDp: Float = DEFAULT_STROKE_DP,
        val colorNormal: Int = DEFAULT_COLOR_NORMAL,
        val colorNormalDark: Int = DEFAULT_COLOR_NORMAL_DARK,
        val colorCharging: Int = DEFAULT_COLOR_CHARGING,
        val colorLow: Int = DEFAULT_COLOR_LOW,
        val colorPowerSave: Int = DEFAULT_COLOR_POWER_SAVE,
        val colorTrack: Int = DEFAULT_COLOR_TRACK,
        val colorTrackDark: Int = DEFAULT_COLOR_TRACK_DARK,
        val lowLevelThreshold: Int = DEFAULT_LOW_LEVEL,
    )

    fun defaults(): Cfg = Cfg()

    fun read(prefs: SharedPreferences): Cfg = Cfg(
        enabled = prefs.getBoolean(KEY_ENABLED, DEFAULT_ENABLED),
        sizeDp = prefs.getFloat(KEY_SIZE_DP, DEFAULT_SIZE_DP).coerceIn(SIZE_MIN_DP, SIZE_MAX_DP),
        offsetXDp = prefs.getFloat(KEY_OFFSET_X_DP, DEFAULT_OFFSET_X_DP),
        offsetYDp = prefs.getFloat(KEY_OFFSET_Y_DP, DEFAULT_OFFSET_Y_DP),
        strokeWidthDp = prefs.getFloat(KEY_STROKE_DP, DEFAULT_STROKE_DP)
            .coerceIn(STROKE_MIN_DP, STROKE_MAX_DP),
        colorNormal = prefs.getInt(KEY_COLOR_NORMAL, DEFAULT_COLOR_NORMAL),
        colorNormalDark = prefs.getInt(KEY_COLOR_NORMAL_DARK, DEFAULT_COLOR_NORMAL_DARK),
        colorCharging = prefs.getInt(KEY_COLOR_CHARGING, DEFAULT_COLOR_CHARGING),
        colorLow = prefs.getInt(KEY_COLOR_LOW, DEFAULT_COLOR_LOW),
        colorPowerSave = prefs.getInt(KEY_COLOR_POWER_SAVE, DEFAULT_COLOR_POWER_SAVE),
        colorTrack = prefs.getInt(KEY_COLOR_TRACK, DEFAULT_COLOR_TRACK),
        colorTrackDark = prefs.getInt(KEY_COLOR_TRACK_DARK, DEFAULT_COLOR_TRACK_DARK),
        lowLevelThreshold = prefs.getInt(KEY_LOW_LEVEL, DEFAULT_LOW_LEVEL)
            .coerceIn(LOW_LEVEL_MIN, LOW_LEVEL_MAX),
    )
}
