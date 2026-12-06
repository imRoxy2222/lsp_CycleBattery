package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide

import io.github.libxposed.api.XposedInterface

/**
 * 状态栏元素隐藏策略 —— 机型适配的唯一扩展点。
 *
 * 实现类在 SystemUI 进程内 Hook 厂商私有实现，把指定元素从状态栏中隐藏。
 * 未适配的机型不会创建实现，配置界面也不会展示对应开关。
 *
 * 适配新机型只需：
 *  1. 在 [io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig]
 *     新增开关键、默认值与 [io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig.Cfg] 字段；
 *  2. 在 [HideFeatures] 登记功能文案，并加入该机型的 `forDevice()`；
 *  3. 新建实现类，并在 [HidePolicies.forDevice] 中按机型返回。
 */
interface StatusBarHidePolicy {

    /** 策略名称（仅用于日志） */
    val name: String

    /** 该策略对应的隐藏功能（与界面共用同一份文案 / 开关键） */
    val feature: HideFeature

    /**
     * 安装 Hook。在 SystemUI 进程启动早期调用一次。
     *
     * @param isEnabled 每次决策时读取最新开关状态（读取失败按关闭处理）
     */
    fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        isEnabled: () -> Boolean,
    )

    /** 开关变化时调用（主线程）：立即恢复或重新隐藏已捕获的控件 */
    fun onToggleChanged()
}
