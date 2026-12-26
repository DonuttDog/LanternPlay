package app.remoteplayer

import app.remoteplayer.data.HistoryStore
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaEvents
import app.remoteplayer.data.MediaEventsHost
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextEpisode
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.PrivateStore
import app.remoteplayer.data.ProgressService
import app.remoteplayer.data.ProgressSync
import app.remoteplayer.data.RecordRules
import app.remoteplayer.data.RemoteProgress
import app.remoteplayer.data.Root
import app.remoteplayer.novel.NovelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** 视频看到哪：存、同步、离线补传；清掉的不会因为网络回得晚又写回来 */
class ProgressSyncTest {
    @get:Rule val tmp = TemporaryFolder()
    private val normal = Root.of("lib-a")
    private val private = Root.of("lib-p")
    private val length = 3_600_000L
    private val saved = MemoryRecords()
    private val rules = RecordRules({ PrivateState(mapOf("lib-p" to ""), hasPin = true, allowed = PrivateAllow.entries.toSet()) }, { true })
    private val records by lazy { HistoryStore(saved, rules, NovelStore(File(tmp.root, "novels.json"), tmp.root) { _, _ -> true }, PrivateStore(File(tmp.root, "private.json"))) }
    private var finished = 0
    /** 问的时候、发的时候、列文件夹的时候，中间发生的事 */
    private var meanwhile: () -> Unit = {}
    private var online = true
    private var remote = RemoteProgress()
    private val sent = mutableListOf<String>()
    private val service = object : ProgressService {
        override suspend fun progress(root: Root, path: String): RemoteProgress { meanwhile(); if (!online) throw IOException(); return remote }
        override suspend fun putProgress(root: Root, path: String, posMs: Long, durMs: Long, ageMs: Long, finished: Boolean) {
            meanwhile(); if (!online) throw IOException()
            sent += "$path $posMs${if (finished) " 看完" else ""}"
        }
    }
    private val next by lazy {
        NextEpisode(CoroutineScope(Dispatchers.Unconfined), records) { r, f ->
            meanwhile()
            Listing(r.key, f, f, items = (1..3).map { app.remoteplayer.data.FileEntry("第0${it}集.mkv", "剧/第0${it}集.mkv", 1, 1) })
        }
    }
    private val events by lazy {
        MediaEvents(records, rules, next, object : MediaEventsHost {
            override fun addRecent(root: Root, path: String, name: String, type: MediaType) {}
            override fun videoPlayed(root: Root, path: String, done: Boolean) { if (done) finished++ }
        }) { _, _ -> }
    }
    private fun sync(retries: Boolean = true) = ProgressSync(service, records, rules, events, retries)
    private fun at(path: String, root: Root = normal) = records.position(root, path)?.positionMs

    @Test fun savesAndSends() = runBlocking {
        val s = sync()
        s.send(s.save(normal, "a.mkv", 600_000, length)!!)
        assertEquals(600_000L, at("a.mkv")); assertEquals(listOf("a.mkv 600000"), sent)
        assertNull("停着没动过，不重新记", s.save(normal, "a.mkv", 600_000, length))
        s.send(s.save(normal, "a.mkv", 0, length, ended = true)!!)
        assertNull(at("a.mkv")); assertEquals("a.mkv 0 看完", sent.last()); assertEquals(1, finished)
        // 太靠前：清掉，不算看完
        s.send(s.save(normal, "b.mkv", 2_000, length)!!)
        assertEquals("b.mkv 0", sent.last()); assertEquals(1, finished)
        assertNull("私密的只留在本机", s.save(private, "p.mkv", 600_000, length)); assertEquals(600_000L, at("p.mkv", private))
    }

    /** 看完以后重放（单个循环、又打开看了几秒），停在 5 秒以内：本机还算看过，也不能让电脑那边变成没看完 */
    @Test fun replayingABitStaysWatched() = runBlocking {
        val s = sync()
        s.send(s.save(normal, "a.mkv", 0, length, ended = true)!!)
        s.send(s.save(normal, "a.mkv", 3_500, length)!!)
        assertEquals("a.mkv 0 看完", sent.last()); assertEquals("没有又看完一遍", 1, finished)
        // 离线时也一样，连上后补传的是看完
        online = false
        s.send(s.save(normal, "a.mkv", 2_000, length)!!)
        online = true; s.sendUnsynced()
        assertEquals("a.mkv 0 看完", sent.last())
        // 重新看到一半：不再算看过，这时拖回开头就是清掉
        s.send(s.save(normal, "a.mkv", 600_000, length)!!); assertEquals("a.mkv 600000", sent.last())
        s.send(s.save(normal, "a.mkv", 1_000, length)!!); assertEquals("a.mkv 0", sent.last())
        // 手动标为没看过的也是
        records.setWatched(normal, "a.mkv", true); records.setWatched(normal, "a.mkv", false)
        s.send(s.save(normal, "a.mkv", 1_000, length)!!); assertEquals("a.mkv 0", sent.last())
    }

    @Test fun offlineIsSentLater() = runBlocking {
        val s = sync()
        online = false
        s.send(s.save(normal, "a.mkv", 600_000, length)!!); s.send(s.save(normal, "b.mkv", length, length, ended = true)!!)
        assertEquals(2, records.history.unsynced.size)
        s.sendUnsynced(); assertEquals("还没连上", 2, records.history.unsynced.size)
        online = true
        s.sendUnsynced()
        assertEquals(listOf("a.mkv 600000", "b.mkv 0 看完"), sent); assertTrue(records.history.unsynced.isEmpty())
        online = false
        sync(retries = false).run { send(save(normal, "c.mkv", 600_000, length)!!) }
        assertTrue("电脑播放器不补传", records.history.unsynced.isEmpty())
    }

    @Test fun takesNewerFromTheOtherDevice() = runBlocking {
        val s = sync()
        assertFalse("电脑上没有", s.pull(normal, "a.mkv"))
        remote = RemoteProgress(true, 900_000, length, 0)
        assertTrue(s.pull(normal, "a.mkv")); assertEquals(900_000L, at("a.mkv"))
        assertFalse("私密的不问", s.pull(private, "p.mkv")); assertNull(at("p.mkv", private))
        online = false
        assertFalse(s.pull(normal, "b.mkv"))
    }

    /** 等电脑回话的时候清掉了记录 */
    @Test fun clearedWhileWaitingStaysCleared() = runBlocking {
        val s = sync()
        remote = RemoteProgress(true, 900_000, length, 0)
        meanwhile = { records.clearHistoryOf(normal.key) }
        assertFalse(s.pull(normal, "a.mkv")); assertNull(at("a.mkv"))
        events.videoFinished(normal, "剧/第01集.mkv")
        assertTrue("下一集", records.history.nextUp.isEmpty())
        online = false
        s.send(s.save(normal, "a.mkv", 600_000, length)!!)
        assertNull(at("a.mkv")); assertTrue("要补传的", records.history.unsynced.isEmpty())
        // 清的是别的库：照常
        meanwhile = { records.clearHistoryOf(private.key) }; online = true
        assertTrue(s.pull(normal, "a.mkv"))
        events.videoFinished(normal, "剧/第02集.mkv")
        assertNotNull(records.history.nextUp[normal.itemKey("剧")])
    }
}
