package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide

import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig

/**
 * 一项状态栏元素隐藏功能（供模块界面与策略实现共用）。
 *
 * @property key 对应 [BatteryConfig] 中的开关键
 * @property title 界面标题
 * @property summary 界面说明
 */
data class HideFeature(
    val key: String,
    val title: String,
    val summary: String,
)

/**
 * 各机型可隐藏的状态栏元素目录。
 *
 * 该对象不引用宿主 / libxposed 类，模块 App 进程可直接调用；
 * 实际 Hook 由 [StatusBarHidePolicy] 的实现完成。
 * 机型判断需与 [HidePolicies] 中的注册保持一致。
 */
object HideFeatures {

    val COLOROS_CHARGING_ICON = HideFeature(
        key = BatteryConfig.KEY_HIDE_CHARGING_ICON,
        title = "隐藏充电闪电图标",
        summary = "充电时不再显示状态栏右侧的闪电标志（与电量环信息重复）",
    )

    val HYPEROS_BATTERY_ICON = HideFeature(
        key = BatteryConfig.KEY_HIDE_BATTERY_ICON,
        title = "自动隐藏电量图标",
        summary = "竖屏时隐藏系统电量图标与百分比，由环形电量显示电量；横屏时恢复显示，方便查看电量" +
            "（启用时请保持系统电量图标为显示状态）",
    )

    val COLOROS_AUTO_HIDE_BATTERY_ICON = HideFeature(
        key = BatteryConfig.KEY_HIDE_BATTERY_ICON,
        title = "自动隐藏电池图标",
        summary = "竖屏时隐藏系统电池图标，由环形电量显示电量；横屏时恢复电池图标，方便查看电量" +
            "（启用时请保持系统电池图标为显示状态）",
    )

    private val hyperOsFeatures = listOf(HYPEROS_BATTERY_ICON)
    private val colorOsFeatures = listOf(
        COLOROS_CHARGING_ICON,
        COLOROS_AUTO_HIDE_BATTERY_ICON,
    )

    /** 当前机型可用的隐藏功能；未适配机型返回空列表 */
    fun forDevice(): List<HideFeature> = when {
        BatteryConfig.isHyperOSDevice() -> hyperOsFeatures
        BatteryConfig.isColorOSDevice() -> colorOsFeatures
        else -> emptyList()
    }
}
