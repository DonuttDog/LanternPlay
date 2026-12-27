package app.remoteplayer.util

import app.remoteplayer.text.*
import app.remoteplayer.util.SaidException
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.History
import app.remoteplayer.data.MediaFolder
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextUp
import app.remoteplayer.data.ReadSpot
import app.remoteplayer.data.Root
import app.remoteplayer.data.ShuffledFiles
import app.remoteplayer.data.Watching
import app.remoteplayer.data.only
import java.io.IOException

/** 「连同子文件夹」随机：取文件夹、挑一个、排好要放的。手机和电脑播放器只管给数据和打开结果 */
object RandomPlay {
    /** 数据从哪来 */
    interface Source {
        /** 直接放着 [type] 的文件夹，连同子文件夹 */
        suspend fun under(type: MediaType): List<MediaFolder>
        suspend fun shuffled(type: MediaType): ShuffledFiles
        /** 一个文件夹里的文件，按文件名排 */
        suspend fun files(folder: String): List<FileEntry>
    }

    /** 播放记录里和随机有关的。键都是 [Root.itemKey]，可以带着别的库的 */
    class Records(
        val videos: List<Watching> = emptyList(), val watched: Set<String> = emptySet(), val nextUp: Map<String, NextUp> = emptyMap(),
        val reading: Map<String, ReadSpot> = emptyMap(), /** 长音频听到哪的时间 */ val listening: Map<String, Long> = emptyMap(),
    ) {
        constructor(h: History) : this(h.watching(), h.watched, h.nextUp, h.reading, h.listening.mapValues { it.value.updated })
    }

    /**
     * 要打开的。图片是看图，其余是播放：[start] 是从哪个开始，null 表示 [files] 要打乱着放。
     * [title] 是挑到的名字，[again] 表示接着上次的；[total] 比 [files] 多时说明只取了一部分
     */
    class Result(val type: MediaType, val folder: String, val files: List<FileEntry>, val start: FileEntry?, val title: String, val again: Boolean, val total: Int) {
        /** 给用户的提示，没什么要说的为 null */
        val note: String? get() = when {
            start != null -> if (!again) say(Say.PICKED, title) else if (type == MediaType.AUDIO) say(Say.PICKED_PLAYING_FROM_WHERE_YOU_LEFT_OFF, title) else say(Say.PICKED_OPENING_WHERE_YOU_LEFT_OFF, title)
            total > files.size -> say(Say.PICKED_OF_AT_RANDOM, total, files.size)
            else -> null
        }
    }

    /** 一个系列分在很多文件夹里时，最多接着放这么多个文件夹 */
    private const val FOLDERS = 8

    /** 这次打开以来挑过的，只在内存里 */
    private val drawn = HashMap<String, MutableSet<String>>()

    /** 没有能放的时返回 null。读文件夹出错照样往外抛 */
    suspend fun pick(root: Root, base: String, baseTitle: String, type: MediaType, way: RandomWay, from: Source, records: Records): Result? {
        if (way == RandomWay.ALL && type != MediaType.IMAGE) {
            val s = from.shuffled(type)
            return if (s.items.isEmpty()) null else Result(type, base, s.items, null, baseTitle, false, s.total)
        }
        val works = RandomPick.works(from.under(type), base, baseTitle, type, whole = way == RandomWay.ALL)
        val used = synchronized(drawn) { drawn.getOrPut("${root.itemKey(base)}|$type|$way") { linkedSetOf() } }
        val c = RandomPick.choose(works, seen(root, type, records), used) ?: return null
        val gone = SaidException(say(Say.WAS_JUST_MOVED_OR_DELETED_TRY_AGAIN, c.work.title))
        if (type == MediaType.IMAGE) {
            val images = from.files(c.part).only(type)
            val spot = records.reading[root.itemKey(c.part)]?.takeIf { c.again }
            val start = images.firstOrNull { it.path == spot?.path } ?: images.firstOrNull() ?: throw gone
            return Result(type, c.part, images, start, c.work.title, c.again, images.size)
        }
        // 从挑到的那个文件夹起，后面的季、碟也接着放
        val at = if (type == MediaType.VIDEO) Format.parentOf(c.part) else c.part
        val folders = c.work.parts.map { if (type == MediaType.VIDEO) Format.parentOf(it) else it }.distinct().dropWhile { it != at }.take(FOLDERS)
        val all = folders.flatMap { from.files(it).only(type) }
        val files = if (type == MediaType.VIDEO) all.associateBy { it.path }.let { m -> c.work.parts.mapNotNull(m::get) } else all
        val start = when {
            type == MediaType.VIDEO -> files.firstOrNull { it.path == c.part }
            // 有声书：接着上次听的那一段
            c.again -> files.filter { Format.parentOf(it.path) == at }.let { l -> l.maxByOrNull { records.listening[root.itemKey(it.path)] ?: 0 } }
            else -> files.firstOrNull()
        } ?: throw gone
        return Result(type, at, files, start, c.work.title, c.again, files.size)
    }

    /** [RandomPick.Work.parts] 视频是文件，歌和图片是文件夹 */
    internal fun seen(root: Root, type: MediaType, r: Records): RandomPick.Seen = when (type) {
        MediaType.VIDEO -> RandomPick.seen(root.key, r.videos.filter { it.unfinished }.associate { it.root.itemKey(it.path) to it.updated }, r.watched, r.nextUp)
        MediaType.IMAGE -> {
            val (done, half) = r.reading.entries.filter { it.value.index > 0 }.partition { it.value.index >= it.value.count - 1 }
            RandomPick.seen(root.key, half.associate { it.key to it.value.updated }, done.mapTo(HashSet()) { it.key })
        }
        else -> RandomPick.seen(root.key, r.listening.entries.groupBy({ k -> k.key.substringBefore(':') + ":" + Format.parentOf(k.key.substringAfter(':')) }, { it.value }).mapValues { it.value.max() }, emptySet())
    }
}
