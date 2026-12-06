package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme

import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig

/**
 * 按机型选择电量环配色适配。
 *
 * 各厂商的配色实现统一放在 xposed.colorscheme 包下；新增机型时在
 * colorscheme 包中创建新的 [RingColorScheme] 实现，并在这里返回即可。
 * 未匹配的机型返回 null，电量环保持基础四色（不随背景明暗 / 省电模式变色）。
 *
 * 是否属于“已适配机型”同时由 [BatteryConfig.isRingColorAdapted] 判断，
 * 配置界面据此决定是否显示深色背景 / 省电模式颜色项；两处必须保持一致。
 */
object RingColorSchemes {

    fun forDevice(): RingColorScheme? = when {
        BatteryConfig.isColorOSDevice() -> ColorOSRingColorScheme()
        BatteryConfig.isFlymeDevice() -> FlymeRingColorScheme()
        BatteryConfig.isHyperOSDevice() -> HyperOSRingColorScheme()

        // ==== 其他机型配色适配入口 ====
        // 例：isMyBrand -> MyDeviceRingColorScheme()
        else -> null
    }
}
