package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed

import android.os.Build
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.ColorOSFluidCloudPolicy
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.ColorOSShadePolicy
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.HyperOSIslandPolicy
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.HyperOSShadePolicy

/**
 * 按机型选择电量环可见性策略。
 *
 * 各厂商的适配实现统一放在 xposed.adapt 包下；新增机型时在 adapt 包中
 * 创建新的 [RingVisibilityPolicy] 实现，并在这里返回即可。
 * 未匹配的机型返回空列表，电量环保持默认行为（仅全屏时隐藏）。
 */
object RingVisibilityPolicies {

    private val COLOROS_BRANDS = setOf("oppo", "oneplus", "realme", "oplus")

    private val HYPEROS_BRANDS = setOf("xiaomi", "redmi", "poco")

    fun forDevice(): List<RingVisibilityPolicy> {
        // 直接做忽略大小写比较，避免调用 lowercase() 时生成
        // Intrinsics.checkNotNullExpressionValue（宿主 Kotlin 运行时缺少该方法）。
        val isColorOS = matchesBrand(Build.BRAND, COLOROS_BRANDS) ||
            matchesBrand(Build.MANUFACTURER, COLOROS_BRANDS)
        val isHyperOS = matchesBrand(Build.BRAND, HYPEROS_BRANDS) ||
            matchesBrand(Build.MANUFACTURER, HYPEROS_BRANDS)

        return when {
            isColorOS -> listOf(
                ColorOSFluidCloudPolicy(),
                ColorOSShadePolicy(),
            )

            isHyperOS -> listOf(
                HyperOSShadePolicy(),
                HyperOSIslandPolicy(),
            )

            // ==== 其他机型适配入口 ====
            // 例：listOf(MyDeviceCapsulePolicy())
            else -> emptyList()
        }
    }

    private fun matchesBrand(value: String?, brands: Set<String>): Boolean =
        value != null && brands.any { it.equals(value, ignoreCase = true) }
}
