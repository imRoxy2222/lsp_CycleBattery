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
 * HyperOS 3（Android 15）的状态源：
 *  - 通知中心：`NotificationPanelExpandController#getVisible()`（面板规范化可见状态），
 *    并兼容 `NotificationPanelViewController#isExpanded()` / `mExpandedFraction`
 *    （拖动过程中的实时展开比例）
 *  - 控制中心：`ControlCenterExpandControllerDelegate` 的 `_expansionState` 状态流
 *    （拖动实时进度 0..1），并兼容 `ControlCenterImpl#getExpanded()` /
 *    `ControlCenterHeaderExpandController#isControlCenterExpanding`
 *
 * 事件源：
 *  - `MiuiNotificationPanelViewController`（含父类 setExpandedFraction / setExpandedHeight）
 *  - `NotificationPanelExpandController`（setVisible$1 / onExpandChange 等）
 *  - `ControlCenterExpandControllerDelegate`（onExpansionChanged / onVisibleChanged 等）
 * 必需事件源全部命中即走事件驱动，否则由基类回退 200ms 轮询。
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

        private const val CC_EXPAND_DELEGATE =
            "com.miui.systemui.controlcenter.container.ControlCenterExpandControllerDelegate"

        private const val MIN_VISIBLE_FRACTION = 0.01f

        /** 控制中心展开进度阈值：收起后 SystemUI 可能残留 0.01 左右，取略高值避免误判 */
        private const val CC_MIN_EXPANSION = 0.02f

        /** 控制中心展开高度（px）大于该值即视为开始展开 */
        private const val MIN_EXPAND_HEIGHT_PX = 1f

        private val PANEL_EVENT_PATTERN = Regex(
            "^(set|update|on|notify).*(Expand|Fraction|Height|Panel|State)",
            RegexOption.IGNORE_CASE,
        )

        private val EXPAND_EVENT_PATTERN = Regex(
            "^(set|update|on|notify).*(Visible|Expand|Fraction|State)",
            RegexOption.IGNORE_CASE,
        )

        private val CC_EVENT_PATTERN = Regex(
            "^(set|update|on|notify).*(Expand|Fraction|Visible|State|Appearance)",
            RegexOption.IGNORE_CASE,
        )
    }

    /** 已捕获的通知面板控制器（弱引用，避免影响 SystemUI 回收） */
    private val panels = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的面板展开控制器（通知中心规范状态） */
    private val expandControllers = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的控制中心头部控制器（弱引用） */
    private val ccHeaders = CopyOnWriteArrayList<WeakReference<Any>>()

    /** 已捕获的控制中心展开控制器（拖动实时进度） */
    private val ccDelegates = CopyOnWriteArrayList<WeakReference<Any>>()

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
        hookConstructors(xposed, hostClassLoader, CC_EXPAND_DELEGATE, logTag) { delegate ->
            ccDelegates.add(WeakReference(delegate))
            log(Log.INFO, "captured: ${delegate.javaClass.name}")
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
        // HyperOS 3 控制中心：拖动/展开状态经该回调类转发，方法执行后立即重算
        EventHookSpec(
            className = CC_EXPAND_DELEGATE,
            methodNames = setOf(
                "onExpansionChanged",
                "onVisibleChanged",
                "onExpandHeightChanged",
                "onAppearanceChanged",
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

        if (readControlCenterExpanded()) return true
        return false
    }

    private fun readPanelExpanded(panel: Any): Boolean {
        if (invokeBoolean(panel, "isExpanded") == true) return true
        val fraction = readField(panel, "mExpandedFraction") as? Float
            ?: invokeFloat(panel, "getExpandedFraction")
        return fraction != null && fraction > MIN_VISIBLE_FRACTION
    }

    /** 控制中心：拖动跟踪 + 展开进度 + 最终展开状态 */
    private fun readControlCenterExpanded(): Boolean {
        var hidden = false
        var dynamicAvailable = false

        val delegateIterator = ccDelegates.iterator()
        while (delegateIterator.hasNext()) {
            val delegate = delegateIterator.next().get()
            if (delegate == null) {
                delegateIterator.remove()
                continue
            }
            // onExpandHeightChanged 会同步更新 _tracking，手指开始拖动的第一帧即为 true，
            // 比等待 onExpansionChanged / 最终展开状态更早
            val tracking = readField(delegate, "_tracking")
                ?.let { PolicyReflect.invoke(it, "getValue") } as? Boolean

            // 拖动过程中插件持续更新展开高度（px）
            val height = invokeFloat(delegate, "getExpandHeight")

            // 展开进度 0..1
            val flow = readField(delegate, "_expansionState")
                ?: readField(delegate, "expansionState")
            val expansion = (flow?.let { PolicyReflect.invoke(it, "getValue") } as? Number)
                ?.toFloat()

            if (tracking != null || height != null || expansion != null) {
                dynamicAvailable = true
            }
            if (tracking == true) hidden = true
            if (height != null && height > MIN_EXPAND_HEIGHT_PX) hidden = true
            if (expansion != null && expansion > CC_MIN_EXPANSION) hidden = true
        }

        // expanded / isControlCenterExpanding 在快速上滑收起后会在 SystemUI 中滞留数秒，
        // 因此仅在拿不到拖动实时状态（delegate 未捕获或成员缺失）时作为兜底
        if (!dynamicAvailable) {
            val headerIterator = ccHeaders.iterator()
            while (headerIterator.hasNext()) {
                val header = headerIterator.next().get()
                if (header == null) {
                    headerIterator.remove()
                    continue
                }
                if (readField(header, "isControlCenterExpanding") as? Boolean == true) hidden = true
                if (readField(header, "controlCenter")
                        ?.let { invokeBoolean(it, "getExpanded") } == true
                ) {
                    hidden = true
                }
            }
        }
        return hidden
    }

    override val stateChangeMessage: String
        get() = "shade expanded changed"
}
