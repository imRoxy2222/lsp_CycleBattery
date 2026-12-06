package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.compat

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.DisplayCutout
import android.view.WindowManager
import androidx.annotation.Keep
import androidx.annotation.RequiresApi

/** Android 11（API 30）的切孔查询：WindowMetrics.windowInsets.displayCutout。 */
@Keep
@RequiresApi(Build.VERSION_CODES.R)
internal object CutoutCompatApi30 {

    fun findCutoutRect(ctx: Context): Rect? {
        val wm = ctx.getSystemService(WindowManager::class.java) ?: return null
        val cutout = runCatching {
            wm.currentWindowMetrics.windowInsets.displayCutout
        }.getOrNull() ?: runCatching {
            wm.maximumWindowMetrics.windowInsets.displayCutout
        }.getOrNull() ?: return null
        return firstValidRect(cutout)
    }

    private fun firstValidRect(cutout: DisplayCutout?): Rect? =
        listOfNotNull(
            cutout?.boundingRectTop,
            cutout?.boundingRectLeft,
            cutout?.boundingRectRight,
            cutout?.boundingRectBottom,
        ).firstOrNull { it.width() > 0 && it.height() > 0 }
}
