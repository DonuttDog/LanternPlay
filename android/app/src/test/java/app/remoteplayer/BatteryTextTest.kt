package app.remoteplayer

import android.os.BatteryManager
import app.remoteplayer.ui.novel.batteryText
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryTextTest {
    init { PhoneTexts.use() }

    @Test fun saysWhetherCharging() {
        assertEquals("87%", batteryText(87, 100, BatteryManager.BATTERY_STATUS_DISCHARGING, plugged = false))
        assertEquals("87% 充电中", batteryText(87, 100, BatteryManager.BATTERY_STATUS_CHARGING, plugged = true))
        assertEquals("100% 已充满", batteryText(100, 100, BatteryManager.BATTERY_STATUS_FULL, plugged = true))
        // 充满后拔掉，有的手机还报「已充满」
        assertEquals("100%", batteryText(100, 100, BatteryManager.BATTERY_STATUS_FULL, plugged = false))
        // 插着但没在充（充电保护）
        assertEquals("80%", batteryText(80, 100, BatteryManager.BATTERY_STATUS_NOT_CHARGING, plugged = true))
    }

    @Test fun levelIsAPercentage() {
        assertEquals("50%", batteryText(100, 200, BatteryManager.BATTERY_STATUS_DISCHARGING, plugged = false))
        assertEquals("", batteryText(-1, 100, 0, plugged = false))
    }
}
