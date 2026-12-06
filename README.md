> 签名密钥与密码已随仓库提交，仅用于本项目的 GitHub Actions 构建。
>
> 欢迎提交 PR，合并前需要维护者审核。Release 仅由维护者推送 `<版本>-<commit数>` tag（如 `2.2-30`）触发 GitHub Actions 构建发布；versionName 自动取自 tag，无需手改。PR 合并不会自动发版，请认准 Action 发布的 Release，不接受手动上传的安装包。

# 环形电量

在挖孔摄像头周围绘制一圈电量环的 [LSPosed](https://github.com/LSPosed/LSPosed) 模块。
不修改系统界面布局，只在切孔周围添加一个不响应触摸的小窗口，适合作为系统电池图标的替代显示。

## 功能

- 电量环绘制在前置摄像头切孔周围（自动从系统 `DisplayCutout` 读取位置，低版本系统回退手动偏移）
- 颜色可自定义：普通 / 充电 / 低电量 / 省电模式 / 轨道（支持色板选择与 Hex 手动输入）
- 已适配机型（ColorOS / Flyme / HyperOS）根据状态栏背景明暗自动切换颜色，并提供深色背景专用配色
- 未充电部分绘制为灰色整圆轨道（仿 Flyme），轨道颜色可自定义（默认半透明黑，适配深浅壁纸）
- 外观可调：环大小、水平/垂直偏移、线条粗细、低电量阈值（滑条 + 数值手动输入）
- 所有配置即时生效（RemotePreferences 实时推送，无需重启系统界面）
- 横屏自动隐藏，竖屏自动恢复
- 可选隐藏桌面图标，仍可从 LSPosed 管理器启动
- 状态栏区域被占用时自动让位隐藏：
  - ColorOS：流体云胶囊、通知中心、分离式控制中心
  - HyperOS：通知中心、控制中心、灵动岛
- 可选隐藏状态栏重复元素（按机型显示开关）：
  - ColorOS：充电闪电图标
  - HyperOS：系统电量图标与百分比
- 模块内可一键重启系统界面（SystemUI），无需整机重启
- **机型适配可插拔**：可见性策略、配色方案、元素隐藏均按品牌独立实现，核心绘制逻辑无需改动
- Hook 全部带异常保护，任何失败只降级为“不隐藏”，不影响 SystemUI 稳定性

## 实测机型

| 机型 | 系统 | 已验证功能 |
| --- | --- | --- |
| OnePlus PKR110 | ColorOS 17 / Android 17 | 电量环显示、流体云显示时隐藏、左侧通知中心隐藏、右侧控制中心隐藏、沉浸式全屏隐藏 |
| Redmi Note 12 Turbo (23049RAD8C) | HyperOS 3.0 / Android 15 | 电量环显示、状态栏自动变色、左侧通知中心隐藏、右侧控制中心隐藏、灵动岛隐藏、触摸正常 |

> 仅在上述机型与系统版本实测。其他厂商机型可能需要在 `xposed/adapt`、
> `xposed/colorscheme` 或 `xposed/hide` 目录下补充对应的适配实现。
>
> 边界场景已验证：后台存在音乐 App 但未播放时电量环保持显示，仅在实际播放、
> 流体云出现或下拉面板展开时隐藏。

## 工作原理

1. **Hook 框架方法 `Instrumentation#callApplicationOnCreate`**（AOSP 上游类，永不混淆），
   在 SystemUI 进程内、Application 创建完成时拿到上下文和启动时机。
2. **Hook AOSP 上游 `CommandQueue#setTopAppHidesStatusBar(boolean)`**，
   接收 system_server 推送的沉浸式全屏信号（相册看图、视频、阅读等），电量环随之隐藏/恢复。
3. **添加小尺寸透明悬浮窗**：
   - 类型 `TYPE_STATUS_BAR_SUB_PANEL`（反射读取，失败回退 `TYPE_APPLICATION_OVERLAY`）
   - 窗口只覆盖电量环绘制区域，不占悬浮屏权限，避免部分 ROM 忽略
     `FLAG_NOT_TOUCHABLE` 时锁死整屏触摸
   - 允许进入切孔区域，且不被状态栏/导航栏 inset 推移
4. **`CameraRingView` 自绘电量环**：
   - 圆心为切孔中心，从 12 点方向顺时针绘制电量进度弧
   - 未充电部分绘制为灰色整圆轨道（仿 Flyme，颜色可配，默认半透明黑）
   - 电量与充电状态由 `ACTION_BATTERY_CHANGED` 广播驱动
5. **机型可见性策略**：按品牌安装对应的 `RingVisibilityPolicy`，
   通过 Hook 构造函数捕获宿主状态对象并轮询判断是否让位。

## 性能设计

模块运行在 SystemUI 进程内，性能目标有两个：**尽量少占用主线程**、**绘制尽可能轻**。

### 反射与 Hook

- **反射成员缓存**：机型策略每 200~250ms 轮询一次宿主对象，原先每次都要
  `getDeclaredField` / `getMethod`。现在统一由 `PolicyReflect` 按「运行时类名 + 成员名」
  缓存 `Field` / `Method`，未找到的成员用哨兵值标记，避免在不存在的方法上反复查找。
- **一次性解析**：`CameraRingView` 的 `applyConfig` / `setTopAppHidesStatusBar` /
  `setPolicyHidden` 反射方法在类加载时解析一次；窗口类型 `TYPE_STATUS_BAR_SUB_PANEL`
  也只反射读取一次并缓存。
- **状态变化才通知**：轮询只在结果与上次不同时回调，避免每次轮询都触发
  跨线程重算和窗口刷新。
- **配置只读一次**：一次配置同步只读取一次 `RemotePreferences`，
  复用于构造 LayoutParams、更新窗口布局和推送视图配置。

### 绘制

- 自绘 View 仅执行一次 `drawCircle`（轨道）+ 一次 `drawArc`（进度），无 Bitmap、无阴影，
  悬浮窗内除圆环外仍完全透明，GPU 填充面积小。
- 只在电池广播、配置变更、尺寸变化时 `postInvalidate()`，不常驻刷新。
- 电量值直接使用整数百分比，绘制路径不做多余对象分配（复用 `Paint` / `RectF`）。
- 悬浮窗尺寸只比电量环外径大 8dp 留白，避免大面积透明层参与合成。

### 模块 App

- Compose 界面中，滑条拖动使用局部状态，**松手才写入 RemotePreferences**，
  避免拖动过程中频繁 IPC。
- 输入校验的正则表达式提升为顶层常量，不在每次按键时重新构造。
- 配置监听回调统一切到主线程更新 Compose 状态，监听器保持强引用并在页面销毁时反注册
  （`RemotePreferences` 内部使用 `WeakHashMap`，弱引用监听器可能被 GC）。

### 稳定性

- 所有 Hook 设置 `ExceptionMode.PROTECTIVE`，Hooker 内部逐层 try-catch。
- 悬浮窗创建/移除、反射调用、绘制均包裹异常处理，失败只记日志，不影响 SystemUI。

## 配合系统设置

ColorOS 可在系统设置中隐藏原电池图标（设置 → 通知与状态栏 → 状态栏 → 电池图标），
隐藏后 WiFi、信号等图标会自动补位，电量环独立显示在摄像头周围；模块「元素隐藏」
还可以进一步隐藏充电时出现的闪电图标。

HyperOS 目前没有隐藏系统电池图标的设置项，可在模块「元素隐藏」中开启
「隐藏电量图标」，直接隐藏 `MiuiBatteryMeterView` 绘制的系统电量图标与百分比，
避免与电量环重复显示。

## 环境要求

- Android 8.1+（minSdk 27）
- LSPosed 框架（libxposed API 102）
- Android 8.1/9 没有切孔查询 API，摄像头不在中间时需手动调整水平偏移
- 作用域：系统界面（`com.android.systemui`，已静态锁定，无需手动勾选）

> HyperOS 早期版本曾因全屏透明窗口忽略 `FLAG_NOT_TOUCHABLE` 导致触摸失效，
> 现已改为仅覆盖摄像头周围的小窗口，触摸不受影响。

## 机型适配

机型适配有三类扩展点，均按品牌在对应的注册中心返回实现，新增机型无需改动核心逻辑：

| 扩展点 | 目录 | 注册位置 | 作用 |
| --- | --- | --- | --- |
| `RingVisibilityPolicy` | `xposed/adapt/` | `RingVisibilityPolicies.forDevice()` | 状态栏区域被占用时自动隐藏电量环 |
| `RingColorScheme` | `xposed/colorscheme/` | `RingColorSchemes.forDevice()` | 根据状态栏背景明暗自动切换配色 |
| `StatusBarHidePolicy` | `xposed/hide/` | `HidePolicies.forDevice()` | 隐藏状态栏重复元素（闪电 / 电量图标） |

以可见性策略为例：

```kotlin
class MyDeviceCapsulePolicy : RingVisibilityPolicy {
    override val name = "MyDevice-Capsule"

    override fun attach(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        onChanged: () -> Unit,
    ) {
        // Hook 构造函数捕获宿主状态对象，变化时调用 onChanged()
    }

    override fun shouldHide(): Boolean {
        // 状态栏区域被胶囊占用时返回 true
        return false
    }
}
```

1. 在对应目录下新建实现，并填写 `feature` 属性（模块界面据此展示适配功能）；
2. 在对应注册中心的 `forDevice()` 中按品牌/机型返回该实现；
3. `attach()` 中安装所需的 Hook / 监听，失败时静默降级即可。

适配类已加入 keep 规则，release 混淆不影响加载。新增品牌的界面文案统一定义在
`BatteryConfig` 的 `AdaptFeatures` / `HideFeatures` 中，展示与实际生效能力保持一致。

## 安装

1. 在 LSPosed 管理器中启用本模块
2. 重启系统界面（或 `adb shell killall com.android.systemui`）
3. 打开模块 App 调整参数

无需重启手机；重启 SystemUI 后配置即可生效。

## 构建

| 组件 | 版本 |
| --- | --- |
| Gradle | 9.9.0 |
| Android Gradle Plugin | 9.5.3 |
| Kotlin | 2.5.0 |
| Compose BOM | 2026.12.00 |
| Miuix | 0.9.5-rc04 |
| compileSdk / targetSdk | 37.2 / 37 |
| minSdk | 27 |
| libxposed API / service | 102.0.0 |

```bash
./gradlew assembleDebug          # 调试包
./gradlew testDebugUnitTest      # 单元测试
./gradlew assembleRelease        # 发布包（R8 优化）
```

版本号无需手改：

- `versionCode` = 当前分支 commit 数（`git rev-list --count HEAD`）
- `versionName` = 最近可达的语义化 tag `<版本>-<commit数>` 的版本部分

## 文件结构

```
app/src/main/java/io/github/imroxy2222/lsp_coloros17cyclebattery/
├── MainActivity.kt                 # Compose + Miuix 配置界面
├── ui/theme/                       # Miuix 主题
└── xposed/
    ├── MainHook.kt                 # 模块入口、Hook、悬浮窗管理
    ├── CameraRingView.kt           # 电量环自绘 View
    ├── BatteryConfig.kt            # 配置键、默认值、机型识别与适配功能文案
    ├── RingVisibilityPolicy.kt     # 机型可见性扩展接口
    ├── RingVisibilityPolicies.kt   # 按品牌选择可见性策略
    ├── adapt/
    │   ├── PolicyReflect.kt                  # 共享反射 / Hook 工具（带缓存）
    │   ├── PollingRingVisibilityPolicy.kt    # 轮询式可见性策略基类
    │   ├── WeakInstanceRegistry.kt           # 宿主实例弱引用注册表
    │   ├── ColorOSFluidCloudPolicy.kt        # ColorOS 流体云
    │   ├── ColorOSShadePolicy.kt             # ColorOS 通知中心 / 控制中心
    │   ├── HyperOSIslandPolicy.kt            # HyperOS 灵动岛
    │   └── HyperOSShadePolicy.kt             # HyperOS 通知中心 / 控制中心
    ├── colorscheme/
    │   ├── RingColorScheme.kt                     # 配色扩展接口
    │   ├── RingColorSchemes.kt                    # 按品牌选择配色方案
    │   ├── DarkIconDispatcherRingColorScheme.kt   # 状态栏明暗监听共用基类
    │   ├── ColorOSRingColorScheme.kt              # ColorOS 自动变色
    │   ├── HyperOSRingColorScheme.kt              # HyperOS 自动变色
    │   └── FlymeRingColorScheme.kt                # Flyme 自动变色
    ├── hide/
    │   ├── StatusBarHidePolicy.kt                 # 状态栏元素隐藏扩展接口
    │   ├── HideFeature.kt                         # 隐藏功能目录与文案
    │   ├── HidePolicies.kt                        # 按品牌选择隐藏策略
    │   ├── ColorOSChargingIconHidePolicy.kt       # ColorOS 充电闪电隐藏
    │   └── HyperOSBatteryIconHidePolicy.kt        # HyperOS 电量图标隐藏
    └── compat/
        ├── CutoutCompat.kt                        # 切孔信息分版本入口
        ├── CutoutCompatApi29.kt                   # Android 10 实现
        └── CutoutCompatApi30.kt                   # Android 11+ 实现
```

## 说明与排查

- 电量环窗口为仅覆盖摄像头周围的小尺寸系统内部窗口，不占用悬浮窗权限，
  不会触发其他应用的触摸遮挡检测（`FLAG_WINDOW_IS_OBSCURED`）
- 锁屏界面下电量环不可见（被锁屏窗口覆盖），解锁后恢复
- 打开前置摄像头预览（自拍/视频通话）时电量环会叠在预览画面上，属预期行为
- 找不到摄像头切孔的设备会回退绘制在屏幕顶部中央，可用偏移参数微调
- 排查问题：`adb logcat | grep CycleBattery`
  - 关键成功日志：`camera ring overlay added`
  - 策略安装日志：`attached ring visibility policy: <名称>`
  - 状态切换日志：`... hide ring = true/false`

## 许可证

本项目基于 [MIT License](LICENSE) 开源。
