package app.remoteplayer

import app.remoteplayer.ui.components.VolumeKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeysTest {
    @Test fun quickPressesAlwaysTurn() {
        assertTrue(VolumeKeys.shouldTurn(held = false, sinceLastMs = 10))
    }

    @Test fun holdingTurnsSteadily() {
        // 按下 500ms 后系统开始每 50ms 重复一次，按住 2 秒
        var last = 0L
        val turns = mutableListOf(0L)
        for (t in 500L..2000L step 50) if (VolumeKeys.shouldTurn(held = true, sinceLastMs = t - last)) { last = t; turns += t }
        assertEquals(listOf(0L, 500L, 750L, 1000L, 1250L, 1500L, 1750L, 2000L), turns)
    }
}
