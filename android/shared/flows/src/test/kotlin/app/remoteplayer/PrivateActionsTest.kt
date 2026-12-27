package app.remoteplayer

import app.remoteplayer.data.API_VERSION
import app.remoteplayer.data.Favorite
import app.remoteplayer.data.History
import app.remoteplayer.data.HistoryStore
import app.remoteplayer.data.Library
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.PrivateActions
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.PrivateHost
import app.remoteplayer.data.PrivateSettings
import app.remoteplayer.data.PrivateState
import app.remoteplayer.data.PrivateStore
import app.remoteplayer.data.RecentEntry
import app.remoteplayer.data.RecordRules
import app.remoteplayer.data.Root
import app.remoteplayer.data.SavedPosition
import app.remoteplayer.data.ServerInfo
import app.remoteplayer.novel.NovelMark
import app.remoteplayer.novel.NovelStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 每个操作做了哪几步、按什么顺序。每一步都记下当时的样子：做到这一步时哪些库是私密的、还剩谁的记录 */
class PrivateActionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val steps = mutableListOf<String>()

    private inner class Settings : PrivateSettings {
        override var now = PrivateState()
        override fun savePrivate(id: String, path: String, on: Boolean) { now = now.with(id, path, on); steps += "存 ${now.eachLibrary { it }}" }
        override fun saveAllowed(what: PrivateAllow, on: Boolean) { now = now.copy(allowed = if (on) now.allowed + what else now.allowed - what); steps += "开关 $what $on" }
        override fun saveOff() { now = PrivateState(); steps += "存 []" }
    }

    private val saved = MemoryRecords()
    private val settings = Settings()
    private val store by lazy {
        HistoryStore(saved, RecordRules({ settings.now }, { true }), NovelStore(File(tmp.root, "novels.json"), tmp.root) { _, _ -> true }, PrivateStore(File(tmp.root, "private.json")))
    }
    private fun home() = saved.recents.map { it.root }
    private fun page() = store.shelf.data.value.recents.map { it.root }.sorted()
    private val actions by lazy {
        PrivateActions(settings, store, object : PrivateHost {
            override fun stopRecording(id: String) { steps += "不再记 $id，首页${home()}，进度${store.history.positions.size}" }
            override fun dropPictures(private: Boolean) { steps += "图片 $private" }
            override fun saveQueue(private: Boolean) { steps += "队列，私密的${settings.now.eachLibrary { it }}" }
            override fun saveRecords() { steps += "写盘，私密的${settings.now.eachLibrary { it }}，进度${store.history.positions.size}" }
            override fun leave(id: String) { steps += "离开 $id，进度${store.history.positions.size}" }
        })
    }

    private fun fill() {
        saved.recents = listOf("a", "p", "q").map { RecentEntry(it, "$it.mkv", "$it.mkv", 1, MediaType.VIDEO) }
        saved.history = History(positions = listOf("a", "p", "q").associate { "$it:$it.mkv" to SavedPosition(1, 2, 3) }, favorites = listOf(Favorite("p", "p.mkv", "", false)))
        steps.clear()
    }
    private fun done(): List<String> = steps.toList().also { steps.clear() }

    @Test fun setAndUnset() {
        fill()
        actions.setPrivate("p", "D:/p", clear = false)
        assertEquals(listOf("存 [p]", "图片 true", "队列，私密的[p]"), done())
        assertEquals(listOf("a", "q"), home()); assertEquals(listOf("p"), page())
        assertEquals(3, store.history.positions.size)

        val q = Root("q", "q")
        store.toggleFavorite(q, "q.mkv", "q.mkv", folder = false)
        store.novels.update(q, "q.txt") { it.copy(progress = 0.5f, updated = 1, marks = listOf(NovelMark(1, 0, "这里", "第一章", 0.1f, 1))) }
        store.shelf.addToShelf(q, "书", "书", MediaType.BOOK)
        actions.setPrivate("q", "D:/q", clear = true)
        assertTrue("自己收藏的留着", store.isFavorite(q, "q.mkv"))
        assertEquals("书签留着", 1, store.novels.of(q, "q.txt").marks.size)
        assertEquals("手动加进书架的留着", listOf("书"), store.shelf.data.value.picks.map { it.path })
        assertEquals("清之前已经从首页拿走了", listOf("存 [p, q]", "不再记 q，首页[a]，进度3", "图片 true", "队列，私密的[p, q]"), done())
        assertEquals(listOf("p"), page()); assertEquals(setOf("a:a.mkv", "p:p.mkv"), store.history.positions.keys)

        actions.setNormal("p")
        assertEquals(listOf("存 [q]", "图片 false", "队列，私密的[q]"), done())
        assertEquals("取消私密后不带回首页", listOf("a"), home()); assertTrue(page().isEmpty())
    }

    @Test fun switches() {
        fill(); actions.setPrivate("p", "", clear = false); done()
        actions.setAllowed(PrivateAllow.PROGRESS, false); assertEquals(3, store.history.positions.size)
        actions.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true); assertEquals(setOf("a:a.mkv", "q:q.mkv"), store.history.positions.keys)
        assertEquals("只动进度", listOf("p"), page())
        actions.setAllowed(PrivateAllow.HISTORY, true); assertEquals(listOf("p"), page())
        actions.setAllowed(PrivateAllow.HISTORY, false); assertTrue(page().isEmpty())
        assertEquals("普通库的不动", listOf("a", "q"), home())
        done()
        for (w in PrivateAllow.entries - PrivateAllow.HISTORY - PrivateAllow.PROGRESS) { actions.setAllowed(w, true); assertEquals(listOf("开关 $w true"), done()) }
    }

    @Test fun clear() {
        fill(); actions.setPrivate("p", "", clear = false); actions.setPrivate("q", "", clear = false); done()
        actions.clearRecords()
        assertEquals(listOf("不再记 p，首页[a]，进度3", "不再记 q，首页[a]，进度2"), done())
        assertEquals(setOf("a:a.mkv"), store.history.positions.keys); assertTrue(page().isEmpty()); assertEquals(listOf("a"), home())
        assertEquals("收藏留着", 1, store.history.favorites.size); assertEquals("还是私密的", listOf("p", "q"), settings.now.eachLibrary { it })
    }

    @Test fun off() {
        fill(); actions.setPrivate("p", "", clear = false); done()
        actions.turnOff()
        assertEquals(listOf("存 []", "图片 false", "队列，私密的[]"), done())
        assertTrue(page().isEmpty()); assertEquals(3, store.history.positions.size)
    }

    /** 先停下在用它的，再删记录，最后才取消私密 */
    @Test fun remove() {
        fill(); actions.setPrivate("p", "", clear = false); done()
        actions.removeLibrary("p")
        assertEquals("记录写完盘才取消私密", listOf("离开 p，进度3", "写盘，私密的[p]，进度2", "存 []", "图片 false", "队列，私密的[]"), done())
        assertEquals(setOf("a:a.mkv", "q:q.mkv"), store.history.positions.keys); assertTrue(store.history.favorites.isEmpty() && page().isEmpty())
        actions.removeLibrary("a")
        assertEquals("普通库没有私密设置要改", listOf("离开 a，进度2"), done())
        assertEquals(listOf("q"), home())
    }

    private fun info(roots: List<String>, removed: List<String> = emptyList(), paired: Boolean = true, api: Int = API_VERSION) =
        ServerInfo(paired = paired, api = api, roots = roots.map { Library(it, it) }, removed = removed)
    private fun private() = settings.now.eachLibrary { it }

    /** 电脑明确说移除了的才清，标记和记录一起；别的库的标记和记录都不动 */
    @Test fun clearsRemoved() {
        fill(); actions.setPrivate("p", "", clear = false); actions.setPrivate("q", "", clear = false); done()
        assertEquals(emptyList<String>(), actions.clearRemoved(info(listOf("a", "q"), removed = listOf("p", "别的")), emptySet()) { false })
        assertEquals(listOf("q"), private())
        assertEquals(setOf("a:a.mkv", "q:q.mkv"), store.history.positions.keys)
        assertEquals(listOf("a"), home()); assertEquals(listOf("q"), page()); assertTrue(store.history.favorites.isEmpty())
        done()
        actions.clearRemoved(info(listOf("a", "q"), removed = listOf("p")), emptySet()) { false }
        assertEquals("没有要清的就什么都不做", emptyList<String>(), done())
    }

    /** 分不清的一个都不动，只报出来：没共享给这台手机、旧版电脑端不给 removed、换了一台电脑 */
    @Test fun keepsUnsure() {
        fill(); actions.setPrivate("p", "", clear = false); actions.setPrivate("q", "", clear = false); actions.setPrivate("local-1", "", clear = false); done()
        assertEquals(listOf("p"), actions.clearRemoved(info(listOf("a", "q")), setOf("local-1")) { false })
        assertEquals("电脑还列着的，就算也说移除了，也不清", emptyList<String>(), actions.clearRemoved(info(listOf("p", "q"), removed = listOf("p")), setOf("local-1")) { false })
        assertEquals("手机上还有下载的留给用户", listOf("p"), actions.clearRemoved(info(listOf("q"), removed = listOf("p")), setOf("local-1")) { it == "p" })
        // 没配对、电脑端太旧：列表不可信
        assertEquals(emptyList<String>(), actions.clearRemoved(info(emptyList(), listOf("p"), paired = false), emptySet()) { false })
        assertEquals(emptyList<String>(), actions.clearRemoved(info(emptyList(), listOf("p"), api = API_VERSION - 1), emptySet()) { false })
        assertEquals(listOf("p", "q", "local-1"), private()); assertEquals(3, store.history.positions.size); assertTrue(done().isEmpty())
    }
}
