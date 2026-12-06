package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeatures
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeBoolean
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeFloat
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface

/**
 * ColorOS 状态栏下拉（通知中心 / 控制中心）适配。
 *
 * 从屏幕顶端下滑后，状态栏区域会被下拉面板覆盖，此时电量环让位隐藏：
 *  - 左侧下滑（通知中心）：`NotificationPanelViewController#isPanelExpanded()`
 *  - 右侧下滑（控制中心）：`OplusSeparateQSManager#isQsVisible()`，
 *    即 ColorOS 分离式 QS 插件当前是否可见
 * 旧版本缺少上述方法时回退为通知面板 `getExpandedFraction() > 0`。
 *
 * 通过 Hook 构造函数捕获上述实例，主线程定时轮询，只在状态变化时回调。
 */
class ColorOSShadePolicy : PollingRingVisibilityPolicy(POLL_INTERVAL_MS) {

    companion object {
        private const val TAG = "CycleBattery"

        private const val PANEL_VIEW_CONTROLLER =
            "com.android.systemui.shade.NotificationPanelViewController"

        /** ColorOS 分离式控制中心（右侧下滑）管理器 */
        private const val SEPARATE_QS_MANAGER =
            "com.oplus.systemui.separate.OplusSeparateQSManager"

        private const val POLL_INTERVAL_MS = 200L

        private const val MIN_VISIBLE_FRACTION = 0.01f
    }

    override val name: String = "ColorOS-Shade"

    override val feature = AdaptFeatures.COLOROS_SHADE

    private val panels = WeakInstanceRegistry()
    private val separateQsManagers = WeakInstanceRegistry()

    override fun attachPolicy(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, PANEL_VIEW_CONTROLLER, TAG) { panel ->
            panels.add(panel)
            logPolicy(Log.INFO, "captured: ${panel.javaClass.name}")
        }
        hookConstructors(xposed, hostClassLoader, SEPARATE_QS_MANAGER, TAG) { manager ->
            separateQsManagers.add(manager)
            logPolicy(Log.INFO, "captured: ${manager.javaClass.name}")
        }
    }

    override fun readHiddenState(): Boolean {
        if (panels.anyLive(::readExpanded)) return true
        return separateQsManagers.anyLive { manager ->
            invokeBoolean(manager, "isQsVisible") == true ||
                invokeBoolean(manager, "isFullyExpanded") == true
        }
    }

    private fun readExpanded(panel: Any): Boolean {
        // 通知中心：通知面板展开状态
        if (invokeBoolean(panel, "isPanelExpanded") == true) return true
        // 控制中心：QS 面板的规范展开状态（ShadeRepository.legacyIsQsExpanded）
        readField(panel, "mQsController")?.let { qsController ->
            if (invokeBoolean(qsController, "getExpanded") == true) return true
            if (invokeBoolean(qsController, "isQsVisible") == true) return true
        }
        // 兼容缺少上述方法的版本：用通知面板展开比例判断
        val fraction = invokeFloat(panel, "getExpandedFraction") ?: 0f
        return fraction > MIN_VISIBLE_FRACTION
    }
}
