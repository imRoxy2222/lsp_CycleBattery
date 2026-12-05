package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.hookConstructors
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.PolicyReflect.readField
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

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
 * 事件源：插件更新占位宽度后会调用 `CapsulePluginContainerController#notifyRect`，
 * 因此 Hook 该方法即可在状态变化后立即重算；类/方法未命中时由基类回退 250ms 轮询。
 * 任何一步失败都静默降级为“不隐藏”，兼容没有这些类的 ColorOS 版本。
 */
internal class ColorOSFluidCloudPolicy :
    EventDrivenRingVisibilityPolicy("ColorOS-FluidCloud", pollIntervalMs = 250L) {

    companion object {
        private const val CAPSULE_CONTAINER_CONTROLLER =
            "com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController"

        private const val CAPSULE_WIDTH_MAP = "capsuleWithMap"
    }

    /** 已捕获的胶囊控制器（弱引用，避免影响 SystemUI 回收） */
    private val controllers = CopyOnWriteArrayList<WeakReference<Any>>()

    override fun installCaptureHooks(xposed: XposedInterface, hostClassLoader: ClassLoader) {
        hookConstructors(xposed, hostClassLoader, CAPSULE_CONTAINER_CONTROLLER, logTag) { controller ->
            controllers.add(WeakReference(controller))
            log(Log.INFO, "captured capsule controller: ${controller.javaClass.name}")
        }
    }

    override fun eventHookSpecs(): List<EventHookSpec> = listOf(
        EventHookSpec(CAPSULE_CONTAINER_CONTROLLER, setOf("notifyRect")),
    )

    override fun readHidden(): Boolean {
        val iterator = controllers.iterator()
        while (iterator.hasNext()) {
            val controller = iterator.next().get()
            if (controller == null) {
                iterator.remove()
                continue
            }
            val widths = readField(controller, CAPSULE_WIDTH_MAP) as? Map<*, *> ?: continue
            if (widths.values.any { it is Int && it > 0 }) return true
        }
        return false
    }

    override val stateChangeMessage: String
        get() = "fluid cloud placeholder changed"
}
