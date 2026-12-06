package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide

import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig

/**
 * 按机型选择状态栏元素隐藏策略。
 *
 * 各厂商实现统一放在 hide 包下；新增机型时创建新的 [StatusBarHidePolicy]
 * 实现并在这里返回即可。未匹配的机型返回空列表，界面不展示隐藏开关。
 */
object HidePolicies {

    fun forDevice(): List<StatusBarHidePolicy> = when {
        BatteryConfig.isHyperOSDevice() -> listOf(
            HyperOSBatteryIconHidePolicy(),
        )

        BatteryConfig.isColorOSDevice() -> listOf(
            ColorOSChargingIconHidePolicy(),
            ColorOSBatteryIconAutoHidePolicy(),
        )

        // ==== 其他机型隐藏适配入口 ====
        // 例：isMyBrand -> listOf(MyDeviceFooHidePolicy())
        else -> emptyList()
    }
}
