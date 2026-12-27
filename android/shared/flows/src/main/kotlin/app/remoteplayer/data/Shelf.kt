package app.remoteplayer.data

import app.remoteplayer.novel.NovelRecord
import app.remoteplayer.novel.NovelStore
import app.remoteplayer.novel.percent
import app.remoteplayer.text.*
import app.remoteplayer.util.Format
import app.remoteplayer.util.ReadMode
import app.remoteplayer.util.Reader

/** 一张卡片：没看完的视频、看过或手动加的小说和漫画、最近听的文件夹 */
data class ShelfItem(
    val root: Root,
    val path: String,
    val title: String,
    val type: MediaType,
    /** 「看到 12/30」「第三章」之类 */
    val note: String,
    /** 0~1；手动加进来还没看过的为 null */
    val progress: Float?,
    /** 漫画用看到的那张当封面；没看过的为 null */
    val cover: String? = null,
    val time: Long = 0,
    val finished: Boolean = false,
) {
    val key: String get() = root.itemKey(path)
}

/** 首页和私密页的内容由哪些记录拼出来（纯函数，便于测试）。[shown] 说一个库（[Root.key]）的东西要不要 */
object Shelf {
    /** 「继续」里最多放几项听歌的：歌没有进度，多了会把没看完的挤走 */
    private const val MUSIC = 3
    /** 看完一集后列出来的下一集，下面写这个 */
    val NEXT get() = say(Say.NEXT_EPISODE)

    private fun split(key: String, shown: (String) -> Boolean): Pair<Root, String>? {
        val at = key.indexOf(':')
        return if (at > 0 && shown(key.substring(0, at))) Root.of(key.substring(0, at)) to key.substring(at + 1) else null
    }

    /** 看过的小说和漫画 */
    fun read(shown: (String) -> Boolean, reading: Map<String, ReadSpot>, novels: Map<String, NovelRecord>): List<ShelfItem> =
        reading.mapNotNull { (k, s) ->
            val (root, path) = split(k, shown) ?: return@mapNotNull null
            ShelfItem(
                root, path, Format.nameOf(path).ifEmpty { root.title }, MediaType.IMAGE, say(Say.OF, s.index + 1, s.count),
                if (s.count > 0) (s.index + 1f) / s.count else 0f, s.path, s.updated, finished = s.index >= s.count - 1,
            )
        } + novels.mapNotNull { (k, r) ->
            val (root, path) = split(k, shown) ?: return@mapNotNull null
            if (r.updated == 0L) null
            else ShelfItem(root, path, NovelStore.titleOf(path), MediaType.BOOK, r.chapter, r.progress, null, r.updated, finished = r.progress >= 0.999f)
        }

    /** 书架：看过的加手动加的，最近看的在前。不列没看过的 */
    fun shelf(shown: (String) -> Boolean, read: List<ShelfItem>, d: PrivateData): List<ShelfItem> {
        val picks = d.picks.filter { shown(it.root) }.associateBy { it.key }
        val seen = read.map { it.key }.toSet()
        return (read.mapNotNull { i ->
            val pick = picks[i.key]
            if (pick == null && i.time <= (d.offShelf[i.key] ?: 0)) null else i.copy(time = maxOf(i.time, pick?.added ?: 0))
        } + picks.values.filter { it.key !in seen }.map { p ->
            ShelfItem(Root.of(p.root), p.path, if (p.type == MediaType.BOOK) NovelStore.titleOf(p.path) else p.name, p.type, say(Say.NOT_STARTED), null, time = p.added)
        }).sortedByDescending { it.time }
    }

    /** 继续：没看完的视频、小说和漫画，加上最近听的（[heard]），放在一起按时间排 */
    fun continuing(
        shown: (String) -> Boolean, watching: List<Watching>, read: List<ShelfItem>, offContinue: Map<String, Long>, cleared: Long,
        heard: List<RecentEntry> = emptyList(), limit: Int = 20, nextUp: Map<String, NextUp> = emptyMap(),
    ): List<ShelfItem> {
        fun List<ShelfItem>.listed() = filter { it.time > maxOf(cleared, offContinue[it.key] ?: 0) }.sortedByDescending { it.time }
        val unfinished = watching.filter { shown(it.root.key) && it.unfinished }
        val next = nextUp.mapNotNull { (folder, n) ->
            val root = split(folder, shown)?.first ?: return@mapNotNull null
            if (n.path.isEmpty()) return@mapNotNull null
            // 看完之后又看了这个文件夹里别的一集：那一集才是「继续」
            if (unfinished.any { it.root == root && it.path != n.path && it.updated >= n.time && Format.parentOf(it.path) == Format.parentOf(n.path) }) null else root to n
        }.associateBy { (root, n) -> root.itemKey(n.path) }
        val started = unfinished.map { it.root.itemKey(it.path) }.toSet()
        val videos = unfinished.map { w ->
            // 下一集以前看过一半：进度照旧，按刚看完上一集的时间排到前面
            val time = maxOf(w.updated, next[w.root.itemKey(w.path)]?.second?.time ?: 0)
            ShelfItem(w.root, w.path, Format.stripExt(Format.nameOf(w.path)), MediaType.VIDEO, "", w.positionMs.toFloat() / w.durationMs, w.path, time)
        } + next.filterKeys { it !in started }.values.map { (root, n) ->
            ShelfItem(root, n.path, Format.stripExt(Format.nameOf(n.path)), MediaType.VIDEO, NEXT, null, n.path, n.time)
        }
        // 电脑上每首歌记一条，折成文件夹后会重复，只留最近的一条
        val music = heard.filter { shown(it.root) }.sortedByDescending { it.time }.distinctBy { it.key }.map { r ->
            ShelfItem(r.rootRef, r.path, r.name.ifEmpty { r.rootRef.title }, MediaType.AUDIO, "", null, r.path, r.time)
        }
        // 放着视频直接换成歌，两条时间一样：刚点的歌在前
        return (music.listed().take(MUSIC) + videos + read.filterNot { it.finished }).listed().take(limit)
    }

    /** 首页的两段：「继续」，以及「最近」里除去已经在「继续」里的。[hidden] 是私密库，它们的东西一样都不进来 */
    fun home(
        hidden: (String) -> Boolean, watching: List<Watching>, reading: Map<String, ReadSpot>, novels: Map<String, NovelRecord>, recents: List<RecentEntry>,
        offContinue: Map<String, Long>, cleared: Long, nextUp: Map<String, NextUp> = emptyMap(),
    ): Home {
        val shown = { root: String -> !hidden(root) }
        // 0.20 及以前从「接着看」移除的书记在书自己的记录里
        val read = read(shown, reading, novels.filterValues { !it.unlisted })
        val going = continuing(shown, watching, read, offContinue, cleared, recents.filter { it.type == MediaType.AUDIO }, limit = 12, nextUp = nextUp)
        val keys = going.map { it.key }.toSet()
        return Home(going, recents.filter { shown(it.root) && it.key !in keys }.sortedByDescending { it.time }.distinctBy { it.type to it.key })
    }

    /** 首页要列的，私密的都去掉了（见 [PrivateState.recordable]） */
    fun home(private: PrivateState, h: History, novels: Map<String, NovelRecord>, recents: List<RecentEntry>): Home {
        fun <V> Map<String, V>.shown() = filterKeys { private.recordable(it.substringBefore(':'), it.substringAfter(':')) }
        return home(
            private::isPrivateLibrary, h.copy(positions = h.positions.shown()).watching(), h.reading.shown(), novels.shown(),
            recents.filter { private.recordable(it.root, it.path) }, h.offContinue, h.continueCleared, h.nextUp.shown(),
        ).copy(favorites = h.favorites.filter { private.recordable(it.root, it.path) })
    }

    data class Home(val going: List<ShelfItem>, val recents: List<RecentEntry>, val favorites: List<Favorite> = emptyList())

    /** 私密页要列的：只有私密库里的。直接打开的私密文件不列 */
    fun page(private: PrivateState, h: History, novels: Map<String, NovelRecord>, d: PrivateData): Page {
        val shown = private::isPrivateLibrary
        val read = read(shown, h.reading, novels)
        return Page(
            shelf(shown, read, d),
            continuing(shown, h.watching(), read, d.offContinue, d.continueCleared, nextUp = h.nextUp),
            if (private.allows(PrivateAllow.HISTORY)) d.recents.filter { shown(it.root) } else emptyList(),
            h.favorites.filter { shown(it.root) },
        )
    }

    data class Page(val shelf: List<ShelfItem>, val going: List<ShelfItem>, val recents: List<RecentEntry>, val favorites: List<Favorite>)

    /** 首页大图放哪一项：最近的那个，跳过普通图片文件夹，它们照样列在「继续」里。[mode] 是选过的阅读方式 */
    fun hero(going: List<ShelfItem>, reading: Map<String, ReadSpot>, mode: (ShelfItem) -> ReadMode = { ReadMode.LTR }): ShelfItem? =
        going.firstOrNull { i -> i.type != MediaType.IMAGE || reading[i.key]?.let { Reader.isComic(it.path, it.count, mode(i)) } == true }
}

/** 显示的名字：视频去掉「1080p.WEB-DL」这类片源信息 */
fun ShelfItem.showTitle() = if (type == MediaType.VIDEO) app.remoteplayer.util.Format.videoTitle(title) else title

/** 首页大图按钮上写什么：按看的是什么来 */
fun goOn(t: MediaType) = when (t) { MediaType.AUDIO -> say(Say.KEEP_LISTENING); MediaType.BOOK -> say(Say.KEEP_READING); MediaType.IMAGE -> say(Say.KEEP_VIEWING); else -> say(Say.KEEP_WATCHING) }

/** 卡片下面那行小字：视频写还剩多久，小说写看到哪一章，漫画写第几张，音乐写在哪个库 */
fun ShelfItem.noteIn(h: History): String = when (type) {
    MediaType.VIDEO -> h.positions[key]?.let { Format.remaining(it.positionMs, it.durationMs) } ?: note
    MediaType.AUDIO -> if (path.isEmpty()) say(Say.WHOLE_LIBRARY) else root.title
    else -> note.ifEmpty { progress?.let { say(Say.READ, percent(it)) }.orEmpty() }
}
