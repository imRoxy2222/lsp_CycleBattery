package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeBoolean
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeFloat
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ColorOS 状态栏下拉（通知中心 / 控制中心）适配。
 *
 * 从屏幕顶端下滑后，状态栏区域会被下拉面板覆盖，此时电量环让位隐藏：
 *  - 左侧下滑（通知中心）：`NotificationPanelViewController#mExpandedFraction`
 *    （public 字段，拖动每一帧更新），并兼容 `isPanelExpanded()`
 *  - 右侧下滑（控制中心）：`OplusSeparateQSManager#isQsVisible()`，
 *    即 ColorOS 分离式 QS 插件当前是否可见
 *
 * 事件源：
 *  - 通知中心：`NotificationPanelViewController#setExpandedHeightInternal` /
 *    `setExpandedHeight` / `setExpandedFraction`（ColorOS 17 中拖动主要走 Internal）
 *  - 控制中心：`OplusQSRootViewComponent#updatePanelExpanded`（内部会切换 QS View 可见性）
 *  - 补充：`OplusSeparateQSManager#expandQSPanel` / `collapseQSPanel`
 *
 * 以上事件源都命中时走纯事件驱动；任一必需事件源未命中时由基类回退 200ms 轮询。
 */
internal class ColorOSShadePolicy :
    EventDrivenRingVisibilityPolicy("ColorOS-Shade", pollIntervalMs = 200L) {

    companion object {
        private const val PANEL_VIEW_CONTROLLER =
            "com.android.systemui.shade.NotificationPanelViewController"

        /** ColorOS 分离式控制中心的根 View 组件，其 updatePanelExpanded 控制 QS 可见性 */
        private const val QS_ROOT_VIEW_COMPONENT =
            "com.oplus.systemui.plugins.qs.OplusQSRootViewComponent"

        /** ColorOS 分离式控制中心（右侧下滑）管理器 */
        private const val SEPARATE_QS_MANAGER =
            "com.oplus.systemui.separate.OplusSeparateQSManager"

        private const val MIN_VISIBLE_FRACTION = 0.01f
    }

    /** 已捕获的面板控制器（弱引用，避免影响 SystemUI 回收） */
    private val panels = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的分离式控制中心管理器（弱引用） */
    private val separateQsManagers = CopyOnWriteArrayList<WeakReference<Any>>()

    override fun installCaptureHooks(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, PANEL_VIEW_CONTROLLER, logTag) { panel ->
            panels.add(WeakReference(panel))
            log(Log.INFO, "captured: ${panel.javaClass.name}")
        }
        hookConstructors(xposed, hostClassLoader, SEPARATE_QS_MANAGER, logTag) { manager ->
            separateQsManagers.add(WeakReference(manager))
            log(Log.INFO, "captured: ${manager.javaClass.name}")
        }
    }

    override fun eventHookSpecs(): List<EventHookSpec> = listOf(
        EventHookSpec(
            className = PANEL_VIEW_CONTROLLER,
            methodNames = setOf(
                "setExpandedHeight",
                "setExpandedHeightInternal",
                "setExpandedFraction",
            ),
        ),
        EventHookSpec(
            className = QS_ROOT_VIEW_COMPONENT,
            methodNames = setOf("updatePanelExpanded", "setExpandedFraction"),
        ),
        // 补充触发点：即使 QS Root 组件未命中，管理器侧仍可感知展开/收起
        EventHookSpec(
            className = SEPARATE_QS_MANAGER,
            methodNames = setOf("expandQSPanel", "collapseQSPanel"),
            required = false,
        ),
    )

    override fun readHidden(): Boolean {
        val panelIterator = panels.iterator()
        while (panelIterator.hasNext()) {
            val panel = panelIterator.next().get()
            if (panel == null) {
                panelIterator.remove()
                continue
            }
            if (readExpanded(panel)) return true
        }

        // 右侧下滑：ColorOS 分离式控制中心
        val qsIterator = separateQsManagers.iterator()
        while (qsIterator.hasNext()) {
            val manager = qsIterator.next().get()
            if (manager == null) {
                qsIterator.remove()
                continue
            }
            if (invokeBoolean(manager, "isQsVisible") == true) return true
            if (invokeBoolean(manager, "isFullyExpanded") == true) return true
        }
        return false
    }

    private fun readExpanded(panel: Any): Boolean {
        // 通知中心：拖动过程中的实时展开比例（ColorOS 17 中为 public 字段，随每一帧更新）
        val expandedFraction = readField(panel, "mExpandedFraction") as? Float
        if (expandedFraction != null && expandedFraction > MIN_VISIBLE_FRACTION) return true
        // 通知中心：通知面板展开状态
        if (invokeBoolean(panel, "isPanelExpanded") == true) return true
        // 控制中心：QS 面板的规范展开状态（ShadeRepository.legacyIsQsExpanded）
        readField(panel, "mQsController")?.let { qsController ->
            if (invokeBoolean(qsController, "getExpanded") == true) return true
            if (invokeBoolean(qsController, "isQsVisible") == true) return true
        }
        // 兼容缺少上述成员的版本：用通知面板展开比例判断
        val fraction = invokeFloat(panel, "getExpandedFraction") ?: 0f
        return fraction > MIN_VISIBLE_FRACTION
    }

    override val stateChangeMessage: String
        get() = "shade expanded changed"
}
