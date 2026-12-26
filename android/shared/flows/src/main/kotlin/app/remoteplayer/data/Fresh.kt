package app.remoteplayer.data

import app.remoteplayer.util.Format
import app.remoteplayer.util.ReadMode
import app.remoteplayer.util.Reader
import app.remoteplayer.util.Series
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 「新加的」怎么列、怎么写，手机和电脑共用。整理好的 [FreshGroup.images] 里只剩漫画 */
object Fresh {
    /** 整理电脑给的：普通图片文件夹不列（漫画照列），关掉「显示小说」的库不列小说。[mode] 是一个文件夹选过的阅读方式 */
    fun tidy(groups: List<FreshGroup>, books: Boolean, mode: (folder: String) -> ReadMode = { ReadMode.LTR }): List<FreshGroup> = groups.mapNotNull { g ->
        val comics = g.images.filter { Reader.isComic(it.path, it.count, mode(Format.parentOf(it.path))) }
        val n = g.copy(images = comics, books = if (books) g.books else 0)
        when {
            n.videos + n.songs > 0 -> n
            comics.isNotEmpty() -> n.copy(type = MediaType.IMAGE, first = comics.first().path)
            n.books > 0 -> n.copy(type = MediaType.BOOK)
            else -> null
        }
    }

    /** 媒体库卡片上的「新加 4 个」；没有新加的为 null */
    fun label(groups: List<FreshGroup>): String? = groups.takeIf { it.isNotEmpty() }?.let { "新加 ${count(it)}" }

    private fun count(groups: List<FreshGroup>): String {
        val videos = groups.sumOf { it.videos }
        val songs = groups.sumOf { it.songs }
        val read = groups.sumOf { it.images.size + it.books }
        val n = videos + songs + read
        return when (n) { songs -> "$n 首"; read -> "$n 本"; else -> "$n 个" }
    }

    /** 卡片下面的小字：「今天 · 3 集」 */
    fun note(g: FreshGroup, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String = "${day(g.added, now, zone)} · ${what(g)}"

    private fun what(g: FreshGroup): String = when (g.videos + g.songs + g.books + g.images.size) {
        1 -> when (g.type) { MediaType.VIDEO -> "视频"; MediaType.AUDIO -> "1 首"; MediaType.BOOK -> "小说"; MediaType.IMAGE -> "${g.images.first().count} 页" }
        g.videos -> if (g.episodes) "${g.videos} 集" else "${g.videos} 个视频"
        g.songs -> "${g.songs} 首"
        g.images.size -> "${g.images.size} 本漫画"
        g.books -> "${g.books} 本小说"
        else -> count(listOf(g))
    }

    private fun day(at: Long, now: Long, zone: ZoneId): String {
        val d = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (ChronoUnit.DAYS.between(d, today)) {
            in Long.MIN_VALUE..0L -> "今天"
            1L -> "昨天"
            in 2L..6L -> "周" + "一二三四五六日"[d.dayOfWeek.value - 1]
            else -> "${d.monthValue} 月 ${d.dayOfMonth} 日"
        }
    }

    /** 画成一张卡片：和「继续」里的同一个样子，没有进度条 */
    fun card(root: Root, g: FreshGroup): ShelfItem = ShelfItem(
        root,
        when (g.type) { MediaType.VIDEO, MediaType.BOOK -> g.first; MediaType.AUDIO, MediaType.IMAGE -> Format.parentOf(g.first) },
        // 文件夹的名字原样写；视频的去掉片源信息
        (if (g.folder) g.name else Format.stripExt(g.name).let { if (g.type == MediaType.VIDEO) Format.videoTitle(it) else it }).ifEmpty { root.title },
        g.type, "", null, if (g.type == MediaType.AUDIO) Format.parentOf(g.first) else g.first, g.added,
    )

    /** 点了打开哪个文件；null 是打开 [FreshGroup.path] 这个文件夹，让人自己挑 */
    fun fileOf(g: FreshGroup): String? = g.first.takeIf { !g.folder }

    /** 「继续」里正在追的那部剧来了这几集：是哪一张；不是在追的为 null */
    fun chasing(root: Root, g: FreshGroup, going: List<ShelfItem>): ShelfItem? {
        if (g.type != MediaType.VIDEO || g.folder && !g.episodes) return null
        fun show(path: String) = Series.mark(Format.stripExt(Format.nameOf(path)))?.show
        val folder = Format.parentOf(g.first)
        val mine = show(g.first) ?: return null
        return going.firstOrNull { it.type == MediaType.VIDEO && it.root.key == root.key && Format.parentOf(it.path) == folder && show(it.path) == mine }
    }

    /** 在追的剧只在「继续」那张上注明，这里去掉，不列两遍。[here] 是正打开着的文件夹：点进那部剧以后，新来的是哪几集还是要列 */
    fun withoutChased(root: Root, groups: List<FreshGroup>, going: List<ShelfItem>, here: String = "") =
        groups.filter { (here.isNotEmpty() && Format.parentOf(it.first) == here) || chasing(root, it, going) == null }

    /** 「继续」里的 [i] 后面注明的「新加 3 集」；没有新的一集为 null */
    fun addedTo(i: ShelfItem, groups: List<FreshGroup>, going: List<ShelfItem>): String? =
        groups.filter { chasing(i.root, it, going) == i }.sumOf { it.videos }.takeIf { it > 0 }?.let { "新加 $it 集" }

    /** 媒体库卡片的画面：新加的放在前面，不够的用原来挑的 [usual] 补 */
    fun picks(groups: List<FreshGroup>, usual: List<LibraryPreview.Pick>): List<LibraryPreview.Pick> {
        val all = (groups.map { LibraryPreview.Pick(it.type, it.first, Format.nameOf(it.first)) } + usual).distinctBy { it.path }
        return all.filter { it.type != MediaType.BOOK }.ifEmpty { all }.take(LibraryPreview.PICKS)
    }
}
