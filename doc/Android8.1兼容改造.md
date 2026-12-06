# Android 8.1（API 27）兼容改造

## 背景

模块原先 `minSdk = 35`，LSPosed 最低支持 Android 8.1（API 27）。本次将模块最低版本降到 API 27，让 8.1 设备也能安装和激活。

## 依赖兼容性

| 依赖 | 最低 API |
| --- | --- |
| `libxposed service` | 26 |
| `Miuix` | 24 |
| `Compose UI` | 24 |
| `activity-compose` | 23 |
| `core-ktx` / `lifecycle` | 23 |

依赖下限是 libxposed service 的 API 26，因此 API 27 在依赖层面没有阻断。

## 主要 API 差异

| 能力 | 起始 API | 处理方式 |
| --- | --- | --- |
| `DisplayCutout` | 28 | 拆分到 API 29/30 兼容类，低版本不加载 |
| `Display.getCutout()` | 29 | API 29 兼容类 |
| `WindowManager.currentWindowMetrics` | 30 | API 30 兼容类 |
| `WindowInsets.displayCutout`（WindowMetrics） | 30 | API 30 兼容类 |
| `layoutInDisplayCutoutMode` | 28 | 28–29 用 `SHORT_EDGES`，30+ 用 `ALWAYS` |
| `setFitInsetsTypes` / `setFitInsetsSides` | 30 | `SDK_INT >= R` 才调用 |
| `Context.RECEIVER_NOT_EXPORTED` | 33 | 33+ 使用带 flags 的注册方式，旧版本用两参注册 |

## 改造内容

### 1. minSdk

`app/build.gradle.kts` 中改为：

```kotlin
minSdk = 27
```

### 2. 切孔位置兼容

新增 `xposed/compat/`：

- `CutoutCompat`：统一入口，按 `Build.VERSION.SDK_INT` 分发。
- `CutoutCompatApi29`：通过 `Display.getCutout()` 获取。
- `CutoutCompatApi30`：通过 `WindowManager.currentWindowMetrics` 获取。

`MainHook` 不再直接引用 `DisplayCutout`，避免 8.1 上加载不存在的类。两个 API 兼容类都加了 `@Keep`，防止 R8 把它们合并进主类后，又把新 API 引用带回 8.1 的加载路径。

API 27/28 没有可用的切孔查询接口，回退到屏幕顶部中央；用户可通过已有的“水平偏移”手动对齐，水平范围已按屏幕宽度自适应。

### 3. 悬浮窗参数

`MainHook` 中：

- `layoutInDisplayCutoutMode` 仅在 API 28+ 设置。
- `setFitInsetsTypes(0)` / `setFitInsetsSides(0)` 仅在 API 30+ 调用。

### 4. 动态广播注册

`CameraRingView` 和 `ColorOSRingColorScheme` 中的电池 / 省电模式广播：

- API 33+：`Context.RECEIVER_NOT_EXPORTED`。
- API 27–32：使用两参 `registerReceiver`。

### 5. 输入法

Compose 的 `WindowInsets.ime` 在 Android 11 以下可能不可靠：

- 低版本仍依赖 `adjustResize` 让窗口收缩。
- “额外上移 64dp”在低版本可能不触发，属于已知体验差异。

## 已知限制

- **API 27/28 无法自动读取切孔位置**：只能回退到屏幕顶部中央，手动偏移对齐。
- **旧系统厂商配色适配不保证**：现有 ColorOS / HyperOS 配色适配针对新版本，旧系统上会静默降级。
- **LSPosed API 版本**：需要所用 LSPosed 版本在 Android 8.1 上支持 libxposed API 102。
- **输入法额外上移**：Android 11 以下可能不生效。

## 验证清单

- [x] `./gradlew :app:assembleDebug`
- [x] `./gradlew :app:assembleRelease`
- [x] `./gradlew :app:lintDebug`
- [x] APK 清单确认 `minSdkVersion = 27`
- [ ] Android 8.1 + LSPosed 实机/模拟器：安装、激活、环形电量显示、颜色选择
- [ ] Android 15 回归：切孔定位、深浅色、输入法抬升
