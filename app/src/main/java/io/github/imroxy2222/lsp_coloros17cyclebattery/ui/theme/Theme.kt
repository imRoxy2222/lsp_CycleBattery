package io.github.imroxy2222.lsp_coloros17cyclebattery.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun ColorOS17CycleBatteryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // 动态取色不可用时回退到内置的浅色/深色方案
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val mode = when {
        dynamicColor -> ColorSchemeMode.MonetSystem
        darkTheme -> ColorSchemeMode.Dark
        else -> ColorSchemeMode.Light
    }
    val controller = remember(mode, darkTheme) {
        ThemeController(
            colorSchemeMode = mode,
            // 以电量环默认的蓝色为种子色，保持整体风格统一
            keyColor = Color(0xFF088BFF),
            isDark = darkTheme,
        )
    }
    MiuixTheme(controller = controller, content = content)
}
