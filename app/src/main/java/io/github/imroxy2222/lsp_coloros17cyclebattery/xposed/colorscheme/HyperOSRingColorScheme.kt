package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeature
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeatures

/**
 * HyperOS / MIUI 配色适配。
 *
 * 背景明暗来源：与其他机型相同，读取 `DarkIconDispatcherImpl#mDarkIntensity`。
 * 省电模式来源：MIUI 私有开关 `Settings.System.POWER_SAVE_MODE_OPEN`（系统快捷开关
 * `PowerSaverTile` 使用的同一来源），同时兼容标准 `PowerManager.isPowerSaveMode()`。
 */
class HyperOSRingColorScheme :
    DarkIconDispatcherRingColorScheme("HyperOS-ColorScheme") {

    override val feature: AdaptFeature = AdaptFeatures.HYPEROS_COLOR

    companion object {
        /** MIUI / HyperOS 省电模式开关（Settings.System，非 0 表示开启） */
        private const val KEY_POWER_SAVE_MODE = "POWER_SAVE_MODE_OPEN"
    }

    override fun readPowerSaveMode(context: Context?): Boolean {
        val ctx = context ?: return powerSaveMode
        val standard = runCatching {
            (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode
        }.getOrNull() ?: false
        val miui = runCatching {
            Settings.System.getInt(ctx.contentResolver, KEY_POWER_SAVE_MODE, 0) != 0
        }.getOrDefault(false)
        return standard || miui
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

        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                setPowerSaveMode(readPowerSaveMode(context), onChanged)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(KEY_POWER_SAVE_MODE),
            false,
            observer,
        )
    }
}
