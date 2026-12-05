package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed

import io.github.libxposed.api.XposedInterface

/**
 * 电量环可见性策略 —— 机型适配的唯一扩展点。
 *
 * 默认情况下电量环除“顶部应用隐藏状态栏（沉浸式全屏）”外始终显示。
 * 如果设备会在状态栏/额头区域显示其他内容（例如 ColorOS 流体云、
 * 灵动岛胶囊），只要实现本接口并在 [shouldHide] 中返回当前是否应隐藏，
 * 然后注册到 [RingVisibilityPolicies] 即可让电量环自动让位。
 *
 * 推荐继承 `adapt.EventDrivenRingVisibilityPolicy`，它已经封装好事件驱动与轮询兜底：
 *  1. 实现 `readHidden()` 读取当前状态；
 *  2. 在 `eventHookSpecs()` 中声明需要 Hook 的宿主状态变更方法；
 *  3. 必需事件源未命中时，基类自动回退到 200/250ms 轮询。
 * 也可以直接实现本接口：[attach] 中安装 Hook / 监听，[shouldHide] 返回当前状态。
 *
 * 适配新机型只需新增一个实现类：
 *  1. 在 [attach] 中安装所需的 Hook / 监听（失败时静默降级即可）；
 *  2. 在 [shouldHide] 中读取当前状态并返回 true / false；
 *  3. 在 [RingVisibilityPolicies.forDevice] 中按机型返回该实现。
 *
 * 不需要改动 MainHook、CameraRingView 或任何配置界面。
 */
interface RingVisibilityPolicy {

    /** 策略名称（仅用于日志） */
    val name: String

    /**
     * 安装事件监听（或兜底轮询）。在 SystemUI 进程启动早期调用一次，此时 Application
     * 上下文可能尚未创建，因此仅提供宿主类加载器；需要构造 Hook 时必须在这里完成，
     * 否则可能错过宿主启动阶段创建的对象。
     *
     * @param xposed 模块的 Hook 入口
     * @param hostClassLoader 宿主（SystemUI）类加载器
     * @param onChanged 可见状态变化时回调（任意线程；实现方应只在状态变化时调用）
     */
    fun attach(xposed: XposedInterface, hostClassLoader: ClassLoader, onChanged: () -> Unit)

    /** 当前是否应隐藏电量环 */
    fun shouldHide(): Boolean
}
