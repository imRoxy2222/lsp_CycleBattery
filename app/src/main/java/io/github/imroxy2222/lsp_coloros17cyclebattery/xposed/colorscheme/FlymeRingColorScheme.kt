package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.colorscheme

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeature
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.AdaptFeatures

/**
 * Flyme（魅族）配色适配。
 *
 * 背景明暗来源：与 ColorOS 相同，读取 `DarkIconDispatcherImpl#mDarkIntensity`。
 * 省电模式来源：Flyme 私有设置 `mz_current_power_mode`，值为 2 表示省电模式，
 * 通过 ContentObserver 监听变化（与系统自带环形电量的判断方式一致）。
 */
class FlymeRingColorScheme :
    DarkIconDispatcherRingColorScheme("Flyme-ColorScheme") {

    override val feature: AdaptFeature = AdaptFeatures.FLYME_COLOR

    companion object {
        private const val KEY_POWER_MODE = "mz_current_power_mode"
        private const val MODE_POWER_SAVE = 2
    }

    override fun readPowerSaveMode(context: Context?): Boolean {
        val ctx = context ?: return powerSaveMode
        return runCatching {
            Settings.Secure.getInt(
                ctx.contentResolver,
                KEY_POWER_MODE,
                0,
            ) == MODE_POWER_SAVE
        }.getOrDefault(false)
    }

    override fun registerPowerSaveObserver(context: Context, onChanged: () -> Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                setPowerSaveMode(readPowerSaveMode(context), onChanged)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(KEY_POWER_MODE),
            false,
            observer,
        )
    }
}
