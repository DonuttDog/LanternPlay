import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.data.Shelf
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.playback.SavedItem
import app.remoteplayer.playback.PlayQueue
import app.remoteplayer.playback.Repeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DesktopProgressTest {
    private val root = Root("lib-a", "电影")
    private fun store() = DesktopStore(kotlin.io.path.createTempDirectory("desk").toFile())

    // 打开几秒就退出：清掉进度，但不能打「看过」的勾（以前会因为上报 0 被另一端当成看完）
    @Test fun shortWatchIsNotFinished() {
        val s = store()
        assertFalse(s.records.savePosition(root, "a.mkv", 600_000, 3_600_000))
        assertEquals(600_000L, s.records.position(root, "a.mkv")?.positionMs)
        assertFalse(s.records.savePosition(root, "a.mkv", 3_000, 3_600_000))
        assertNull(s.records.position(root, "a.mkv"))
        assertTrue(s.history.watched.none { it.endsWith(":a.mkv") })
        // 另一端传来「清掉了」：本地进度去掉，不打勾
        s.records.savePosition(root, "b.mkv", 600_000, 3_600_000)
        Thread.sleep(20) // 让服务端那条比本地新
        s.records.mergeRemote(root, "b.mkv", 0, 3_600_000, ageMs = 0, finished = false)
        assertNull(s.records.position(root, "b.mkv"))
        assertTrue(s.history.watched.none { it.endsWith("b.mkv") })
        // 另一端传来「看完了」：打勾
        s.records.mergeRemote(root, "c.mkv", 0, 3_600_000, ageMs = 0, finished = true)
        assertTrue(s.history.watched.any { it.endsWith("c.mkv") })
    }

    // 设置和进度写坏了能从备份恢复，不会全部回到默认
    @Test fun survivesBrokenFile() {
        val dir = kotlin.io.path.createTempDirectory("desk").toFile()
        val s = DesktopStore(dir)
        s.update { it.copy(volume = 33) }
        s.flush()
        File(dir, "desktop.json").writeText("{坏了")
        assertEquals(33, DesktopStore(dir).data.value.volume)
    }

    // 退回备份后还没来得及存就被强行关掉，下次启动也不能变成空的；清除记录时，坏的那份留底也要删
    @Test fun brokenFileIsKeptUntilHistoryIsCleared() {
        val dir = kotlin.io.path.createTempDirectory("desk").toFile()
        val s = DesktopStore(dir)
        s.records.savePosition(root, "a.mkv", 600_000, 3_600_000)
        s.flush()
        File(dir, "desktop.json").appendText("坏了")
        fun kept() = dir.listFiles()!!.filter { ".broken-" in it.name }
        DesktopStore(dir) // 没存过就没了
        val again = DesktopStore(dir)
        assertEquals(600_000L, again.records.position(root, "a.mkv")?.positionMs)
        assertTrue(kept().isNotEmpty() && kept().all { "a.mkv" in it.readText() })
        again.records.clearAllHistory(); again.flush()
        assertEquals(emptyList<File>(), kept())
        assertTrue(dir.listFiles()!!.filter { it.isFile }.none { "a.mkv" in it.readText() })
    }

    // 连着改队列：存下来的是最后一次的；清除记录后不会又冒出来
    @Test fun lastQueueWins() {
        val dir = kotlin.io.path.createTempDirectory("desk").toFile()
        val s = DesktopStore(dir)
        fun queue(n: Int) = PlayQueue(List(n) { SavedItem(root, FileEntry("$it.mp3", "$it.mp3")) }, List(n) { it }, 0, false, Repeat.OFF)
        repeat(20) { round ->
            for (n in 400 downTo 1 step 40) s.saveQueue(queue(n + round))
            s.saveQueue(queue(3))
            s.flush()
            assertEquals(3, s.loadQueue()?.items?.size)
            for (n in 1..5) s.saveQueue(queue(300))
            s.records.clearAllHistory(); s.flush()
            assertNull(s.loadQueue())
        }
    }

    // 首页的「清空」和「移除」只动列表：看到哪还在；再看一次又会出现
    @Test fun clearingListsKeepsProgress() {
        val s = store()
        fun going() = s.history.let { d -> Shelf.home({ false }, d.watching(), d.reading, emptyMap(), emptyList(), d.offContinue, d.continueCleared).going.map { it.path } }
        s.records.savePosition(root, "a.mkv", 600_000, 3_600_000)
        s.records.savePosition(root, "b.mkv", 600_000, 3_600_000)
        assertEquals(setOf("a.mkv", "b.mkv"), going().toSet())
        Thread.sleep(5)
        s.records.removeContinue("lib-a:a.mkv")
        assertEquals(listOf("b.mkv"), going())
        s.records.clearContinue()
        assertEquals(emptyList<String>(), going())
        assertEquals(600_000L, s.records.position(root, "a.mkv")?.positionMs)
        assertEquals(600_000L, s.records.position(root, "b.mkv")?.positionMs)
        Thread.sleep(5)
        s.records.savePosition(root, "a.mkv", 700_000, 3_600_000)
        assertEquals(listOf("a.mkv"), going())
    }

    /** 从「继续」移除过的路径：全部清除时删掉；设为私密时搬到专页的记录里 */
    @Test fun removedFromContinueIsCleanedUp() {
        val s = store()
        s.records.removeContinue("a:x.mkv"); s.records.removeContinue("b:y.mkv")
        s.private.setPrivate("a", "D:/A", clear = false)
        assertEquals(setOf("b:y.mkv"), s.history.offContinue.keys)
        assertEquals(setOf("a:x.mkv"), s.shelf.data.value.offContinue.keys)
        s.records.clearContinue(); s.records.removeContinue("b:y.mkv")
        s.records.clearAllHistory()
        assertEquals(emptyMap<String, Long>(), s.history.offContinue)
        assertEquals(0L, s.history.continueCleared)
    }
}
