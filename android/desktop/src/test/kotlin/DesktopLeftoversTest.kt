import app.remoteplayer.data.Folders
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.data.SortBy
import app.remoteplayer.data.SortOrder
import app.remoteplayer.data.PrivateActions
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.storage.DesktopPrivateHost
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.desktop.net.External
import app.remoteplayer.desktop.net.LocalApi
import app.remoteplayer.desktop.playback.Playback
import app.remoteplayer.desktop.playback.desktopEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 和界面上用的同一套 */
internal val DesktopStore.private get() = PrivateActions(privacy, records, DesktopPrivateHost({}, {}, {}))

/** 该清的没清干净、不该丢的丢了 */
class DesktopLeftoversTest {
    private val pub = Root("lib-a", "电影")
    private val priv = Root("lib-p", "另一个")
    private fun temp() = kotlin.io.path.createTempDirectory("desk").toFile()

    /** 设为私密前看过的，默认不许记「最近」时也要搬走：不然「清除最近看过」清不掉它，取消私密后又回到首页 */
    @Test fun oldRecentsLeaveTheHomeList() {
        val dir = temp(); val s = DesktopStore(dir)
        s.addRecent(pub, "a.mkv", "a.mkv"); s.addRecent(priv, "密.mkv", "密.mkv")
        s.private.setPrivate(priv.key, "D:/S", clear = false)
        assertEquals(listOf("a.mkv"), s.data.value.recents.map { it.path })
        s.records.clearRecents(music = false); s.flush()
        assertFalse("密.mkv" in File(dir, "desktop.json").readText())
        s.private.setNormal(priv.key); s.flush()
        assertTrue(s.data.value.recents.isEmpty())
        assertFalse("密.mkv" in File(dir, "private.json").readText())
    }

    /** 0.27.0 留在 desktop.json 里的，打开时搬走 */
    @Test fun oldFileIsTidiedOnStart() {
        val dir = temp()
        File(dir, "privacy.json").writeText("""{"roots":{"lib-p":"D:/S"}}""")
        File(dir, "desktop.json").writeText("""{"recents":[{"root":"lib-p","path":"密.mkv","name":"密.mkv","at":9},{"root":"file","path":"D:/S/密2.mkv","name":"密2.mkv","at":8},{"root":"lib-a","path":"a.mkv","name":"a.mkv","at":7}]}""")
        val s = DesktopStore(dir)
        assertEquals(listOf("a.mkv"), s.data.value.recents.map { it.path })
        assertEquals(listOf("密.mkv"), s.shelf.data.value.recents.map { it.path })
    }

    /** 从资源管理器直接打开的、在私密库文件夹里的：跟着私密库一起清，普通的清除不动它 */
    @Test fun filesOpenedDirectlyFollowTheirLibrary() {
        fun filled() = DesktopStore(temp()).also {
            it.private.setPrivate(priv.key, "D:\\S", clear = false)
            it.records.savePosition(External.root, "D:/S/密.mkv", 600_000, 3_600_000)
            it.records.savePosition(External.root, "D:/SS/别的.mkv", 600_000, 3_600_000)
        }
        fun DesktopStore.left() = history.positions.keys.map { it.substringAfterLast('/') }.toSet()
        assertEquals(setOf("别的.mkv"), filled().also { it.records.clearHistoryOf(priv.key) }.left())
        assertEquals(setOf("别的.mkv"), filled().also { it.private.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true) }.left())
        assertEquals(setOf("密.mkv"), filled().also { it.records.clearPositions() }.left())
        assertEquals(emptySet<String>(), filled().also { it.records.clearAllHistory() }.left())
    }

    /** 有一项的值不认识（新版写的，装回旧版）：只有那一项回到默认，存一次以后别的都还在 */
    @Test fun unknownChoiceLosesOnlyItself() {
        val dir = temp(); val f = File(dir, "desktop.json")
        f.writeText("""{"volume":33,"positions":{"lib-a:a.mkv":{"posMs":600000,"durMs":3600000,"at":5}},"sorts":{"lib-a":{"by":"FUTURE"}}}""")
        val s = DesktopStore(dir)
        assertEquals(33, s.data.value.volume); assertNotNull(s.records.position(pub, "a.mkv"))
        s.flush(); assertTrue("a.mkv" in f.readText())
    }

    /** 是 JSON、但内容对不上：用备份，坏的那份留底 */
    @Test fun wrongShapeFallsBackToBackup() {
        val dir = temp(); val f = File(dir, "desktop.json")
        f.writeText("""{"volume":"很响","positions":[]}""")
        File(f.path + ".bak").writeText("""{"volume":33}""")
        assertEquals(33, DesktopStore(dir).data.value.volume)
        assertEquals(1, dir.listFiles()!!.count { ".broken-" in it.name })
    }

    /** 移除媒体库：记录和排序都没了，也不再是私密库 */
    @Test fun removedLibraryLeavesNothing() {
        val s = DesktopStore(temp())
        s.private.setPrivate(priv.key, "D:/S", clear = false)
        for (r in listOf(pub, priv)) { s.setSort(r, SortOrder(SortBy.SIZE)); s.records.savePosition(r, "a.mkv", 600_000, 3_600_000) }
        s.private.removeLibrary(priv.key)
        assertEquals(setOf(pub.key), s.data.value.sorts.keys)
        assertNull(s.records.position(priv, "a.mkv")); assertNotNull(s.records.position(pub, "a.mkv"))
        assertFalse(s.privacy.isPrivate(priv.key))
    }

    /** 移除的是正在放的私密库：它不再算私密，队列里剩下的文件名不能因此存进普通的记录 */
    @Test fun removedLibraryLeavesTheQueue() {
        val dir = temp(); val store = DesktopStore(dir)
        val scope = CoroutineScope(SupervisorJob() + OneThread())
        val p = Playback(LocalApi(), store, scope, desktopEvents(Folders({ SortOrder() }, read = LocalApi()::list), store, scope), pageOpen = { false }, newOutput = { FakeOutput() }, now = { 1L })
        val actions = PrivateActions(store.privacy, store.records, DesktopPrivateHost(p::saveQueue, p::dropLibrary, p::stopRecording))
        fun f(n: String) = FileEntry(n, n, 1, 1)
        actions.setPrivate(priv.key, "D:/S", clear = false)
        p.play(priv, listOf(f("密1.mp3"), f("密2.mp3")), null, "密的文件夹", shuffle = false)
        p.enqueue(pub, listOf(f("普通.mp3")), next = false)
        p.enqueue(External.root, listOf(FileEntry("密3.mp3", "D:/S/密3.mp3", 1, 1)), next = false)
        actions.removeLibrary(priv.key)
        p.saveQueue(); store.flush()
        assertFalse("存盘的", dir.walkTopDown().filter { it.isFile }.any { "密" in it.readText() })
        assertEquals(listOf("普通.mp3"), p.ui.value.queue.items.map { it.file.name })
        p.release(); scope.cancel()
    }

    /** 清记录时正在放的：不停，但放到哪不能又写回来；别的文件、之后重新打开的照常记 */
    @Test fun clearedWhilePlayingStaysCleared() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val dir = temp(); val secret = File(dir, "S").apply { mkdirs() }; val open = File(dir, "O").apply { mkdirs() }
        fun file(d: File, n: String) = File(d, n).apply { writeText("x") }.let { FileEntry(n, it.absolutePath.replace('\\', '/'), 1, 1) }
        val folder = secret.absolutePath.replace('\\', '/')
        for ((label, clear) in listOf<Pair<String, (PrivateActions) -> Unit>>("设为私密" to { it.setPrivate(priv.key, folder, clear = true) }, "清除私密记录" to { it.clearRecords() })) {
            for ((d, name) in listOf(secret to "密.mkv", secret to "密.mp3", open to "普通.mkv")) {
                val what = "$label，$name"; val kept = d == open
                val store = DesktopStore(temp()); val outputs = mutableListOf<FakeOutput>()
                var clock = 1_000_000L
                val p = Playback(LocalApi(), store, scope, desktopEvents(Folders({ SortOrder() }, read = LocalApi()::list), store, scope), pageOpen = { true }, newOutput = { FakeOutput().also(outputs::add) }, now = { clock })
                val actions = PrivateActions(store.privacy, store.records, DesktopPrivateHost(p::saveQueue, p::dropLibrary, p::stopRecording))
                for (a in listOf(PrivateAllow.HISTORY, PrivateAllow.PROGRESS)) actions.setAllowed(a, true)
                actions.setPrivate(priv.key, folder, clear = false)
                val files = listOf(file(d, name), file(d, "下一个.mkv"))
                fun saved() = listOfNotNull(store.records.position(External.root, files[0].path), store.records.listening(External.root, files[0].path)).map { it.positionMs }
                fun recents() = store.data.value.recents.count { it.path == files[0].path }
                fun playTo(ms: Long) {
                    fun out() = outputs.firstOrNull { !it.destroyed && !it.state.value.idle && it.state.value.path?.endsWith(p.current!!.file.name) == true }
                    for (i in 0 until 300) if (out() == null) Thread.sleep(10) else break
                    out()!!.opened(3_600_000, ms); clock += 60_000
                }

                p.attach(1); p.play(External.root, files, files[0], "", shuffle = false); playTo(600_000); p.saveProgress()
                assertEquals(what, listOf(600_000L), saved())
                clear(actions)
                assertTrue("$what，还在放", p.isPlaying)
                playTo(900_000); p.pause()
                assertEquals("$what，暂停后", if (kept) listOf(900_000L) else emptyList(), saved())
                // 关掉播放页再打开，还是同一次播放
                p.detach(); p.attach(2); p.togglePause(); playTo(1_200_000); p.saveProgress()
                assertEquals("$what，重开播放页", if (kept) listOf(1_200_000L) else emptyList(), saved())
                if (!kept) assertEquals("$what，最近", 0, recents())
                p.next(); playTo(700_000); p.previous(); playTo(800_000); p.saveProgress()
                assertEquals("$what，重新打开", listOf(800_000L), saved())
                p.release()
            }
        }
        scope.cancel()
    }

    /** 私密的歌从队列里拿掉以后（锁上，或一首首移走），原来的文件夹名也不留 */
    @Test fun queueForgetsPrivateFolder() {
        val dir = temp(); val store = DesktopStore(dir)
        store.private.setPrivate(priv.key, "D:/S", clear = false)
        val scope = CoroutineScope(SupervisorJob() + OneThread())
        fun player() = Playback(LocalApi(), store, scope, desktopEvents(Folders({ SortOrder() }, read = LocalApi()::list), store, scope), pageOpen = { false }, newOutput = { FakeOutput() }, now = { 1L })
        fun f(n: String) = FileEntry(n, n, 1, 1)
        for (take in listOf<(Playback) -> Unit>({ it.dropPrivate() }, { it.remove(0) })) {
            val p = player()
            p.play(priv, listOf(f("密.mp3")), null, "密的文件夹", shuffle = false)
            p.enqueue(pub, listOf(f("普通.mp3")), next = false)
            p.next(); p.saveQueue()
            assertFalse("存盘的", "密" in store.data.value.queueFolder)
            assertEquals("还没拿掉，解锁着照常显示", "密的文件夹", p.ui.value.folderName)
            take(p)
            assertEquals(listOf("普通.mp3"), p.ui.value.queue.items.map { it.file.name })
            assertFalse("界面上的", "密" in p.ui.value.folderName)
            p.release()
            assertFalse("重开以后", "密" in player().also { it.release() }.ui.value.folderName)
        }
        scope.cancel()
    }
}
