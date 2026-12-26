package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.HistoryStore
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaEvents
import app.remoteplayer.data.MediaEventsHost
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextEpisode
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.PrivateStore
import app.remoteplayer.data.RecordRules
import app.remoteplayer.data.Root
import app.remoteplayer.novel.NovelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 「打开了」「放完了」以后记到了哪些地方 */
class MediaEventsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val normal = Root.of("lib-a")
    private val private = Root.of("lib-p")
    private var state = PrivateState(mapOf("lib-p" to ""), hasPin = true, allowed = PrivateAllow.entries.toSet())
    private val rules = RecordRules({ state }, { true })
    private val records by lazy { HistoryStore(MemoryRecords(), rules, NovelStore(File(tmp.root, "novels.json"), tmp.root) { _, _ -> true }, PrivateStore(File(tmp.root, "private.json"))) }
    private var offline = false
    private var asked = 0
    private val next by lazy {
        NextEpisode(CoroutineScope(Dispatchers.Unconfined), records) { root, folder ->
            asked++
            // 离线时只有下载好的前两集
            Listing(root.key, folder, folder, items = (1..if (offline) 2 else 4).map { FileEntry("第0${it}集.mkv", "$folder/第0${it}集.mkv", 1, 1) }, offline = offline)
        }
    }
    private val told = mutableListOf<String>()
    private val events by lazy {
        MediaEvents(records, rules, next, object : MediaEventsHost {
            override fun addRecent(root: Root, path: String, name: String, type: MediaType) { told += "最近 $type $path" }
            override fun videoPlayed(root: Root, path: String, done: Boolean) { told += "追剧 $path ${if (done) "看完" else "在看"}" }
        }) { _, path -> told += "不新了 $path" }
    }
    private fun heard() = told.toList().also { told.clear() }

    @Test fun videoAndMusic() {
        events.videoReady(normal, "a.mkv", "a", record = true)
        assertEquals(listOf("最近 VIDEO a.mkv", "追剧 a.mkv 在看"), heard())
        events.videoReady(normal, "a.mkv", "a", record = false)
        assertEquals("刚清过记录：追剧也不记", emptyList<String>(), heard())
        events.started(normal, "a.mkv"); events.watched(normal, "a.mkv", "a"); events.heard(normal, "专辑", "专辑")
        assertEquals(listOf("不新了 a.mkv", "最近 VIDEO a.mkv", "最近 AUDIO 专辑"), heard())
    }

    /** 小说和图片只有私密库的进私密页，没放开「记录最近」就不记 */
    @Test fun booksAndPictures() {
        fun shelf() = records.shelf.data.value.recents.map { "${it.type} ${it.path}" }.toSet()
        for (r in listOf(normal, private)) { events.bookOpened(r, "书.txt"); events.pictureOpened(r, "漫画/2.jpg", "漫画"); events.pictureOpened(r, "单张.jpg", null) }
        assertEquals(setOf("BOOK 书.txt", "IMAGE 漫画"), shelf())
        assertEquals(List(2) { listOf("不新了 书.txt", "不新了 漫画/2.jpg", "不新了 单张.jpg") }.flatten(), heard())
        state = state.copy(allowed = emptySet())
        events.bookOpened(private, "另一本.txt")
        assertEquals(2, shelf().size)
    }

    @Test fun finishedLeadsToTheNextOne() = runBlocking {
        fun saved() = records.history.nextUp[normal.itemKey("剧")]
        events.videoFinished(normal, "剧/第01集.mkv")
        assertEquals("剧/第02集.mkv", saved()?.path)
        assertEquals(listOf("追剧 剧/第01集.mkv 看完"), heard())
        events.videoFinished(normal, "剧/第01集.mkv")
        assertEquals("放完和换下一个各通知一次，只问一次列表", 1, asked)

        // 离线时接不上的，连上以后再算
        offline = true
        events.videoFinished(normal, "剧/第02集.mkv")
        assertEquals("剧/第02集.mkv", saved()?.after)
        next.settle()
        assertEquals("还没连上，不动", "剧/第02集.mkv", saved()?.after)
        offline = false
        next.settle()
        assertEquals("剧/第03集.mkv", saved()?.path); assertNull(saved()?.after)
        assertTrue(records.history.nextUp.size == 1)
    }
}
