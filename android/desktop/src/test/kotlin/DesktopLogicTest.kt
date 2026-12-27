import app.remoteplayer.desktop.ui.video.delayText
import app.remoteplayer.desktop.win.Combo
import app.remoteplayer.desktop.win.HotAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DesktopLogicTest {
    @Test fun combos() {
        HotAction.entries.filter { it.default.isNotEmpty() }.forEach { assertEquals(it.default, Combo.parse(it.default).toString()) }
        assertEquals("Ctrl+Alt+←", Combo.parse("Ctrl+Alt+←").toString())
        assertNull(Combo.parse("L")); assertNull(Combo.parse("Shift+A")); assertNull(Combo.parse("")); assertNull(Combo.parse("Ctrl+?"))
        assertEquals("F9", Combo.parse("F9").toString())
    }

    /** 中文界面先选中文字幕和配音，英文界面先选英文 */
    @Test fun tracksFollowLanguage() {
        val zh = app.remoteplayer.desktop.mpv.trackLanguages("zh-CN")
        assertEquals("chi,zho,zh,chs,sc,zh-hans,cht,zh-hant,eng,en" to "chi,zho,zh,jpn,ja,eng,en", zh)
        assertEquals("eng,en" to "eng,en", app.remoteplayer.desktop.mpv.trackLanguages("en"))
        assertEquals("fra,fr,eng,en", app.remoteplayer.desktop.mpv.trackLanguages("fr").first)
    }

    @Test fun subtitleDelay() = assertEquals(listOf("0.0", "+0.3", "-1.2"), listOf(0L, 300, -1200).map { delayText(it) })

    /** 细滑块点在哪就是哪个值；分档的落到最近一档，超出两头的停在头上 */
    @Test fun thinSliderSnapsToSteps() {
        assertEquals(50f, app.remoteplayer.ui.sliderValue(0.25f, 0f..200f, 0))
        assertEquals(20f, app.remoteplayer.ui.sliderValue(0.44f, 12f..32f, 4))
        assertEquals(12f, app.remoteplayer.ui.sliderValue(-1f, 12f..32f, 4))
        assertEquals(32f, app.remoteplayer.ui.sliderValue(3f, 12f..32f, 4))
    }

    /** 文件夹的图：漫画是竖的，视频是横的，专辑是方的；谁都没有图时不画图 */
    @Test fun folderPicturesFollowContent() {
        fun f(videos: Int = 0, songs: Int = 0, images: Int = 0, cover: Boolean = false, preview: String = "") =
            app.remoteplayer.data.FolderEntry("a", "a", videos = videos, songs = songs, images = images, hasCover = cover, preview = preview)
        fun shape(vararg l: app.remoteplayer.data.FolderEntry, videos: Boolean = false) = app.remoteplayer.desktop.ui.folderShape(l.toList(), videos)
        assertNull(shape()); assertNull(shape(f(songs = 3), f()))
        assertEquals(0.8f, shape(f(images = 20, preview = "a/1.jpg"), f(images = 9, preview = "a/1.jpg"), f()))
        assertEquals(1f, shape(f(songs = 8, cover = true), f(songs = 2)))
        assertEquals(16f / 9f, shape(f(videos = 2, preview = "a/1.mkv"), f(images = 2, preview = "a/1.jpg"))!!, 0f)
        assertEquals(16f / 9f, shape(f(images = 2, preview = "a/1.jpg"), videos = true)!!, 0f)
    }
}
