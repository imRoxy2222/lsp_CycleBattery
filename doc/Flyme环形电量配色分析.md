# Flyme 环形电量配色与实现分析

分析对象：魅族 17 Pro（Flyme 10.5.0.0A / Android 13 / SystemUI 10.2.2）

分析目标：搞清 Flyme 自带「环形电量」在普通、充电、低电量、省电模式下的颜色取值与切换逻辑，
并给本模块（ColorOS/HyperOS 环形电量）提供配色参照。

> 结论基于对手机内 `SystemUI.apk` 的反编译，以及真机截图逐像素取色验证。

## 一、实现位置

环形电量由 SystemUI 自己绘制，不在 `com.meizu.battery`（MzBatteryManager）里。

| 项目 | 内容 |
| --- | --- |
| 绘制类 | `com.android.flyme.statusbar.battery.CircleBatteryLottieAnimationView` |
| 挂载类 | `com.flyme.systemui.camera.CameraStateController` |
| 布局 | `res/layout/camera_black_circle.xml` |
| 开关 | `Settings.System.statusbar_battery_style == 1` |
| APK | `/system_ext/priv-app/SystemUI/SystemUI.apk` |

`CircleBatteryLottieAnimationView` 名字里虽然带 Lottie，但类里重写了 `onDraw`，
完全用 `Canvas.drawArc` 手绘，没有调用父类绘制逻辑，颜色和动画都不来自 Lottie 资源。

`CameraStateController` 在构造时 inflate `camera_black_circle.xml`，取出
`R.id.circle_battery`（即该 View），然后用一个系统窗口把它放到挖孔位置。

## 二、窗口与绘制参数

以魅族 17 Pro（1080×2340，density 440）为例：

| 参数 | 值 | 说明 |
| --- | --- | --- |
| 环形 View 尺寸 | 65 × 65 px | `stat_sys_circle_battery_rect_width/height` |
| 描边宽度 | 10 px | `stat_sys_circle_battery_stroke_width` |
| 承载窗口尺寸 | 74 × 74 px | `battery_circle_width/height` |
| 窗口位置 | 以挖孔中心 (984, 58) 为中心 | `battery_circle_x/y = 96/58`，减去半个窗口 |
| 窗口类型 | 2024 | 系统内部窗口，`PixelFormat.TRANSLUCENT` |
| 重力 | TOP \| RIGHT | 魅族 17 Pro 分支 |

绘制方式：

- 先画完整 360° 轨道圆
- 再从 12 点方向（起始角 `-90°`）顺时针画进度弧
- 每 1% 对应 `3.6°`
- 圆头笔帽 `Paint.Cap.ROUND`
- 电量 93%～99% 固定按 93% 绘制（留一个小缺口），100% 才画满整圈
- 电量 < 0 时按 0 处理

显示条件（`CameraStateController.shouldShowCircleBatteryView`）：

- 竖屏
- 非全屏
- 通知中心/控制中心未展开
- 没有进入休眠
- 前置摄像头没有打开（摄像头打开时该窗口让给相机动画）

## 三、变色逻辑

核心在 `CircleBatteryLottieAnimationView.apply()` 和 `onDarkChanged()`：

```java
// onDarkChanged:
// darkIntensity > 0.5 表示浅色背景（状态栏需要深色图标）
boolean isDark = darkIntensity > 0.5f;

// apply:
mBgPaintColor = isDark ? mCircleBgUnderWhite : mCircleBgUnderDark;
mPaintColor   = isDark ? mNormalWhiteBgColor  : mNormalDarkBgColor;

if (level >= 0 || charging) {
    if (lowPowerMode)     mPaintColor = mLowPowerModeColor; // 省电模式
    if (charging)         mPaintColor = mChargingColor;     // 充电优先
    else if (level < 10)  mPaintColor = mCriticalLevelColor;
}

mBgPaint.setColor(mBgPaintColor);
mBgPaint.setAlpha(30); // 轨道统一 30/255 透明度
```

几个容易误读的点：

- `mIsDark` 实际表示「深色图标 = 浅色背景」，不是「背景是深色」。
- `mNormalWhiteBgColor` 指的是「浅色背景用的普通色」，它的值其实是蓝色。
- `mNormalDarkBgColor` 指的是「深色背景用的普通色」，它的值是白色。
- 普通色是硬切换，不是渐变：只在 `darkIntensity > 0.5` 这个阈值上二选一。
- 普通色本身完全不透明，代码里没有额外 alpha。

省电模式判断：

```java
mLowPowerMode = Settings.Secure.getIntForUser(
        resolver, "mz_current_power_mode", 0, -2) == 2;
```

## 四、颜色取值总表

代码中的常量都是硬编码，没有资源覆盖：

| 用途 | 条件 | 十进制 | ARGB | HEX |
| --- | --- | --- | --- | --- |
| 普通·浅色背景 | `darkIntensity > 0.5` | -16217089 | `0xFF088BFF` | **#088BFF** |
| 普通·深色背景 | `darkIntensity <= 0.5` | -1 | `0xFFFFFFFF` | **#FFFFFF** |
| 充电 | `charging == true` | -14626797 | `0xFF20D013` | **#20D013** |
| 省电模式 | 未充电，`mz_current_power_mode == 2` | -21466 | `0xFFFFAC26` | **#FFAC26** |
| 电量 < 10% | 未充电、非省电模式 | -638961 | `0xFFF6400F` | **#F6400F** |
| 轨道·浅色背景 | 与普通色同一分支 | -16777216 | 先设 `0xFF000000`，再 `setAlpha(30)` | 黑色 @ 30/255 |
| 轨道·深色背景 | 与普通色同一分支 | -1 | 先设 `0xFFFFFFFF`，再 `setAlpha(30)` | 白色 @ 30/255 |

颜色优先级：

1. 充电 → 绿色 `#20D013`（最高）
2. 未充电且省电模式 → 橙色 `#FFAC26`
3. 未充电、非省电、电量 < 10% → 红色 `#F6400F`
4. 其余 → 浅底蓝 `#088BFF` / 深底白 `#FFFFFF`

轨道透明度：`30 / 255 ≈ 11.76%`，因此实际叠加结果：

| 背景 | 轨道合成色 |
| --- | --- |
| 纯白 `#FFFFFF` | `#E1E1E1` |
| 纯黑 `#000000` | `#1E1E1E` |
| 任意背景色 | 背景色与黑/白按 30/255 混合 |

## 五、真机取色验证

用 `dumpsys battery` 和 `settings` 临时模拟各状态，截屏后按切孔中心逐像素采样，
验证结束后已用 `dumpsys battery reset` 和删除临时设置恢复。

| 场景 | 环颜色实测 | 轨道实测 |
| --- | --- | --- |
| 白色背景、未充电 70% | `#088BFF` | `#E1E1E1` |
| 深色/彩色壁纸、未充电 | `#FFFFFF` | (190,190,133)，即白 @30 叠在 `#B5B575` 上 |
| 充电 | `#20D013` | 按背景规则 |
| 5% 未充电 | `#F6400F` | `#E1E1E1` |
| 省电模式 | `#FFAC26` | `#E1E1E1` |

截图取色与代码常量完全一致，可以确认没有额外的系统级调色或透明度处理。

## 六、锁屏分支

锁屏时颜色选择不走状态栏的 `DarkIconDispatcher`，而是取锁屏壁纸顶部区域解析结果：

```java
mKeyguardColor = AutoColorUtil.getInstance(context).getCurrentColor(true, 1);
boolean dark = true;
if (mKeyguardColor == -1) {
    dark = false;
}
```

`LockWorkRunnable` 会根据壁纸亮度给 `mTopAreaColor` 赋值：

- 浅色锁屏壁纸：`mTopAreaColor = 0xFF000000`（黑）→ 判为浅底 → 蓝色
- 深色壁纸 / 无法判断：`mTopAreaColor = -1`（白）→ 判为深底 → 白色

也就是说锁屏同样遵循「浅底蓝、深底白」，只是判断来源换成了锁屏壁纸顶部区域颜色。

## 七、与本模块默认值的差异

> 以下为本模块**改造前**的默认值，便于对照；当前代码已按第九节完成改造。

本模块当前默认值（`BatteryConfig.kt`）：

| 项目 | 模块默认值 | Flyme 实际值 |
| --- | --- | --- |
| 普通色 | `#2196F3` | 浅底 `#088BFF` / 深底 `#FFFFFF` |
| 充电色 | `#31CA56` | `#20D013` |
| 低电量色 | `#2196F3` | 电量 < 10% 时 `#F6400F` |
| 轨道色 | 固定 `0x1F000000`（黑 @ 12.2%） | 浅底黑 @30 / 深底白 @30 自适应 |

`#2196F3` 正好是模块的 `DEFAULT_COLOR_NORMAL`，不是 Flyme 的蓝色。
Flyme 的蓝色更饱和，为 `#088BFF`。

另外：

- 模块目前只有一种普通色，而 Flyme 是「浅底蓝 / 深底白」两种。
- 模块轨道固定为半透明黑，在深色背景上几乎不可见；Flyme 在深色背景会换成半透明白。

## 八、复现与验证方法

反编译：

```bash
adb pull /system_ext/priv-app/SystemUI/SystemUI.apk
jadx --no-res -d out SystemUI.apk
# 关键文件：
# out/sources/com/android/flyme/statusbar/battery/CircleBatteryLottieAnimationView.java
# out/sources/com/flyme/systemui/camera/CameraStateController.java
```

真机验证（会临时修改系统状态，验证后务必恢复）：

```bash
# 确认环形电量已开启
adb shell settings get system statusbar_battery_style

# 模拟未充电
adb shell dumpsys battery unplug
adb shell dumpsys battery set status 3

# 模拟不同电量
adb shell dumpsys battery set level 5

# 模拟省电模式
adb shell settings put secure mz_current_power_mode 2

# 截图
adb exec-out screencap -p > shot.png

# 恢复
adb shell dumpsys battery reset
adb shell settings delete secure mz_current_power_mode
```

切孔中心坐标可通过 `dumpsys window displays` 中的 `mDisplayCutout` 获取；
魅族 17 Pro 的挖孔中心为 (984, 58)。

## 九、对模块的改造方向

如果希望普通态完全对齐 Flyme，需要：

1. 普通色拆成两种：浅底 `#088BFF`、深底 `#FFFFFF`。
2. 获取当前状态栏背景明暗。系统内可用 `DarkIconDispatcher` 的 `darkIntensity`，
   或以 `darkIntensity > 0.5f` 作为「浅色背景」的判断。
3. 轨道也跟随同一分支：浅底 `0x1E000000`，深底 `0x1EFFFFFF`。
4. 若要完全对齐状态色，可一并调整为：
   - 充电 `#20D013`
   - 低电量（<10%）`#F6400F`
   - 省电模式 `#FFAC26`

需要注意：本模块运行在 SystemUI 进程内，可以直接注册 `DarkIconDispatcher.DarkReceiver`
来接收状态栏明暗变化；具体接入方式需要结合模块现有的 `CameraRingView` 配置刷新流程。

> 以上改造已落地到模块代码：普通色与轨道色拆成浅底/深底两套，通过
> `DarkIconDispatcherImpl#mDarkIntensity` 自动切换；默认色值改为 Flyme 的
> `#088BFF / #FFFFFF / #20D013 / #F6400F / #FFAC26`，并新增省电模式状态。
>
> 魅族专用实现在 `FlymeRingColorScheme`：背景明暗读取
> `DarkIconDispatcherImpl#mDarkIntensity`，省电模式监听
> `Settings.Secure.mz_current_power_mode`（值为 2），与系统自带环形电量一致。
