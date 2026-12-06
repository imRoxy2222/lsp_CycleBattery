package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeatures

/**
 * ColorOS 15/16/17（OPPO / OnePlus / realme）配色适配。
 *
 * 背景明暗来源：`DarkIconDispatcherImpl#mDarkIntensity`。
 * 省电模式来源：标准 `PowerManager.isPowerSaveMode()` + `ACTION_POWER_SAVE_MODE_CHANGED`。
 */
class ColorOSRingColorScheme :
    DarkIconDispatcherRingColorScheme("ColorOS-ColorScheme") {

    override val feature = AdaptFeatures.COLOROS_COLOR

    override fun readPowerSaveMode(context: Context?): Boolean {
        if (context == null) return powerSaveMode
        return runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode
        }.getOrNull() ?: false
    }

    @Suppress("UnspecifiedRegisterReceiverFlag")
    override fun registerPowerSaveObserver(context: Context, onChanged: () -> Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                setPowerSaveMode(readPowerSaveMode(context), onChanged)
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }
}
