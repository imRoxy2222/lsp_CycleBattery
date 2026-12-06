package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeatures
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.invokeBoolean
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readBoolean
import io.github.libxposed.api.XposedInterface

/**
 * HyperOS / MIUI 灵动岛（焦点通知 / 媒体岛）适配。
 *
 * 状态源为 SystemUI 的 `IslandMonitor` 实现：
 * `IslandMonitor$RealContainerIslandMonitor#getIslandShowing()`。
 * 状态栏容器与控制中心容器各有一个实例，任意一个显示岛时都隐藏电量环。
 *
 * 通过 Hook 构造函数捕获实例，主线程定时轮询，只在状态变化时回调。
 */
class HyperOSIslandPolicy : PollingRingVisibilityPolicy(POLL_INTERVAL_MS) {

    companion object {
        private const val TAG = "CycleBattery"

        private const val REAL_ISLAND_MONITOR =
            "com.android.systemui.statusbar.IslandMonitor\$RealContainerIslandMonitor"

        private const val CC_ISLAND_MONITOR =
            "com.android.systemui.statusbar.IslandMonitor\$ControlCenterIslandMonitor"

        private const val POLL_INTERVAL_MS = 200L
    }

    override val name: String = "HyperOS-Island"

    override val feature = AdaptFeatures.HYPEROS_ISLAND

    private val monitors = WeakInstanceRegistry()

    override fun attachPolicy(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, REAL_ISLAND_MONITOR, TAG) { monitor ->
            monitors.add(monitor)
            logPolicy(Log.INFO, "captured: ${monitor.javaClass.name}")
        }
        // ControlCenterIslandMonitor 继承 RealContainerIslandMonitor，
        // 上面的 hook 已能捕获它；此处保留显式注册以兼容结构变化。
        hookConstructors(xposed, hostClassLoader, CC_ISLAND_MONITOR, TAG) { monitor ->
            monitors.add(monitor)
            logPolicy(Log.INFO, "captured: ${monitor.javaClass.name}")
        }
    }

    override fun readHiddenState(): Boolean = monitors.anyLive { monitor ->
        invokeBoolean(monitor, "getIslandShowing") == true ||
            readBoolean(monitor, "islandShowing") == true
    }
}
