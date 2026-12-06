package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.compat

import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.DisplayCutout
import androidx.annotation.Keep
import androidx.annotation.RequiresApi

/** Android 10（API 29）的切孔查询：Display.getCutout()。 */
@Keep
@RequiresApi(Build.VERSION_CODES.Q)
internal object CutoutCompatApi29 {

    fun findCutoutRect(ctx: Context): Rect? {
        val display = runCatching {
            ctx.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
        }.getOrNull() ?: return null
        return firstValidRect(runCatching { display.cutout }.getOrNull())
    }

    private fun firstValidRect(cutout: DisplayCutout?): Rect? =
        listOfNotNull(
            cutout?.boundingRectTop,
            cutout?.boundingRectLeft,
            cutout?.boundingRectRight,
            cutout?.boundingRectBottom,
        ).firstOrNull { it.width() > 0 && it.height() > 0 }
}
