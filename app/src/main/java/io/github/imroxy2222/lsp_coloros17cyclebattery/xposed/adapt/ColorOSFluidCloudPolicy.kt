package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeatures
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface

/**
 * ColorOS 15/16/17（OPPO / OnePlus / realme）流体云适配。
 *
 * 不用 `hasSystemCapsule` / `miniCapsuleShowing`：它们只表示“存在胶囊/媒体卡片”，
 * 后台挂着音乐 App 但未播放时也可能为 true，会导致电量环被误隐藏。
 * 也不能用 `CapsulePluginContainer` 的可见性：该容器在普通状态栏下始终是 VISIBLE。
 *
 * 这里改用插件真正显示/隐藏胶囊时会维护的“状态栏占位宽度”：
 * `CapsulePluginContainerController.capsuleWithMap`（location -> 占位宽度 px）。
 * 反编译确认插件在胶囊出现时发送 `placeholder_width`（linkage_animation_set_placeholder），
 * 胶囊消失时清零（linkage_animation_clear_placeholder）。宽度 > 0 即表示
 * 流体云正占据额头/状态栏区域，此时电量环让位隐藏。
 *
 * 通过 Hook 构造函数捕获控制器实例，主线程定时轮询，只在状态变化时回调。
 * 任何一步失败都静默降级为“不隐藏”，兼容没有这些类的 ColorOS 版本。
 */
class ColorOSFluidCloudPolicy : PollingRingVisibilityPolicy(POLL_INTERVAL_MS) {

    companion object {
        private const val TAG = "CycleBattery"

        private const val CAPSULE_CONTAINER_CONTROLLER =
            "com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController"

        private const val CAPSULE_WIDTH_MAP = "capsuleWithMap"

        private const val POLL_INTERVAL_MS = 250L
    }

    override val name: String = "ColorOS-FluidCloud"

    override val feature = AdaptFeatures.COLOROS_FLUID_CLOUD

    private val controllers = WeakInstanceRegistry()

    override fun attachPolicy(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, CAPSULE_CONTAINER_CONTROLLER, TAG) { controller ->
            controllers.add(controller)
            logPolicy(Log.INFO, "captured capsule controller: ${controller.javaClass.name}")
        }
    }

    override fun readHiddenState(): Boolean = controllers.anyLive { controller ->
        val widths = readField(controller, CAPSULE_WIDTH_MAP) as? Map<*, *>
        widths?.values?.any { it is Int && it > 0 } == true
    }
}
