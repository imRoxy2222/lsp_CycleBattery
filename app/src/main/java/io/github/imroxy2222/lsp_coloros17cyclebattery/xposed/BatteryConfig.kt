package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed

import android.content.SharedPreferences
import android.os.Build
import java.util.Locale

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

    /** 隐藏充电闪电图标（ColorOS 状态栏右侧） */
    const val KEY_HIDE_CHARGING_ICON = "hide_charging_icon"

    /** 隐藏电量图标（HyperOS 状态栏右侧） */
    const val KEY_HIDE_BATTERY_ICON = "hide_battery_icon"

    /**
     * 重启 SystemUI 的一次性触发键。
     * 模块 App 写入新值后，SystemUI 侧的 Hook 监听变化并结束自身进程，
     * 由系统自动重新拉起；值本身没有含义，只用于制造一次变化。
     */
    const val KEY_RESTART_SYSTEMUI = "restart_systemui"

    private val OVERLAY_KEYS = setOf(
        KEY_ENABLED,
        KEY_SIZE_DP,
        KEY_OFFSET_X_DP,
        KEY_OFFSET_Y_DP,
        KEY_STROKE_DP,
        KEY_COLOR_NORMAL,
        KEY_COLOR_NORMAL_DARK,
        KEY_COLOR_CHARGING,
        KEY_COLOR_LOW,
        KEY_COLOR_POWER_SAVE,
        KEY_COLOR_TRACK,
        KEY_COLOR_TRACK_DARK,
        KEY_LOW_LEVEL,
    )

    /** 该配置键变化时是否需要重新同步电量环悬浮窗；null 表示配置被清空。 */
    fun affectsOverlay(key: String?): Boolean = key == null || key in OVERLAY_KEYS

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

    const val DEFAULT_HIDE_CHARGING_ICON = false
    const val DEFAULT_HIDE_BATTERY_ICON = false

    /** ColorOS 系厂商 */
    private val COLOROS_BRANDS = setOf("oppo", "oneplus", "realme", "oplus")

    /** Flyme 系厂商 */
    private val FLYME_BRANDS = setOf("meizu")

    /** 小米系厂商 */
    private val XIAOMI_BRANDS = setOf("xiaomi", "redmi", "poco")

    /** vivo 系厂商 */
    private val VIVO_BRANDS = setOf("vivo", "iqoo")

    /** Build 字段在进程生命周期内不会变化，机型识别结果只需计算一次。 */
    private val deviceBrand: DeviceBrand by lazy(::detectDeviceBrand)

    /** 当前系统的 OS 名称，用于“未适配”提示（如 ColorOS / Flyme / HyperOS / OriginOS） */
    fun systemOsName(): String = when (deviceBrand) {
        DeviceBrand.COLOROS -> "ColorOS"
        DeviceBrand.FLYME -> "Flyme"
        DeviceBrand.HYPEROS -> "HyperOS"
        DeviceBrand.VIVO -> "OriginOS"
        DeviceBrand.OTHER -> "Android"
    }

    /** 当前是否为 ColorOS 系设备 */
    fun isColorOSDevice(): Boolean = deviceBrand == DeviceBrand.COLOROS

    /** 当前是否为 Flyme（魅族）设备 */
    fun isFlymeDevice(): Boolean = deviceBrand == DeviceBrand.FLYME

    /**
     * 当前机型是否已适配配色（浅色/深色背景两套颜色 + 省电模式色）。
     * 供模块 App 决定配置界面是否显示扩展颜色项，不依赖宿主 / libxposed 类。
     */
    fun isRingColorAdapted(): Boolean =
        deviceBrand == DeviceBrand.COLOROS ||
            deviceBrand == DeviceBrand.FLYME ||
            deviceBrand == DeviceBrand.HYPEROS

    /** 当前是否为 HyperOS（小米系）设备 */
    fun isHyperOSDevice(): Boolean = deviceBrand == DeviceBrand.HYPEROS

    private fun detectDeviceBrand(): DeviceBrand {
        val brand = Build.BRAND.orEmpty().lowercase(Locale.ROOT)
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
        return when {
            brand in COLOROS_BRANDS || manufacturer in COLOROS_BRANDS -> DeviceBrand.COLOROS
            brand in FLYME_BRANDS || manufacturer in FLYME_BRANDS -> DeviceBrand.FLYME
            brand in XIAOMI_BRANDS || manufacturer in XIAOMI_BRANDS -> DeviceBrand.HYPEROS
            brand in VIVO_BRANDS || manufacturer in VIVO_BRANDS -> DeviceBrand.VIVO
            else -> DeviceBrand.OTHER
        }
    }

    /**
     * 当前机型可用的适配功能，供模块界面展示。
     * 机型判断必须与 RingVisibilityPolicies / RingColorSchemes 中的实际注册保持一致，
     * 否则界面展示的能力与实际生效能力会不符。
     */
    fun adaptedFeatures(): List<AdaptFeature> = when {
        isColorOSDevice() -> listOf(
            AdaptFeatures.COLOROS_FLUID_CLOUD,
            AdaptFeatures.COLOROS_SHADE,
            AdaptFeatures.COLOROS_COLOR,
        )

        isHyperOSDevice() -> listOf(
            AdaptFeatures.HYPEROS_SHADE,
            AdaptFeatures.HYPEROS_ISLAND,
            AdaptFeatures.HYPEROS_COLOR,
        )

        isFlymeDevice() -> listOf(
            AdaptFeatures.FLYME_COLOR,
        )

        else -> emptyList()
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
        val hideChargingIcon: Boolean = DEFAULT_HIDE_CHARGING_ICON,
        val hideBatteryIcon: Boolean = DEFAULT_HIDE_BATTERY_ICON,
    )

    private val defaultConfig = Cfg()

    fun defaults(): Cfg = defaultConfig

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
        hideChargingIcon = prefs.getBoolean(KEY_HIDE_CHARGING_ICON, DEFAULT_HIDE_CHARGING_ICON),
        hideBatteryIcon = prefs.getBoolean(KEY_HIDE_BATTERY_ICON, DEFAULT_HIDE_BATTERY_ICON),
    )

    /** 读取某个隐藏功能开关；未识别的键返回 false */
    fun isHideEnabled(cfg: Cfg, key: String): Boolean = when (key) {
        KEY_HIDE_CHARGING_ICON -> cfg.hideChargingIcon
        KEY_HIDE_BATTERY_ICON -> cfg.hideBatteryIcon
        else -> false
    }

    /** 返回把某个隐藏功能开关设为 enabled 后的配置；未识别的键原样返回 */
    fun withHideEnabled(cfg: Cfg, key: String, enabled: Boolean): Cfg = when (key) {
        KEY_HIDE_CHARGING_ICON -> cfg.copy(hideChargingIcon = enabled)
        KEY_HIDE_BATTERY_ICON -> cfg.copy(hideBatteryIcon = enabled)
        else -> cfg
    }
}

/** 模块支持的机型大类；用于统一界面展示、策略注册与 Hook 判断。 */
internal enum class DeviceBrand {
    COLOROS,
    FLYME,
    HYPEROS,
    VIVO,
    OTHER,
}

/**
 * 一项机型适配功能的展示文案（供模块界面使用）。
 *
 * 文案由各适配实现（RingVisibilityPolicy / RingColorScheme）的 feature 属性复用，
 * 保证界面展示与实际实现始终一致。
 */
data class AdaptFeature(val title: String, val summary: String)

/** 各机型适配功能文案；与 RingVisibilityPolicies / RingColorSchemes 的注册对应 */
object AdaptFeatures {

    val COLOROS_FLUID_CLOUD = AdaptFeature(
        title = "流体云自动隐藏",
        summary = "流体云胶囊出现时，电量环自动隐藏，避免遮挡额头区域",
    )

    val COLOROS_SHADE = AdaptFeature(
        title = "下拉面板自动隐藏",
        summary = "通知中心 / 控制中心下拉展开时，电量环自动隐藏",
    )

    val COLOROS_COLOR = AdaptFeature(
        title = "状态栏自动变色",
        summary = "根据状态栏背景明暗自动切换颜色，并支持深色背景与省电模式配色",
    )

    val HYPEROS_SHADE = AdaptFeature(
        title = "下拉面板自动隐藏",
        summary = "通知中心 / 控制中心下拉展开时，电量环自动隐藏",
    )

    val HYPEROS_ISLAND = AdaptFeature(
        title = "灵动岛自动隐藏",
        summary = "焦点通知 / 媒体岛显示时，电量环自动隐藏让位",
    )

    val HYPEROS_COLOR = AdaptFeature(
        title = "状态栏自动变色",
        summary = "根据状态栏背景明暗自动切换颜色，并支持深色背景与省电模式配色",
    )

    val FLYME_COLOR = AdaptFeature(
        title = "状态栏自动变色",
        summary = "根据状态栏背景明暗自动切换颜色，并支持深色背景与省电模式配色",
    )
}
