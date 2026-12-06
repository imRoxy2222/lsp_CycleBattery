package io.github.imroxy2222.lsp_coloros17cyclebattery

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import io.github.imroxy2222.lsp_coloros17cyclebattery.ui.theme.ColorOS17CycleBatteryTheme
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.hide.HideFeatures
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

private object NoOpServiceListener : XposedServiceHelper.OnServiceListener {
    override fun onServiceBind(service: XposedService) = Unit
    override fun onServiceDied(service: XposedService) = Unit
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ColorOS17CycleBatteryTheme {
                SettingsScreen()
            }
        }
    }
}

@Composable
fun SettingsScreen() {
    var prefs by remember { mutableStateOf<SharedPreferences?>(null) }
    var serviceBound by remember { mutableStateOf(false) }
    var cfg by remember { mutableStateOf(BatteryConfig.defaults()) }

    DisposableEffect(Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

        val listener = object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                // 回调线程不保证是主线程，且状态属于 Compose，统一切到主线程
                mainHandler.post {
                    if (prefs != null) return@post
                    runCatching {
                        val p = service.getRemotePreferences(BatteryConfig.PREF_GROUP)
                        // RemotePreferences 用 WeakHashMap 保存监听器，必须持有强引用
                        val l = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
                            val latest = BatteryConfig.read(sp)
                            mainHandler.post { cfg = latest }
                        }
                        p.registerOnSharedPreferenceChangeListener(l)
                        prefListener = l
                        prefs = p
                        cfg = BatteryConfig.read(p)
                        serviceBound = true
                    }.onFailure { it.printStackTrace() }
                }
            }

            override fun onServiceDied(service: XposedService) {
                mainHandler.post {
                    prefListener?.let { prefs?.unregisterOnSharedPreferenceChangeListener(it) }
                    prefListener = null
                    serviceBound = false
                    prefs = null
                }
            }
        }
        XposedServiceHelper.registerListener(listener)
        onDispose {
            prefListener?.let { prefs?.unregisterOnSharedPreferenceChangeListener(it) }
            prefListener = null
            // XposedServiceHelper 没有反注册 API，且静态持有最后一个监听器。
            // 用无状态监听器替换，避免 Activity 与 Compose 状态被静态引用。
            XposedServiceHelper.registerListener(NoOpServiceListener)
        }
    }

    fun commit(block: (SharedPreferences.Editor) -> Unit) {
        prefs?.edit { block(this) }
    }

    val context = LocalContext.current
    var launcherHidden by remember { mutableStateOf(isLauncherHidden(context)) }
    var showResetColors by remember { mutableStateOf(false) }
    var showRestartSystemUi by remember { mutableStateOf(false) }
    // 仅配色适配机型（如 ColorOS）提供 深色背景 / 省电模式 扩展颜色
    val colorAdapted = remember { BatteryConfig.isRingColorAdapted() }
    val systemOs = remember { BatteryConfig.systemOsName() }
    // 水平偏移是相对摄像头切孔中心的微调；ROM 未上报切孔时会回退到屏幕中央，
    // 因此把可调范围按窗口宽度放宽，保证角落打孔也能手动对齐。
    val density = LocalDensity.current
    val windowWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val offsetXLimit = remember(windowWidthDp) {
        maxOf(BatteryConfig.OFFSET_MAX_DP, windowWidthDp / 2f + 24f)
    }
    // 输入法弹出后，系统只会把输入框抬到刚好不被遮挡的位置；这里额外上移一点，
    // 让输入框和键盘之间留出可视余量。
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val scrollState = rememberScrollState()
    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            delay(200)
            scrollState.animateScrollBy(with(density) { 96.dp.toPx() })
        }
    }

    fun resetColors() {
        val defaults = BatteryConfig.defaults()
        cfg = cfg.copy(
            colorNormal = defaults.colorNormal,
            colorNormalDark = defaults.colorNormalDark,
            colorCharging = defaults.colorCharging,
            colorLow = defaults.colorLow,
            colorPowerSave = defaults.colorPowerSave,
            colorTrack = defaults.colorTrack,
            colorTrackDark = defaults.colorTrackDark,
        )
        commit { editor ->
            editor.putInt(BatteryConfig.KEY_COLOR_NORMAL, defaults.colorNormal)
            editor.putInt(BatteryConfig.KEY_COLOR_NORMAL_DARK, defaults.colorNormalDark)
            editor.putInt(BatteryConfig.KEY_COLOR_CHARGING, defaults.colorCharging)
            editor.putInt(BatteryConfig.KEY_COLOR_LOW, defaults.colorLow)
            editor.putInt(BatteryConfig.KEY_COLOR_POWER_SAVE, defaults.colorPowerSave)
            editor.putInt(BatteryConfig.KEY_COLOR_TRACK, defaults.colorTrack)
            editor.putInt(BatteryConfig.KEY_COLOR_TRACK_DARK, defaults.colorTrackDark)
        }
    }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = "安卓通用环形电量",
            )
        },
        floatingActionButton = {
            if (!imeVisible) {
                FloatingActionButton(
                    onClick = { showRestartSystemUi = true },
                ) {
                    Icon(
                        painter = rememberSymbolPainter(
                            MiuixIcons.Symbol.Refresh,
                            defaultSize = 26.dp,
                        ),
                        contentDescription = "重启系统界面",
                        tint = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(scrollState),
        ) {
            Column(
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ConnectionCard(serviceBound)

                SectionTitle("功能开关")
                Card(modifier = Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        checked = cfg.enabled,
                        onCheckedChange = { v ->
                            cfg = cfg.copy(enabled = v)
                            commit { it.putBoolean(BatteryConfig.KEY_ENABLED, v) }
                        },
                        title = "启用模块",
                        summary = "在摄像头开孔周围绘制电量环",
                    )
                    RowDivider()
                    SwitchPreference(
                        checked = launcherHidden,
                        onCheckedChange = { v ->
                            setLauncherHidden(context, v)
                            launcherHidden = v
                        },
                        title = "隐藏桌面图标",
                        summary = "隐藏后仅可从 LSPosed 管理器的“启动”按钮进入",
                    )
                }

                SectionTitle("适配功能")
                val adaptedFeatures = remember { BatteryConfig.adaptedFeatures() }
                Card(modifier = Modifier.fillMaxWidth()) {
                    if (adaptedFeatures.isEmpty()) {
                        FeatureRow(
                            title = "无特殊适配功能，仅基础功能",
                            summary = "当前系统 $systemOs 暂无机型专属适配，电量环仍可正常使用。",
                        )
                    } else {
                        adaptedFeatures.forEachIndexed { index, feature ->
                            if (index > 0) RowDivider()
                            FeatureRow(title = feature.title, summary = feature.summary)
                        }
                    }
                }

                SectionTitle("元素隐藏")
                val hideFeatures = remember { HideFeatures.forDevice() }
                Card(modifier = Modifier.fillMaxWidth()) {
                    if (hideFeatures.isEmpty()) {
                        FeatureRow(
                            title = "无特殊隐藏功能",
                            summary = "当前系统 $systemOs 暂无可隐藏的状态栏元素，可在系统设置中自行调整。",
                        )
                    } else {
                        hideFeatures.forEachIndexed { index, feature ->
                            if (index > 0) RowDivider()
                            SwitchPreference(
                                checked = BatteryConfig.isHideEnabled(cfg, feature.key),
                                onCheckedChange = { v ->
                                    cfg = BatteryConfig.withHideEnabled(cfg, feature.key, v)
                                    commit { it.putBoolean(feature.key, v) }
                                },
                                title = feature.title,
                                summary = feature.summary,
                            )
                        }
                    }
                }

                SectionTitle("外观")
                Card(modifier = Modifier.fillMaxWidth()) {
                    SliderRow(
                        label = "环外径",
                        value = cfg.sizeDp,
                        range = BatteryConfig.SIZE_MIN_DP..BatteryConfig.SIZE_MAX_DP,
                        decimals = 0,
                        unit = "dp",
                    ) { v ->
                        cfg = cfg.copy(sizeDp = v)
                        commit { it.putFloat(BatteryConfig.KEY_SIZE_DP, v) }
                    }
                    RowDivider()
                    SliderRow(
                        label = "水平偏移（右为正）",
                        value = cfg.offsetXDp,
                        range = -offsetXLimit..offsetXLimit,
                        decimals = 1,
                        unit = "dp",
                    ) { v ->
                        cfg = cfg.copy(offsetXDp = v)
                        commit { it.putFloat(BatteryConfig.KEY_OFFSET_X_DP, v) }
                    }
                    RowDivider()
                    SliderRow(
                        label = "垂直偏移（下为正）",
                        value = cfg.offsetYDp,
                        range = BatteryConfig.OFFSET_MIN_DP..BatteryConfig.OFFSET_MAX_DP,
                        decimals = 1,
                        unit = "dp",
                    ) { v ->
                        cfg = cfg.copy(offsetYDp = v)
                        commit { it.putFloat(BatteryConfig.KEY_OFFSET_Y_DP, v) }
                    }
                    RowDivider()
                    SliderRow(
                        label = "线条粗细",
                        value = cfg.strokeWidthDp,
                        range = BatteryConfig.STROKE_MIN_DP..BatteryConfig.STROKE_MAX_DP,
                        decimals = 1,
                        unit = "dp",
                    ) { v ->
                        cfg = cfg.copy(strokeWidthDp = v)
                        commit { it.putFloat(BatteryConfig.KEY_STROKE_DP, v) }
                    }
                    RowDivider()
                    SliderRow(
                        label = "低电量阈值",
                        value = cfg.lowLevelThreshold.toFloat(),
                        range = BatteryConfig.LOW_LEVEL_MIN.toFloat()..BatteryConfig.LOW_LEVEL_MAX.toFloat(),
                        decimals = 0,
                        unit = "%",
                    ) { v ->
                        val i = v.roundToInt()
                        cfg = cfg.copy(lowLevelThreshold = i)
                        commit { it.putInt(BatteryConfig.KEY_LOW_LEVEL, i) }
                    }
                }

                SectionTitle("状态颜色 · 基础（浅色背景/默认状态）")
                Card(modifier = Modifier.fillMaxWidth()) {
                    ColorRow(
                        label = "普通状态",
                        current = cfg.colorNormal,
                    ) { c ->
                        cfg = cfg.copy(colorNormal = c)
                        commit { it.putInt(BatteryConfig.KEY_COLOR_NORMAL, c) }
                    }
                    RowDivider()
                    ColorRow(
                        label = "充电状态",
                        current = cfg.colorCharging,
                    ) { c ->
                        cfg = cfg.copy(colorCharging = c)
                        commit { it.putInt(BatteryConfig.KEY_COLOR_CHARGING, c) }
                    }
                    RowDivider()
                    ColorRow(
                        label = "低电量状态",
                        current = cfg.colorLow,
                    ) { c ->
                        cfg = cfg.copy(colorLow = c)
                        commit { it.putInt(BatteryConfig.KEY_COLOR_LOW, c) }
                    }
                    RowDivider()
                    ColorRow(
                        label = "省电模式（未充电）",
                        current = cfg.colorPowerSave,
                    ) { c ->
                        cfg = cfg.copy(colorPowerSave = c)
                        commit { it.putInt(BatteryConfig.KEY_COLOR_POWER_SAVE, c) }
                    }
                    RowDivider()
                    ColorRow(
                        label = "轨道（无电部分）",
                        current = cfg.colorTrack,
                    ) { c ->
                        cfg = cfg.copy(colorTrack = c)
                        commit { it.putInt(BatteryConfig.KEY_COLOR_TRACK, c) }
                    }
                }

                SectionTitle("状态颜色 · 高级（深色）")
                if (colorAdapted) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        ColorRow(
                            label = "普通状态（深色背景）",
                            current = cfg.colorNormalDark,
                        ) { c ->
                            cfg = cfg.copy(colorNormalDark = c)
                            commit { it.putInt(BatteryConfig.KEY_COLOR_NORMAL_DARK, c) }
                        }
                        RowDivider()
                        ColorRow(
                            label = "轨道（深色背景）",
                            current = cfg.colorTrackDark,
                        ) { c ->
                            cfg = cfg.copy(colorTrackDark = c)
                            commit { it.putInt(BatteryConfig.KEY_COLOR_TRACK_DARK, c) }
                        }
                    }
                } else {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Text(
                                text = "当前系统 $systemOs 未适配环形电量自动变色",
                                style = MiuixTheme.textStyles.body1,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "深色背景下的普通色与轨道色不会自动切换，基础颜色仍可正常使用。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onBackgroundVariant,
                            )
                        }
                    }
                }

                TextButton(
                    text = "默认颜色",
                    onClick = { showResetColors = true },
                    modifier = Modifier.fillMaxWidth(),
                )

                SectionTitle("使用提示")
                TipCard(
                    title = "隐藏原电池图标",
                    detail = "可开启上方「元素隐藏」中的自动隐藏开关：竖屏隐藏系统电池图标、横屏自动恢复。启用模块开关时请保持系统电池图标为显示，二者不要同时使用；未适配机型仍可在系统设置中隐藏。",
                )
                TipCard(
                    title = "高级（深色）",
                    detail = "高级（深色）中的颜色项只对已适配系统开放；未适配时只会显示提示，深色背景下的颜色不会自动切换。",
                )
                TipCard(
                    title = "颜色 HEX 值",
                    detail = "取色器的 HEX 输入框支持 #xxxxxx（如 #088BFF）；如需透明度，也可以使用 #xxxxxxxx 的 8 位写法（如 #80088BFF，前两位 80 为透明度，00 全透明、FF 不透明）。",
                )
                TipCard(
                    title = "实时生效",
                    detail = "所有参数（大小 / 位置 / 粗细 / 颜色）均即时生效，无需重启系统界面；电量与充电状态由系统电池广播驱动。电量环不响应触摸，不影响正常操作。",
                )
            }
            // 给右下角悬浮按钮留出空间，避免遮住最后一项提示
            Spacer(modifier = Modifier.height(88.dp))
            if (imeVisible) {
                // 给“额外上移”留出滚动空间
                Spacer(modifier = Modifier.height(96.dp))
            }
        }
    }

    if (showResetColors) {
        ConfirmDialog(
            title = "默认颜色",
            message = "确定将所有状态颜色恢复为默认值吗？",
            onDismiss = { showResetColors = false },
            onConfirm = {
                resetColors()
                showResetColors = false
            },
        )
    }

    if (showRestartSystemUi) {
        ConfirmDialog(
            title = "重启系统界面",
            message = buildString {
                append("确定要重启系统界面（SystemUI）吗？\n\n")
                append("重启期间状态栏和导航栏会短暂消失，随后由系统自动恢复，通常不影响正在运行的应用。\n\n")
                append("注意：短时间内反复重启，LSPosed 可能判定系统启动失败，进入安全模式并自动禁用全部模块。请勿连续操作。\n\n")
                append("该功能仅在模块已对 SystemUI 生效时可用。")
                if (!serviceBound) {
                    append("\n\n当前未连接 Xposed 服务，无法发送重启指令。")
                }
            },
            confirmText = "重启",
            confirmEnabled = serviceBound,
            onDismiss = { showRestartSystemUi = false },
            onConfirm = {
                prefs?.edit {
                    putLong(
                        BatteryConfig.KEY_RESTART_SYSTEMUI,
                        System.nanoTime(),
                    )
                }
                showRestartSystemUi = false
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    SmallTitle(
        text = text,
        insideMargin = PaddingValues(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun RowDivider() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun FeatureRow(title: String, summary: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.Medium,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = summary,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackgroundVariant,
            lineHeight = 20.sp,
        )
    }
}

@Composable
private fun ConnectionCard(serviceBound: Boolean) {
    val container = if (serviceBound) {
        MiuixTheme.colorScheme.tertiaryContainer
    } else {
        MiuixTheme.colorScheme.errorContainer
    }
    val content = if (serviceBound) {
        MiuixTheme.colorScheme.onTertiaryContainer
    } else {
        MiuixTheme.colorScheme.onErrorContainer
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = container, contentColor = content),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(
                    if (serviceBound) MiuixIcons.Symbol.Ok else MiuixIcons.Symbol.Error1,
                    defaultSize = 22.dp,
                ),
                contentDescription = null,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (serviceBound) "已连接 Xposed 服务" else "未连接到 Xposed 服务",
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.Medium,
                )
                if (!serviceBound) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "请在 LSPosed 中启用本模块，然后重启“系统界面”即可生效，无需重启手机。",
                        style = MiuixTheme.textStyles.footnote1,
                        lineHeight = 18.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun TipCard(title: String, detail: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Info, defaultSize = 20.dp),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = detail,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                    lineHeight = 20.sp,
                )
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    decimals: Int,
    unit: String,
    onCommit: (Float) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    // 拖动期间使用本地值，松手才写入，避免频繁 IPC
    var local by remember(value) { mutableFloatStateOf(value) }
    val textState = rememberTextFieldState(formatNum(value, decimals))

    // 外部配置发生变化（例如系统界面侧同步）时刷新本地显示
    LaunchedEffect(value) {
        if (value != local) {
            local = value
            textState.setTextAndPlaceCursorAtEnd(formatNum(value, decimals))
        }
    }

    fun commitText() {
        val parsed = textState.text.toString().toFloatOrNull()?.coerceIn(range.start, range.endInclusive)
        if (parsed != null) {
            local = parsed
            onCommit(parsed)
        }
        textState.setTextAndPlaceCursorAtEnd(formatNum(local, decimals))
        focusManager.clearFocus()
    }

    BasicComponent(
        title = label,
        insideMargin = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        endActions = {
            TextField(
                state = textState,
                modifier = Modifier.width(88.dp),
                insideMargin = DpSize(12.dp, 8.dp),
                cornerRadius = 12.dp,
                textStyle = MiuixTheme.textStyles.body2.copy(
                    fontSize = 13.sp,
                    textAlign = TextAlign.Start,
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                onKeyboardAction = { commitText() },
                lineLimits = TextFieldLineLimits.SingleLine,
                trailingIcon = {
                    Text(
                        text = unit,
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                },
            )
        },
        bottomAction = {
            Slider(
                value = local,
                onValueChange = {
                    local = it
                    textState.setTextAndPlaceCursorAtEnd(formatNum(it, decimals))
                },
                onValueChangeFinished = { onCommit(local) },
                valueRange = range,
            )
        },
    )
}

@Composable
private fun ColorRow(label: String, current: Int, onPick: (Int) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }

    BasicComponent(
        title = label,
        onClick = { showPicker = true },
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        startAction = {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(current))
                    .border(1.dp, MiuixTheme.colorScheme.outline, CircleShape),
            )
        },
        endActions = {
            Box(
                modifier = Modifier
                    .width(118.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(
                    text = formatHex(current),
                    style = MiuixTheme.textStyles.footnote1,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.End,
                )
            }
        },
    )

    if (showPicker) {
        ColorPickerDialog(
            initialColor = current,
            onDismiss = { showPicker = false },
            onConfirm = { color ->
                onPick(color)
                showPicker = false
            },
        )
    }
}

@Composable
private fun ColorPickerDialog(
    initialColor: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val original = remember { Color(initialColor) }
    var selected by remember { mutableStateOf(original) }
    val outline = MiuixTheme.colorScheme.outline
    val focusManager = LocalFocusManager.current
    val hexState = rememberTextFieldState(formatHex(selected.toArgb()))
    val hexInteraction = remember { MutableInteractionSource() }
    val hexFocused by hexInteraction.collectIsFocusedAsState()
    val hsv = remember(selected) {
        FloatArray(3).also { AndroidColor.colorToHSV(selected.toArgb(), it) }
    }

    LaunchedEffect(selected) {
        val formatted = formatHex(selected.toArgb())
        if (hexState.text.toString() != formatted) {
            hexState.setTextAndPlaceCursorAtEnd(formatted)
        }
    }

    fun commitHex() {
        val parsed = parseHexInput(hexState.text.toString())
        if (parsed != null) {
            selected = Color(parsed)
        } else {
            hexState.setTextAndPlaceCursorAtEnd(formatHex(selected.toArgb()))
        }
        focusManager.clearFocus()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp),
            cornerRadius = 24.dp,
            colors = CardDefaults.defaultColors(
                color = MiuixTheme.colorScheme.background,
                contentColor = MiuixTheme.colorScheme.onBackground,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(
                    modifier = Modifier
                        .size(220.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val radius = min(size.width, size.height) / 2f - 1.dp.toPx()

                                fun pick(position: Offset) {
                                    val dx = position.x - center.x
                                    val dy = position.y - center.y
                                    val saturation =
                                        (sqrt(dx * dx + dy * dy) / radius).coerceIn(0f, 1f)
                                    var hue = Math.toDegrees(
                                        atan2(dy, dx).toDouble(),
                                    ).toFloat()
                                    if (hue < 0f) hue += 360f
                                    selected = Color.hsv(hue, saturation, 1f)
                                        .copy(alpha = selected.alpha)
                                }

                                val down = awaitFirstDown(requireUnconsumed = false)
                                pick(down.position)
                                down.consume()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: break
                                    if (!change.pressed) break
                                    pick(change.position)
                                    change.consume()
                                }
                            }
                        },
                ) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = min(size.width, size.height) / 2f - 1.dp.toPx()
                    drawCircle(
                        brush = Brush.sweepGradient(HUE_COLORS, center),
                        radius = radius,
                        center = center,
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White, Color.Transparent),
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                    drawCircle(
                        color = outline,
                        radius = radius,
                        center = center,
                        style = Stroke(1.dp.toPx()),
                    )
                    val angle = Math.toRadians(hsv[0].toDouble())
                    val distance = hsv[1] * radius
                    val marker = Offset(
                        center.x + cos(angle).toFloat() * distance,
                        center.y + sin(angle).toFloat() * distance,
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.35f),
                        radius = 8.dp.toPx(),
                        center = marker,
                        style = Stroke(3.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 7.dp.toPx(),
                        center = marker,
                        style = Stroke(2.dp.toPx()),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(selected)
                            .border(1.dp, MiuixTheme.colorScheme.outline, CircleShape),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MiuixTheme.colorScheme.secondaryContainer)
                            .border(
                                width = 1.dp,
                                color = if (hexFocused) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    MiuixTheme.colorScheme.outline
                                },
                                shape = RoundedCornerShape(12.dp),
                            )
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicTextField(
                            state = hexState,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = MiuixTheme.textStyles.footnote1.copy(
                                color = MiuixTheme.colorScheme.onSurfaceContainer,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.End,
                            ),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done,
                            ),
                            onKeyboardAction = { commitHex() },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            interactionSource = hexInteraction,
                            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.secondaryContainer,
                            textColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                    Button(
                        onClick = {
                            val parsed = parseHexInput(hexState.text.toString())
                                ?: selected.toArgb()
                            onConfirm(parsed)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(text = "确定", style = MiuixTheme.textStyles.button)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmText: String = "确定",
    confirmEnabled: Boolean = true,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp),
            cornerRadius = 24.dp,
            colors = CardDefaults.defaultColors(
                color = MiuixTheme.colorScheme.background,
                contentColor = MiuixTheme.colorScheme.onBackground,
            ),
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.secondaryContainer,
                            textColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                        enabled = confirmEnabled,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(text = confirmText, style = MiuixTheme.textStyles.button)
                    }
                }
            }
        }
    }
}

private const val LAUNCHER_ALIAS = "io.github.imroxy2222.lsp_coloros17cyclebattery.LauncherAlias"

private fun isLauncherHidden(context: Context): Boolean =
    context.packageManager.getComponentEnabledSetting(
        ComponentName(context, LAUNCHER_ALIAS),
    ) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

private fun setLauncherHidden(context: Context, hidden: Boolean) {
    context.packageManager.setComponentEnabledSetting(
        ComponentName(context, LAUNCHER_ALIAS),
        if (hidden) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        },
        PackageManager.DONT_KILL_APP,
    )
}

private fun formatNum(v: Float, decimals: Int): String =
    if (decimals == 0) {
        v.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.${decimals}f", v)
    }

/** 不透明色显示 6 位，含透明度时显示 8 位 AARRGGBB，便于确认轨道等半透明颜色 */
private fun formatHex(color: Int): String =
    if ((color ushr 24) == 0xFF) "#%06X".format(color and 0xFFFFFF) else "#%08X".format(color)

/** 解析 #RRGGBB 或 #AARRGGBB；6 位按不透明处理 */
private fun parseHexInput(input: String): Int? {
    val cleaned = input.trim()
        .removePrefix("#")
        .removePrefix("0x")
        .removePrefix("0X")
    if (!cleaned.matches(HEX_INPUT)) return null
    val value = cleaned.toLong(16)
    return if (cleaned.length == 6) (value or 0xFF000000L).toInt() else value.toInt()
}

private val HEX_INPUT = Regex("^[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$")

private val HUE_COLORS = listOf(
    Color.Red,
    Color.Yellow,
    Color.Green,
    Color.Cyan,
    Color.Blue,
    Color.Magenta,
    Color.Red,
)
