package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeBoolean
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * HyperOS / MIUI 灵动岛（焦点通知 / 媒体岛）适配。
 *
 * 状态源为 SystemUI 的 `IslandMonitor` 实现：
 * `IslandMonitor$RealContainerIslandMonitor#getIslandShowing()`。
 * 状态栏容器与控制中心容器各有一个实例，任意一个显示岛时都隐藏电量环。
 *
 * 事件源：Hook `RealContainerIslandMonitor`（及其父类）中名称与
 * island/showing/state/visibility 相关的状态变更方法；`ControlCenterIslandMonitor`
 * 继承自它，因此父类 Hook 可同时覆盖两个容器。事件源未命中时由基类回退 200ms 轮询。
 */
internal class HyperOSIslandPolicy :
    EventDrivenRingVisibilityPolicy("HyperOS-Island", pollIntervalMs = 200L) {

    companion object {
        private const val REAL_ISLAND_MONITOR =
            "com.android.systemui.statusbar.IslandMonitor\$RealContainerIslandMonitor"

        private const val CC_ISLAND_MONITOR =
            "com.android.systemui.statusbar.IslandMonitor\$ControlCenterIslandMonitor"

        private val ISLAND_EVENT_PATTERN = Regex(
            "^(set|update|on|notify).*(Island|Showing|State|Visibility)",
            RegexOption.IGNORE_CASE,
        )
    }

    /** 已捕获的 IslandMonitor 实例（弱引用） */
    private val monitors = CopyOnWriteArrayList<WeakReference<Any>>()

    override fun installCaptureHooks(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, REAL_ISLAND_MONITOR, logTag) { monitor ->
            monitors.add(WeakReference(monitor))
            log(Log.INFO, "captured: ${monitor.javaClass.name}")
        }
        // ControlCenterIslandMonitor 继承 RealContainerIslandMonitor，
        // 上面的 hook 已能捕获它；此处保留显式注册以兼容结构变化。
        hookConstructors(xposed, hostClassLoader, CC_ISLAND_MONITOR, logTag) { monitor ->
            monitors.add(WeakReference(monitor))
            log(Log.INFO, "captured: ${monitor.javaClass.name}")
        }
    }

    override fun eventHookSpecs(): List<EventHookSpec> = listOf(
        EventHookSpec(
            className = REAL_ISLAND_MONITOR,
            methodNames = setOf(
                "setIslandShowing",
                "updateIslandShowing",
                "notifyIslandShowingChanged",
            ),
            methodPattern = ISLAND_EVENT_PATTERN,
        ),
    )

    override fun readHidden(): Boolean {
        val iterator = monitors.iterator()
        while (iterator.hasNext()) {
            val monitor = iterator.next().get()
            if (monitor == null) {
                iterator.remove()
                continue
            }
            if (readIslandShowing(monitor)) return true
        }
        return false
    }

    private fun readIslandShowing(monitor: Any): Boolean =
        invokeBoolean(monitor, "getIslandShowing") == true ||
            readField(monitor, "islandShowing") as? Boolean == true

    override val stateChangeMessage: String
        get() = "island showing changed"
}
