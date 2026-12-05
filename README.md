> 签名密钥与密码已随仓库提交，仅用于本项目的 GitHub Actions 构建。
>
> 欢迎提交 PR，合并前需要维护者审核。Release 仅由维护者推送 `<版本>-<commit数>` tag（如 `2.2-30`）触发 GitHub Actions 构建发布；versionName 自动取自 tag，无需手改。PR 合并不会自动发版，请认准 Action 发布的 Release，不接受手动上传的安装包。

# 环形电量

在挖孔摄像头周围绘制一圈电量环的 [LSPosed](https://github.com/LSPosed/LSPosed) 模块。

## 功能

- 电量环绘制在前置摄像头切孔周围（自动从系统 `DisplayCutout` 读取位置）
- 三态颜色可自定义：普通 / 充电 / 低电量（支持色板选择与 Hex 手动输入）
- 外观可调：环大小、水平/垂直偏移、线条粗细（滑条 + 数值手动输入）
- 所有配置即时生效（RemotePreferences 实时推送，无需重启系统界面）
- 横屏自动隐藏，竖屏自动恢复
- 可选隐藏桌面图标，从 LSPosed 管理器启动
- 状态栏区域被占用时自动隐藏：ColorOS 流体云胶囊、ColorOS 通知中心/控制中心；
  HyperOS 通知中心/控制中心、灵动岛
- **机型适配可插拔**：在 `xposed/adapt` 下按机型实现 `RingVisibilityPolicy`，
  核心绘制逻辑无需改动；Hook 均带异常保护，不影响 SystemUI 稳定性

## 实测机型

| 机型 | 系统 | 已验证功能 |
| --- | --- | --- |
| OnePlus PKR110 | ColorOS 17 / Android 17 | 电量环显示、流体云显示时隐藏、左侧通知中心隐藏、右侧控制中心隐藏、沉浸式全屏隐藏 |
| Redmi Note 12 Turbo (23049RAD8C) | HyperOS 3.0 / Android 15 | 电量环显示、左侧通知中心隐藏、右侧控制中心隐藏、灵动岛隐藏、触摸正常 |

> 仅在上述机型与系统版本实测。其他 ColorOS / 厂商机型可能需要在 `xposed/adapt`
> 目录下补充对应的 `RingVisibilityPolicy` 实现。
>
> 边界场景已验证：后台存在音乐 App 但未播放时电量环保持显示，仅在实际播放、
> 流体云出现或下拉面板展开时隐藏。

## 配合系统设置

ColorOS 可在系统设置中隐藏原电池图标（设置 → 通知与状态栏 → 状态栏 → 电池图标），
隐藏后 WiFi、信号等图标会自动补位，电量环独立显示在摄像头周围。

HyperOS 目前没有隐藏系统电池图标的设置项，会同时显示系统电池图标与电量环。
其电池图标由 MIUI 私有视图 `MiuiBatteryMeterView` 绘制，本模块暂未实现隐藏。

## 环境要求

- Android 15+（minSdk 35）
- LSPosed 框架（libxposed API 102）
- 作用域：系统界面（`com.android.systemui`，已静态锁定，无需手动勾选）

> HyperOS 早期版本曾因全屏透明窗口忽略 `FLAG_NOT_TOUCHABLE` 导致触摸失效，
> 现已改为仅覆盖摄像头周围的小窗口，触摸不受影响。

## 机型适配

`RingVisibilityPolicy` 是唯一的机型扩展点：

1. 在 `app/src/main/java/io/github/imroxy2222/lsp_coloros17cyclebattery/xposed/adapt/`
   下新建实现；
2. 在 `RingVisibilityPolicies.forDevice()` 中按品牌/机型返回该实现；
3. `shouldHide()` 返回 `true` 时电量环隐藏，`false` 时恢复显示。

适配类位于 `xposed.adapt` 包，已加入 keep 规则，release 混淆不影响加载。

## 安装

1. 在 LSPosed 管理器中启用本模块
2. 重启系统界面（或 `adb shell killall com.android.systemui`）
3. 打开模块 App 调整参数

## 说明

- 电量环窗口为仅覆盖摄像头周围的小尺寸系统内部窗口，不占用悬浮窗权限，
  不会触发其他应用的触摸遮挡检测（`FLAG_WINDOW_IS_OBSCURED`）
- 锁屏界面下电量环不可见（被锁屏窗口覆盖）
