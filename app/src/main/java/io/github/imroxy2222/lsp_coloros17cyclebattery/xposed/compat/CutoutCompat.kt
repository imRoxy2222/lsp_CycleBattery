package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.compat

import android.content.Context
import android.graphics.Rect
import android.os.Build

/**
 * 摄像头切孔兼容入口。
 *
 * API 30+ 使用 WindowMetrics，API 29 使用 Display.getCutout()。
 * API 27/28 没有可用的切孔查询接口，返回 null，由调用方回退到手动偏移。
 *
 * 具体实现放在带 @RequiresApi 的类中，避免 Android 8.1 加载不存在的新 API 类。
 */
object CutoutCompat {

    fun findCutoutRect(ctx: Context): Rect? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> CutoutCompatApi30.findCutoutRect(ctx)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> CutoutCompatApi29.findCutoutRect(ctx)
        else -> null
    }
}
