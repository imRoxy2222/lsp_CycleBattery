package io.github.imroxy2222.lsp_coloros17cyclebattery

import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.BatteryConfig
import io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt.WeakInstanceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun hideSettingsRoundTripWithoutChangingOtherFields() {
        val defaults = BatteryConfig.defaults()
        val chargingEnabled = BatteryConfig.withHideEnabled(
            defaults,
            BatteryConfig.KEY_HIDE_CHARGING_ICON,
            true,
        )
        val bothEnabled = BatteryConfig.withHideEnabled(
            chargingEnabled,
            BatteryConfig.KEY_HIDE_BATTERY_ICON,
            true,
        )

        assertTrue(BatteryConfig.isHideEnabled(bothEnabled, BatteryConfig.KEY_HIDE_CHARGING_ICON))
        assertTrue(BatteryConfig.isHideEnabled(bothEnabled, BatteryConfig.KEY_HIDE_BATTERY_ICON))
        assertEquals(defaults.sizeDp, bothEnabled.sizeDp, 0f)
        assertFalse(BatteryConfig.isHideEnabled(defaults, BatteryConfig.KEY_HIDE_BATTERY_ICON))
        assertSame(defaults, BatteryConfig.withHideEnabled(defaults, "unknown", true))
        assertFalse(BatteryConfig.isHideEnabled(defaults, "unknown"))
    }

    @Test
    fun weakInstanceRegistryDeduplicatesByIdentity() {
        val registry = WeakInstanceRegistry()
        val instance = Any()
        registry.add(instance)
        registry.add(instance)

        var visits = 0
        assertTrue(
            registry.anyLive {
                visits++
                it === instance
            },
        )
        assertEquals(1, visits)
    }
}