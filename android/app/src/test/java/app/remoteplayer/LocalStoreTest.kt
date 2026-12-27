package app.remoteplayer

import app.remoteplayer.storage.External
import app.remoteplayer.storage.LocalStore
import app.remoteplayer.library.LocalFile
import app.remoteplayer.library.LocalFolder
import app.remoteplayer.library.LocalIndex
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.PinBackoff
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.Root
import app.remoteplayer.storage.StoreFile
import app.remoteplayer.playback.SavedItem
import app.remoteplayer.playback.TickRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dir get() = tmp.root
    private val lib = Root("lib", "库")
    private val store get() = File(dir, "store.json")

    private var private = PrivateState()
    private fun open(d: File = dir, switch: (music: Boolean) -> Boolean = { true }) = LocalStore(d, d, { private }, switch)

    private fun until(what: String, ok: () -> Boolean) {
        repeat(100) { if (ok()) return; Thread.sleep(50) }
        throw AssertionError("等不到：$what")
    }

    private fun filled(): LocalStore = open().also { s ->
        s.records.toggleFavorite(lib, "歌/1.mp3", "1.mp3", false)
        s.records.savePosition(lib, "片.mkv", 600_000, 6_000_000)
        until("存盘") { File(store.path + ".bak").exists() }
    }

    /** 写到一半断电，文件坏了：从备份读回来，坏的那份留底 */
    @Test fun brokenFileComesBackFromBackup() {
        filled()
        store.writeText(store.readText().dropLast(9))
        val s = open()
        assertTrue(s.records.isFavorite(lib, "歌/1.mp3"))
        assertEquals(600_000L, s.records.position(lib, "片.mkv")?.positionMs)
        assertTrue(File(store.path + ".bad").exists())
        // 清除记录时留底的也一起删：里面还有被清掉的内容
        s.records.clearAllHistory()
        assertFalse(File(store.path + ".bad").exists())
        until("清空后存盘") { store.exists() && "片.mkv" !in store.readText() && "片.mkv" !in File(store.path + ".bak").readText() }
    }

    /** 移除私密库时，记录要在取消私密之前写完：[LocalStore.flush] 返回时文件里已经没有它了 */
    @Test fun flushWritesForgottenLibrary() {
        val s = filled()
        s.records.forget(lib.key)
        s.flush()
        assertFalse("片.mkv" in store.readText() || "1.mp3" in store.readText())
        assertNull(open().records.position(lib, "片.mkv"))
    }

    /** 长音频听到哪：和视频进度分开存，听完去掉，跟着「最近听过」一起清 */
    @Test fun longAudioSpots() {
        val s = open()
        s.records.saveListening(lib, "书/1.mp3", 600_000, 3_600_000)
        s.records.saveListening(lib, "歌/1.mp3", 100_000, 300_000) // 普通的歌不记
        assertEquals(setOf("lib:书/1.mp3"), s.history.listening.keys)
        assertEquals(600_000L, s.records.listening(lib, "书/1.mp3")?.positionMs)
        assertNull(s.records.position(lib, "书/1.mp3"))
        s.records.saveListening(lib, "书/1.mp3", 3_600_000, 3_600_000)
        assertNull(s.records.listening(lib, "书/1.mp3"))
        s.records.saveListening(lib, "书/1.mp3", 600_000, 3_600_000)
        s.records.clearRecents(music = false)
        assertEquals(1, s.history.listening.size)
        s.records.clearRecents(music = true)
        assertTrue(s.history.listening.isEmpty())
        // 「记录最近听过」关掉后不再记
        val off = open(tmp.newFolder()) { music -> !music }
        off.records.saveListening(lib, "书/1.mp3", 600_000, 3_600_000)
        assertTrue(off.history.listening.isEmpty())
    }

    /** 听到哪首记在文件夹那条上，不改顺序；0.21.0 写的没有这一项，照样能读 */
    @Test fun remembersLastSong() {
        store.writeText("""{"recents":[{"root":"lib","path":"b","name":"b","time":9},{"root":"lib","path":"歌","name":"歌","time":5,"folder":true}]}""")
        val s = open()
        assertEquals("", s.data.value.recents[1].song)
        s.heard(lib, "歌/2.mp3"); s.heard(lib, "别处/3.mp3")
        assertEquals(listOf("", "歌/2.mp3"), s.data.value.recents.map { it.song })
        assertEquals(listOf(9L, 5L), s.data.value.recents.map { it.time })
    }

    /** 设为私密后，它从「继续」移除过的路径不留在普通记录里 */
    @Test fun takesOffContinueWithLibrary() {
        val s = open()
        s.records.removeContinue("lib:a.mkv"); s.records.removeContinue("lib2:b.mkv")
        private = PrivateState.of(setOf("lib"))
        s.records.movePrivateOut()
        assertEquals(setOf("lib:a.mkv"), s.shelf.data.value.offContinue.keys)
        assertEquals(setOf("lib2:b.mkv"), s.history.offContinue.keys)
    }

    /** 0.18 及以前写的文件没有备份，照样能读 */
    @Test fun oldFileStillReads() {
        store.writeText("""{"positions":{"lib:a.mkv":{"positionMs":9000,"durationMs":90000,"updated":5}},"unsynced":["lib:b.mkv"],"unsyncedDone":["lib:b.mkv"]}""")
        store.setLastModified(1_700_000_000_000)
        val s = open()
        assertEquals(9000L, s.records.position(lib, "a.mkv")?.positionMs)
        assertTrue(s.records.finishedUnsynced("lib:b.mkv"))
        assertEquals(1_700_000_000_000, s.records.clearedAt("lib:b.mkv")) // 没记时间的，按文件最后一次存的时间算
    }

    /** 记录收进共用模块以后，文件还是原来的样子：没有多套一层，旧版能接着读 */
    @Test fun fileKeepsItsShape() {
        val old = """{"positions":{"lib:a.mkv":{"positionMs":9000,"durationMs":90000,"updated":5}},"recents":[{"root":"lib","path":"b","name":"b","time":9}],""" +
            """"favorites":[{"root":"lib","path":"a.mkv","name":"a.mkv","folder":false}],"watched":["lib:c.mkv"],"nextUp":{"lib:":{"path":"d.mkv","time":4}},""" +
            """"reading":{"lib:画":{"path":"画/1.jpg","index":0,"count":3,"updated":6}},"listening":{"lib:书.mp3":{"positionMs":1,"durationMs":2,"updated":3}},""" +
            """"offContinue":{"lib:e.mkv":7},"continueCleared":8,"sorts":{"lib":{}},"readModes":{"lib:画":"PAGE"}}"""
        val d = LocalStore.json.decodeFromString(StoreFile, old)
        fun tree(t: String) = LocalStore.json.parseToJsonElement(t)
        assertEquals(tree(old), tree(LocalStore.json.encodeToString(StoreFile, d)))
    }

    /** 有一项的值不认识（新版写的，装回旧版）：只有那一项回到默认，别的都在 */
    @Test fun unknownChoiceLosesOnlyItself() {
        store.writeText("""{"positions":{"lib:a.mkv":{"positionMs":9000,"durationMs":90000,"updated":5}},"sorts":{"lib":{"by":"FUTURE","desc":true}}}""")
        val s = open()
        assertEquals(9000L, s.records.position(lib, "a.mkv")?.positionMs)
        assertEquals(app.remoteplayer.data.SortOrder().by, s.sortOf(lib).by)
    }

    /** 存队列时去掉了私密库的：不留列表名，可能就是那个文件夹的 */
    @Test fun queueForgetsPrivateFolder() {
        val s = open()
        private = PrivateState.of(setOf("p"))
        fun item(root: String) = app.remoteplayer.playback.SavedItem(Root(root, root), FileEntry("1.mp3", "1.mp3"))
        s.saveQueue(app.remoteplayer.playback.PlayQueue(listOf(item("p"), item("lib"))), "密")
        assertEquals("播放队列", s.data.value.queueFolder)
        s.saveQueue(app.remoteplayer.playback.PlayQueue(listOf(item("lib"))), "歌")
        assertEquals("歌", s.data.value.queueFolder)
    }

    /** 私密库的东西：允许记也只留在手机上，不同步、不存进队列、不进首页的「最近」 */
    @Test fun privateStaysInside() {
        val p = Root("p", "密"); val s = open()
        for (allowed in listOf(emptySet(), PrivateAllow.entries.toSet())) {
            private = PrivateState.of(setOf("p")).copy(allowed = allowed, unlocked = true)
            s.records.savePosition(p, "a.mkv", 600_000, 6_000_000); s.records.saveListening(p, "书.mp3", 600_000, 6_000_000)
            assertEquals(allowed.isNotEmpty(), s.records.position(p, "a.mkv") != null)
            assertEquals(allowed.isNotEmpty(), s.records.listening(p, "书.mp3") != null)
            assertFalse(s.rules.syncsProgress(p, "a.mkv")); assertFalse(s.rules.queueable(p, "a.mkv"))
            assertTrue(s.rules.syncsProgress(lib, "a.mkv")); assertTrue(s.rules.queueable(lib, "a.mkv"))
            s.addRecent(p, "a.mkv", "a.mkv", folder = false)
            assertTrue(s.data.value.recents.isEmpty())
            assertEquals(if (allowed.isEmpty()) 0 else 1, s.shelf.data.value.recents.size)
        }
        val home = app.remoteplayer.ui.shelfHome(private, s.data.value, emptyMap())
        assertTrue(home.going.isEmpty() && home.recents.isEmpty())
    }

    /** 设为私密前同步给过电脑的进度，手机清掉以后不会又从电脑拿回来 */
    @Test fun privateTakesNothingFromPc() {
        val s = open()
        s.records.mergeRemote(lib, "a.mkv", 600_000, 6_000_000, 0)
        assertEquals(600_000L, s.records.position(lib, "a.mkv")?.positionMs)
        private = PrivateState.of(setOf("lib")).copy(allowed = PrivateAllow.entries.toSet(), unlocked = true)
        s.records.clearHistoryOf("lib")
        s.records.mergeRemote(lib, "a.mkv", 600_000, 6_000_000, 0)
        assertNull(s.records.position(lib, "a.mkv"))
    }

    /** 从别的 App 打开的文件，下次路径就变了：什么都不记 */
    @Test fun nothingKeptForOutsideFiles() {
        val s = open(); val r = External.root
        s.records.savePosition(r, "content://a", 600_000, 6_000_000); s.records.saveListening(r, "content://a", 600_000, 6_000_000)
        s.addRecent(r, "content://a", "a", folder = false)
        assertTrue(s.history.positions.isEmpty() && s.history.listening.isEmpty() && s.data.value.recents.isEmpty())
        assertFalse(s.rules.queueable(r, "a.mkv")); assertFalse(s.rules.syncsProgress(r, "a.mkv"))
    }

    /** 移除媒体库：带着文件路径的歌词、字幕偏移也删掉 */
    @Test fun forgetTakesOffsets() {
        val s = open()
        for (r in listOf("lib", "lib2")) { s.setLyricOffset("$r:a.mp3", 300); s.setSubOffset("$r:a.mkv", 300) }
        s.records.forget("lib")
        assertEquals(setOf("lib2:a.mp3"), s.data.value.lyricOffsets.keys)
        assertEquals(setOf("lib2:a.mkv"), s.data.value.subOffsets.keys)
    }

    /** 离线看完的，补传时要说清是什么时候看完的 */
    @Test fun finishedOfflineKeepsItsTime() {
        val s = open()
        val k = lib.itemKey("片.mkv")
        assertTrue(s.records.savePosition(lib, "片.mkv", 5_990_000, 6_000_000))
        s.records.markUnsynced(k, at = 1000, finished = true)
        assertEquals(1000L, s.records.clearedAt(k)); assertTrue(s.records.finishedUnsynced(k))
        // 又从中间开始看：不再是看完
        assertFalse(s.records.savePosition(lib, "片.mkv", 600_000, 6_000_000))
        s.records.markUnsynced(k, at = 2000, finished = false)
        assertFalse(s.records.finishedUnsynced(k)); assertTrue(s.history.clearedAt.isEmpty())
        // 清除继续观看后没有东西可补传，电脑上的进度不会被清掉
        s.records.clearPositions()
        assertTrue(s.history.unsynced.isEmpty())
    }

    /** 读不出来的文件夹沿用上次的内容，旁边名字相近的不算 */
    @Test fun unreadableFolderKeepsOldContent() {
        fun file(p: String) = p to LocalFile(FileEntry(p.substringAfterLast('/'), p), "doc:$p")
        fun folder(p: String) = p to LocalFolder(p, p, 0, emptyList(), emptyList())
        val old = LocalIndex(1, mapOf(folder(""), folder("a"), folder("a/b"), folder("ab")), mapOf(file("a/1.mp3"), file("a/b/2.mp3"), file("ab/3.mp3")), covers = mapOf("a/1.mp3" to "c"))
        val kept = old.under("a")
        assertEquals(setOf("a", "a/b"), kept.folders.keys)
        assertEquals(setOf("a/1.mp3", "a/b/2.mp3"), kept.files.keys)
        assertEquals(setOf("a/1.mp3"), kept.covers.keys)
        assertEquals(old, old.under(""))
        assertNull(old.under("没有").folders["没有"])
    }

    @Test fun ticksSlowlyInBackground() {
        assertEquals(200L, TickRules.nextMs(true, null))
        assertEquals(1000L, TickRules.nextMs(false, null))
        assertEquals(1000L, TickRules.nextMs(false, 30_000))
        assertEquals(320L, TickRules.nextMs(false, 320)) // 下一句歌词快到了
        assertEquals(50L, TickRules.nextMs(false, -5))
    }

    /** 输错密码后的等待按开机后的时间算 */
    @Test fun pinWaitIgnoresClock() {
        assertEquals(0L, PinBackoff.leftMs(4, 1000, 1000))
        assertEquals(30_000L, PinBackoff.leftMs(5, 1000, 1000))
        assertEquals(0L, PinBackoff.leftMs(5, 1000, 31_000))
        assertEquals(25_000L, PinBackoff.leftMs(5, 900_000, 5_000)) // 重启过：从开机算起
    }

    /** 看完打勾、记下一集；重看到一半取消；清除进度时一起清 */
    @Test fun watchedAndNextUp() {
        val s = open()
        val k = lib.itemKey("剧/1.mkv")
        assertTrue(s.records.savePosition(lib, "剧/1.mkv", 5_990_000, 6_000_000))
        assertTrue(k in s.history.watched)
        s.records.setNextUp(lib, "剧", "剧/2.mkv")
        assertEquals("剧/2.mkv", s.history.nextUp[lib.itemKey("剧")]?.path)
        s.records.savePosition(lib, "剧/1.mkv", 600_000, 6_000_000)
        assertFalse(k in s.history.watched)
        s.records.setNextUp(lib, "剧", null)
        assertTrue(s.history.nextUp.isEmpty())
        // 电脑上看完的也打勾；只是清掉进度的不算
        s.records.mergeRemote(lib, "剧/3.mkv", 0, 6_000_000, 0, finished = true)
        s.records.mergeRemote(lib, "剧/4.mkv", 0, 6_000_000, 0, finished = false)
        assertEquals(setOf(lib.itemKey("剧/3.mkv")), s.history.watched)
        s.records.setNextUp(lib, "剧", "剧/4.mkv")
        s.records.clearAllHistory()
        assertTrue(s.history.watched.isEmpty() && s.history.nextUp.isEmpty())
    }

    /** 离线看完的一集：下载好的里面没有下一集也要记着，连上电脑再算 */
    @Test fun nextUpOffline() {
        val s = open()
        s.records.setNextUp(lib, "剧", null, 5, after = "剧/2.mkv")
        val n = s.history.nextUp.getValue(lib.itemKey("剧"))
        assertEquals("剧/2.mkv", n.after); assertEquals("", n.path)
        s.records.setNextUp(lib, "剧", "剧/3.mkv", n.time)
        assertEquals(app.remoteplayer.data.NextUp("剧/3.mkv", 5), s.history.nextUp[lib.itemKey("剧")])
    }
}
