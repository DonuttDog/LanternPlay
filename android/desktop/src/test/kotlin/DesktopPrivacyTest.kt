import app.remoteplayer.data.Root
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.net.External
import app.remoteplayer.desktop.storage.Privacy
import app.remoteplayer.desktop.storage.PrivacyData
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DesktopPrivacyTest {
    private fun privacy(): Privacy = Privacy(File.createTempFile("privacy", ".json").also { it.delete(); it.deleteOnExit() })

    /** 以前（0.12）存的 privacy.json 没有 allow：只放开「记住进度」，其余默认关 */
    @Test fun oldFileGetsDefaults() {
        val d = Json { ignoreUnknownKeys = true }.decodeFromString(PrivacyData.serializer(), """{"roots":{"a":"D:/A"},"salt":"","hash":""}""")
        assertTrue(d.state(false).allows(PrivateAllow.PROGRESS))
        PrivateAllow.entries.filter { it != PrivateAllow.PROGRESS }.forEach { assertFalse(it.name, d.state(false).allows(it)) }
        assertEquals(60, d.lockDelaySec)
    }

    /** 0.27.0 存的 privacy.json 原样读，逐项没变；存一次以后名字也没变，旧版还能读 */
    @Test fun oldFileKeepsEveryChoice() {
        val names = mapOf(
            PrivateAllow.PROGRESS to "progress", PrivateAllow.HISTORY to "history", PrivateAllow.RECENT_THUMBS to "recentThumbs",
            PrivateAllow.DESKTOP_LYRICS to "desktopLyrics", PrivateAllow.MEDIA_INFO to "mediaInfo", PrivateAllow.CAPTURE to "capture",
        )
        for ((what, name) in names) {
            val f = File.createTempFile("privacy", ".json").also { it.deleteOnExit() }
            f.writeText("""{"roots":{"a":"D:/A"},"salt":"c2FsdA==","hash":"aGFzaA==","fails":2,"failedUptime":7,"allow":["$name"],"lockDelaySec":300,"hideEntry":true}""")
            val p = Privacy(f)
            assertEquals(PrivacyData(mapOf("a" to "D:/A"), "c2FsdA==", "aGFzaA==", 2, 7, setOf(name), 300, true), p.data.value)
            assertEquals(setOf(what), p.now.allowed)
            assertTrue(p.now.concealed); assertTrue(p.hasPin)
            p.saveAllowed(what, false); assertEquals(emptySet<String>(), p.data.value.allow)
            p.saveAllowed(what, true); assertEquals(setOf(name), p.data.value.allow)
        }
    }

    @Test fun progressAndHistorySplit() {
        val p = privacy()
        p.savePrivate("a", "D:/Media/A", true)
        val lib = Root("a", "A")
        val normal = Root("b", "B")
        // 普通库什么都记
        assertTrue(p.recordable(normal, "x.mkv")); assertTrue(p.now.keepsRecent(normal.key, "x.mkv"))
        // 私密库：默认记进度、不记最近、不同步
        assertFalse(p.recordable(lib, "x.mkv"))
        assertTrue(p.now.keepsProgress(lib.key, "x.mkv"))
        assertFalse(p.now.keepsRecent(lib.key, "x.mkv"))
        p.saveAllowed(PrivateAllow.HISTORY, true)
        assertTrue(p.now.keepsRecent(lib.key, "x.mkv"))
        p.saveAllowed(PrivateAllow.PROGRESS, false)
        assertFalse(p.now.keepsProgress(lib.key, "x.mkv"))
        assertTrue(p.now.allows(PrivateAllow.HISTORY)) // 关一项不影响别的
    }

    /** 从资源管理器打开的、在私密库文件夹里的文件：算私密，但不进私密库的最近列表 */
    @Test fun externalFileInsidePrivateFolder() {
        val p = privacy()
        p.savePrivate("a", "D:\\Media\\A", true)
        p.saveAllowed(PrivateAllow.HISTORY, true)
        assertTrue(p.isPrivateItem(External.root, "d:/media/a/sub/x.mkv"))
        assertFalse(p.now.keepsRecent(External.KEY, "d:/media/a/sub/x.mkv"))
        assertFalse(p.isPrivateItem(External.root, "D:/Media/AB/x.mkv")) // 名字相近的文件夹不算
    }

    @Test fun clearKeepsChoices() {
        val p = privacy()
        p.setPin("2468")
        p.saveAllowed(PrivateAllow.CAPTURE, true)
        p.setLockDelay(300)
        p.savePrivate("a", "D:/A", true)
        p.saveOff()
        assertFalse(p.hasPin)
        assertTrue(p.data.value.roots.isEmpty())
        assertTrue(p.now.allows(PrivateAllow.CAPTURE))
        assertEquals(300, p.data.value.lockDelaySec)
    }

    /** 私密库的设置详情页也算这个库的页面：锁上时关掉、显示时防截屏 */
    @Test fun settingsDetailBelongsToLibrary() {
        assertEquals("a", app.remoteplayer.desktop.ui.Screen.Settings(lib = "a").library?.key)
        assertEquals(null, app.remoteplayer.desktop.ui.Screen.Settings().library)
    }

    @Test fun pinUnlock() {
        val p = privacy()
        p.setPin("2468")
        p.lock()
        assertTrue(p.unlock("1111") != null)
        assertFalse(p.now.unlocked)
    }

    /** 等待用开机后的时间算，改系统时间跳不过去；重启也不会直接清零 */
    @Test fun waitFollowsUptime() {
        var now = 1_000_000L
        val p = Privacy(File.createTempFile("privacy", ".json").also { it.delete(); it.deleteOnExit() }) { now }
        p.setPin("2468")
        p.lock()
        repeat(5) { p.unlock("1111") }
        assertTrue(p.unlock("2468") != null) // 等待中，对的密码也不收
        now = 5_000 // 重启后过了 5 秒
        assertTrue(p.unlock("2468") != null)
        now = 31_000
        assertEquals(null, p.unlock("2468"))
        assertTrue(p.now.unlocked)
    }

    /** 换位置后，新文件夹里直接打开的文件仍算私密 */
    @Test fun movedLibraryStaysPrivate() {
        val p = privacy()
        p.savePrivate("a", "D:/Old", true)
        p.moved("a", "E:/New")
        p.moved("b", "E:/Other") // 普通库不会因此变成私密
        assertTrue(p.isPrivateItem(External.root, "e:\\new\\x.jpg"))
        assertFalse(p.isPrivateItem(External.root, "D:/Old/x.jpg"))
        assertFalse(p.isPrivateItem(External.root, "E:/Other/x.jpg"))
    }

    /** 副屏在主屏左边时坐标是负数，也算记过位置 */
    @Test fun negativeWindowPosition() {
        assertTrue(app.remoteplayer.desktop.storage.WindowPrefs(x = -1920, y = 100).placed)
        assertFalse(app.remoteplayer.desktop.storage.WindowPrefs().placed)
    }
}
