package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.ui.ImageHandoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageHandoffTest {
    private val root = Root("a", "漫画")
    private val some = (1..5).map { FileEntry("$it.jpg", "本/$it.jpg", type = MediaType.IMAGE) }

    @Test fun 不带列表打开时不能再拿到上次的() {
        ImageHandoff.put(root, "本", some)
        assertEquals("重建页面时还要拿得到", some, ImageHandoff.take(root, "本", "本/5.jpg").let { ImageHandoff.take(root, "本", "本/5.jpg") })
        assertTrue(ImageHandoff.take(root, "别的", "别的/5.jpg").isEmpty())
        ImageHandoff.clear()
        assertTrue(ImageHandoff.take(root, "本", "本/5.jpg").isEmpty())
    }
}
