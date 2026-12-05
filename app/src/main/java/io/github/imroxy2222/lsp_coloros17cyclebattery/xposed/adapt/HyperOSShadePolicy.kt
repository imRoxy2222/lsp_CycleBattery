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
 * HyperOS / MIUI 状态栏下拉（通知中心 / 控制中心）适配。
 *
 * HyperOS 从顶部左侧下滑为通知中心、右侧下滑为控制中心，两者状态源不同：
 *  - 通知中心：`NotificationPanelExpandController#getVisible()`（面板规范化可见状态），
 *    并兼容 `MiuiNotificationPanelViewController#isPanelExpanded()` / 展开比例
 *  - 控制中心：`ControlCenterHeaderExpandController.controlCenter`（ControlCenterImpl）
 *    的 `getExpanded()`；旧版本缺少该字段时回退到 `isControlCenterExpanding`
 *
 * 事件源：对上述三个宿主类分别 Hook 展开/可见性状态变更方法（精确候选名 + 正则）。
 * 三个必需事件源任一未命中时，由基类回退 200ms 轮询。
 */
internal class HyperOSShadePolicy :
    EventDrivenRingVisibilityPolicy("HyperOS-Shade", pollIntervalMs = 200L) {

    companion object {
        private const val PANEL_VIEW_CONTROLLER =
            "com.android.systemui.shade.MiuiNotificationPanelViewController"

        private const val PANEL_EXPAND_CONTROLLER =
            "com.android.systemui.shade.NotificationPanelExpandController"

        private const val CC_HEADER_CONTROLLER =
            "com.android.systemui.controlcenter.shade.ControlCenterHeaderExpandController"

        private const val MIN_VISIBLE_FRACTION = 0.01f

        private val PANEL_EVENT_PATTERN = Regex(
            "^(set|update|on|notify).*(Expand|Fraction|Height|Panel|State)",
            RegexOption.IGNORE_CASE,
        )

        private val EXPAND_EVENT_PATTERN = Regex(
            "^(set|update|on|notify).*(Visible|Expand|Fraction|State)",
            RegexOption.IGNORE_CASE,
        )

        private val CC_EVENT_PATTERN = Regex(
            "^(set|update|on|notify).*(Expand|Fraction|Visible|State)",
            RegexOption.IGNORE_CASE,
        )
    }

    /** 已捕获的通知面板控制器（弱引用，避免影响 SystemUI 回收） */
    private val panels = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的面板展开控制器（通知中心规范状态） */
    private val expandControllers = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的控制中心头部控制器（弱引用） */
    private val ccHeaders = CopyOnWriteArrayList<WeakReference<Any>>()

    override fun installCaptureHooks(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, PANEL_VIEW_CONTROLLER, logTag) { panel ->
            panels.add(WeakReference(panel))
            log(Log.INFO, "captured: ${panel.javaClass.name}")
        }
        hookConstructors(xposed, hostClassLoader, PANEL_EXPAND_CONTROLLER, logTag) { controller ->
            expandControllers.add(WeakReference(controller))
            log(Log.INFO, "captured: ${controller.javaClass.name}")
        }
        hookConstructors(xposed, hostClassLoader, CC_HEADER_CONTROLLER, logTag) { header ->
            ccHeaders.add(WeakReference(header))
            log(Log.INFO, "captured: ${header.javaClass.name}")
        }
    }

    override fun eventHookSpecs(): List<EventHookSpec> = listOf(
        EventHookSpec(
            className = PANEL_VIEW_CONTROLLER,
            methodNames = setOf(
                "setExpandedHeight",
                "setExpandedFraction",
                "onExpansionChanged",
                "onTrackingStopped",
            ),
            methodPattern = PANEL_EVENT_PATTERN,
        ),
        EventHookSpec(
            className = PANEL_EXPAND_CONTROLLER,
            methodNames = setOf(
                "setVisible",
                "updateVisible",
                "setExpandedFraction",
                "onExpansionChanged",
                "onPanelExpandedChange",
            ),
            methodPattern = EXPAND_EVENT_PATTERN,
        ),
        EventHookSpec(
            className = CC_HEADER_CONTROLLER,
            methodNames = setOf(
                "setExpanded",
                "updateExpanded",
                "setExpandedFraction",
                "onExpansionChanged",
            ),
            methodPattern = CC_EVENT_PATTERN,
        ),
    )

    override fun readHidden(): Boolean {
        // 通知中心：面板展开控制器的规范化可见状态
        val expandIterator = expandControllers.iterator()
        while (expandIterator.hasNext()) {
            val controller = expandIterator.next().get()
            if (controller == null) {
                expandIterator.remove()
                continue
            }
            if (invokeBoolean(controller, "getVisible") == true) return true
            if (readField(controller, "visible") as? Boolean == true) return true
        }

        val panelIterator = panels.iterator()
        while (panelIterator.hasNext()) {
            val panel = panelIterator.next().get()
            if (panel == null) {
                panelIterator.remove()
                continue
            }
            if (readPanelExpanded(panel)) return true
        }

        val headerIterator = ccHeaders.iterator()
        while (headerIterator.hasNext()) {
            val header = headerIterator.next().get()
            if (header == null) {
                headerIterator.remove()
                continue
            }
            if (readControlCenterExpanded(header)) return true
        }
        return false
    }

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
        return readField(header, "isControlCenterExpanding") as? Boolean == true
    }

    override val stateChangeMessage: String
        get() = "shade expanded changed"
}
