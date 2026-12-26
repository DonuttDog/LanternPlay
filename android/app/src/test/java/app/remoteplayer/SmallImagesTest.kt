package app.remoteplayer

import app.remoteplayer.net.SmallImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmallImagesTest {
    @Test fun `按屏幕宽度挑刚好够的一档`() {
        assertEquals(1080, SmallImages.width("a/1.jpg", 900_000, 1080))
        assertEquals(1440, SmallImages.width("a/1.png", 900_000, 1220))
        assertEquals(2048, SmallImages.width("a/1.heic", 900_000, 1600))
        assertNull("屏幕比最大一档还宽，取原图", SmallImages.width("a/1.jpg", 900_000, 2400))
    }

    @Test fun `小图和会动的直接取原图`() {
        assertNull(SmallImages.width("a/1.jpg", 200_000, 1080))
        assertNull(SmallImages.width("a/1.GIF", 9_000_000, 1080))
        assertNull(SmallImages.width("a/1.webp", 900_000, 1080))
    }

    @Test fun `放大或横过来显示得更宽时才换原图`() {
        assertFalse(SmallImages.wantFull(false, 1080f, 1080f, 1080))
        assertTrue(SmallImages.wantFull(true, 1080f, 1080f, 1080))
        assertTrue("横屏铺满 2400", SmallImages.wantFull(false, 2400f, 1080f, 1080))
        assertFalse("原图就这么窄，没缩小过", SmallImages.wantFull(false, 1080f, 700f, 1080))
    }
}
