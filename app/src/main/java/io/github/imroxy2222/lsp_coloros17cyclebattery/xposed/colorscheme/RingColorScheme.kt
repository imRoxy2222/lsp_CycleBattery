package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme

import android.content.Context
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeature
import io.github.libxposed.api.XposedInterface

/**
 * 电量环配色环境（与厂商无关）。
 *
 * @property darkBackground 电量环所在区域（状态栏/额头）的背景是否为深色。
 *   `null` 表示当前无法判断（例如宿主对象尚未创建），此时使用通用颜色。
 * @property powerSaveMode 系统省电模式是否开启。
 */
data class RingColorEnvironment(
    val darkBackground: Boolean? = null,
    val powerSaveMode: Boolean = false,
)

/**
 * 电量环配色适配 —— 机型配色适配的唯一扩展点。
 *
 * 不同厂商判断“状态栏背景明暗 / 省电模式”的私有实现各不相同（Flyme 用
 * `darkIntensity`、ColorOS 用 `DarkIconDispatcher`、其他 ROM 可能另有来源），
 * 因此把这类差异收敛到本接口，向电量环只暴露与厂商无关的
 * [RingColorEnvironment]。未适配的机型不会创建本接口的实现，电量环保持
 * 基础四色，不受深色背景/省电模式影响。
 *
 * 适配新机型只需新增一个实现类：
 *  1. 在 [attach] 中安装所需的 Hook / 监听（失败时静默降级即可）；
 *  2. 需要 Context 的监听（如标准省电模式广播）放到 [onContextAvailable]；
 *  3. 在 [currentEnvironment] 中读取并返回当前环境；
 *  4. 在 [RingColorSchemes.forDevice] 中按机型返回该实现。
 *
 * 不需要改动 MainHook、CameraRingView 或任何配置界面。
 */
interface RingColorScheme {

    /** 适配名称（仅用于日志） */
    val name: String

    /** 该适配实现的配色功能（供模块界面展示） */
    val feature: AdaptFeature

    /**
     * 安装配色信号监听。在 SystemUI 进程启动早期调用一次，此时 Application
     * 上下文可能尚未创建，因此仅提供宿主类加载器；需要 Hook 构造函数的实现
     * 必须在这里完成，否则可能错过宿主启动阶段创建的对象。
     *
     * @param xposed 模块的 Hook 入口
     * @param hostClassLoader 宿主（SystemUI）类加载器
     * @param onChanged 配色环境可能变化时回调（任意线程；实现方应只在变化时调用）
     */
    fun attach(xposed: XposedInterface, hostClassLoader: ClassLoader, onChanged: () -> Unit)

    /**
     * SystemUI Application 创建后回调一次，用于注册需要 Context 的监听
     * （例如标准省电模式广播）。默认不做任何事。
     */
    fun onContextAvailable(context: Context, onChanged: () -> Unit) {}

    /** 当前配色环境；无法判断背景明暗时 [RingColorEnvironment.darkBackground] 返回 null */
    fun currentEnvironment(): RingColorEnvironment
}
