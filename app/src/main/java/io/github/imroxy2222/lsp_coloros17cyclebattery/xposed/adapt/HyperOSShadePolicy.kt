package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeatures
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeBoolean
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeFloat
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readBoolean
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface

/**
 * HyperOS / MIUI 状态栏下拉（通知中心 / 控制中心）适配。
 *
 * HyperOS 从顶部左侧下滑为通知中心、右侧下滑为控制中心，两者状态源不同：
 *  - 通知中心：`NotificationPanelExpandController#getVisible()`（面板规范化可见状态），
 *    并兼容 `MiuiNotificationPanelViewController#isPanelExpanded()` / 展开比例
 *  - 控制中心：`ControlCenterHeaderExpandController.controlCenter`（ControlCenterImpl）
 *    的 `getExpanded()`；旧版本缺少该字段时回退到 `isControlCenterExpanding`
 *
 * 通过 Hook 构造函数捕获实例，主线程定时轮询，只在状态变化时回调。
 */
class HyperOSShadePolicy : PollingRingVisibilityPolicy(POLL_INTERVAL_MS) {

    companion object {
        private const val TAG = "CycleBattery"

        private const val PANEL_VIEW_CONTROLLER =
            "com.android.systemui.shade.MiuiNotificationPanelViewController"

        private const val PANEL_EXPAND_CONTROLLER =
            "com.android.systemui.shade.NotificationPanelExpandController"

        private const val CC_HEADER_CONTROLLER =
            "com.android.systemui.controlcenter.shade.ControlCenterHeaderExpandController"

        private const val POLL_INTERVAL_MS = 200L

        private const val MIN_VISIBLE_FRACTION = 0.01f
    }

    override val name: String = "HyperOS-Shade"

    override val feature = AdaptFeatures.HYPEROS_SHADE

    private val panels = WeakInstanceRegistry()
    private val expandControllers = WeakInstanceRegistry()
    private val ccHeaders = WeakInstanceRegistry()

    override fun attachPolicy(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, PANEL_VIEW_CONTROLLER, TAG) { panel ->
            panels.add(panel)
            logPolicy(Log.INFO, "captured: ${panel.javaClass.name}")
        }
        hookConstructors(xposed, hostClassLoader, PANEL_EXPAND_CONTROLLER, TAG) { controller ->
            expandControllers.add(controller)
            logPolicy(Log.INFO, "captured: ${controller.javaClass.name}")
        }
        hookConstructors(xposed, hostClassLoader, CC_HEADER_CONTROLLER, TAG) { header ->
            ccHeaders.add(header)
            logPolicy(Log.INFO, "captured: ${header.javaClass.name}")
        }
    }

    override fun readHiddenState(): Boolean {
        if (expandControllers.anyLive { readExpandControllerState(it) }) return true
        if (panels.anyLive(::readPanelExpanded)) return true
        return ccHeaders.anyLive(::readControlCenterExpanded)
    }

    private fun readExpandControllerState(controller: Any): Boolean =
        invokeBoolean(controller, "getVisible") == true ||
            readBoolean(controller, "visible") == true

    private fun readPanelExpanded(panel: Any): Boolean {
        if (invokeBoolean(panel, "isPanelExpanded") == true) return true
        val fraction = invokeFloat(panel, "getExpandedFraction") ?: 0f
        return fraction > MIN_VISIBLE_FRACTION
    }

    private fun readControlCenterExpanded(header: Any): Boolean {
        // ControlCenterImpl#getExpanded() 是控制中心的规范展开状态
        if (readField(header, "controlCenter")?.let { invokeBoolean(it, "getExpanded") == true } == true) {
            return true
        }
        // 兼容旧版本：header 展开过程中该字段为 true
        return readBoolean(header, "isControlCenterExpanding") == true
    }
}
