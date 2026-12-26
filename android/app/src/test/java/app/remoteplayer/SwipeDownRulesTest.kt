package app.remoteplayer

import app.remoteplayer.ui.components.SwipeDownRules.closes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeDownRulesTest {
    @Test fun closesFarOrFast() {
        assertTrue("慢慢拖够远", closes(170f, 890f, 0f))
        assertFalse("没拖够就松手", closes(120f, 890f, 0f))
        assertTrue("短短一甩", closes(40f, 890f, 1500f))
        assertFalse("手抖了一下", closes(10f, 890f, 1500f))
        assertFalse("拖下去又往上推", closes(300f, 890f, -500f))
        assertTrue("横屏矮，拖四分之一就够", closes(110f, 400f, 0f))
    }
}
