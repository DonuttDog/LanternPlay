package app.remoteplayer.util

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaFolder
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextUp
import kotlin.random.Random

/** 「连同子文件夹」随机的两种办法，音乐、视频、图片都一样 */
enum class RandomWay {
    /** 随机一个系列，从头开始 */
    SERIES,
    /** 不管先后，全部打乱 */
    ALL,
}

/**
 * 从好几层文件夹里随机挑一个「系列」：一部剧、一张专辑、一本漫画。手机和电脑播放器共用。
 *
 * - 一般一个文件夹是一个；分成「第 1 季、第 2 季」「第 1 话、第 2 话」「CD1、CD2」的几个文件夹合起来算一个，从最前面的开始。
 * - 视频文件夹里认不出是连续剧的（放着好几部电影），每个文件各算一个。
 * - 特典、花絮这类文件夹不挑，除非旁边没有别的。
 */
object RandomPick {
    /** 一个系列。[parts] 按先后排好：视频是一集一集的文件，歌和图片是文件夹 */
    data class Work(val key: String, val title: String, val type: MediaType, val parts: List<String>)

    /** 以前看到哪：[resume] 是没看完、该接着的那个和时间；[done] 是看完了的 */
    class Seen(val resume: Map<String, Long>, val done: Set<String>)

    /** 挑到的：从 [part] 开始。[again] 表示是接着上次的，不是从头 */
    data class Choice(val work: Work, val part: String, val again: Boolean)

    private const val CN = "[0-9零一二两三四五六七八九十百]+"
    private val ordinals = listOf(
        Regex("第\\s*($CN)\\s*[季部卷册冊集话話回章篇辑輯]"),
        Regex("(?i)(?<![a-z])(?:season|vol(?:ume)?\\.?|chapter|ch\\.?|disc|disk|cd|part|episode|ep|[sv](?=\\d))[ ._-]*(\\d{1,4})(?![a-z0-9])"),
        Regex("(?<![0-9.])(\\d{1,3})$"),
    )
    private val extra = Regex("(?i)^(sps?|特典.*|映像特典|花絮.*|预告.*|幕后.*|extras?|bonus|menus?|scans?|bk|booklet|samples?|trailers?|ncop.*|nced.*)$")

    private val extraFile = Regex("(?i)(?<![a-z])(sp|ova|oad|pv|cm|nc|ncop|nced|op|ed|menu|trailer|sample|preview)(?![a-z])|特典|花絮|预告|幕后")

    /** 文件夹名里的「第几」：前面的名字（用来比是不是同一部）和数字 */
    private fun ordinal(name: String): Pair<String, Int>? {
        val s = name.trim()
        val (at, n) = ordinals.firstNotNullOfOrNull { r -> r.find(s)?.let { m -> Series.number(m.groupValues[1])?.let { m.range.first to it } } } ?: return null
        // 开头括号里的是展会、日期之类（「(第12回某某展) 作品」），不是第几话
        if (s[0] in "(（" && s.take(at).none { it in ")）" }) return null
        return s.take(at).trim(' ', '-', '_', '.', '[', '(', '【', '（') to n
    }

    private fun up(p: String) = Format.parentOf(p)
    /** [path] 从外到里的每一级，不含 [base] 和它外面的 */
    private fun levels(path: String, base: String): List<String> =
        generateSequence(path) { if (it.isEmpty()) null else up(it) }.takeWhile { it.isNotEmpty() && it != base }.toList().asReversed()

    /**
     * [folders] 是 [base] 和它的子文件夹里直接放着这类文件的那些，认出有哪些系列。[baseTitle] 是 [base] 显示的名字。
     * [whole]：不合并也不去掉特典，每个文件夹各算一个（「全部打乱」图片时：随便哪一话）
     */
    fun works(folders: List<MediaFolder>, base: String, baseTitle: String, type: MediaType, whole: Boolean = false): List<Work> {
        fun title(p: String) = if (p == base || p.isEmpty()) baseTitle else Format.nameOf(p)
        if (whole) return folders.map { Work(it.path, title(it.path), type, listOf(it.path)) }
        val levels = folders.associate { it.path to levels(it.path, base) }
        fun extras(f: MediaFolder) = levels.getValue(f.path).filter { extra.matches(Format.nameOf(it)) }
        // 自己或里面有正片的那些文件夹
        val main = folders.filter { extras(it).isEmpty() }.flatMapTo(hashSetOf()) { levels.getValue(it.path) + it.path + base }
        val kept = folders.filterNot { f -> extras(f).any { up(it) in main } }
        // 同一个上级里，名字只差「第几」的几个文件夹
        val numbered: Map<String, Pair<String, Int>> = levels.values.flatten().distinct()
            .mapNotNull { p -> ordinal(Format.nameOf(p))?.let { p to it } }
            .groupBy { (p, o) -> up(p) to o.first.lowercase() }.values
            .filter { g -> g.map { it.second.second }.distinct().size > 1 }.flatten().toMap()

        class Part(val folder: MediaFolder, val key: String, val order: List<Int>, val title: String)
        val parts = kept.map { f ->
            val ls = levels.getValue(f.path)
            val first = ls.firstOrNull { it in numbered }
            Part(
                f, ls.joinToString("/") { l -> numbered[l]?.let { it.first.lowercase() + "\u0000" } ?: Format.nameOf(l) },
                ls.mapNotNull { numbered[it]?.second },
                // 合起来的用「第几」前面的名字，没有就用上级的
                if (first == null) title(f.path) else numbered.getValue(first).first.ifEmpty { title(up(first)) },
            )
        }
        val byOrder = Comparator<Part> { a, b ->
            a.order.zip(b.order).firstOrNull { it.first != it.second }?.let { it.first.compareTo(it.second) }
                ?: a.order.size.compareTo(b.order.size).takeIf { it != 0 } ?: NaturalOrder.compare(a.folder.path, b.folder.path)
        }
        return parts.groupBy { it.key }.flatMap { (key, g) ->
            val sorted = g.sortedWith(byOrder)
            if (type != MediaType.VIDEO) return@flatMap listOf(Work(key, sorted[0].title, type, sorted.map { it.folder.path }))
            val out = LinkedHashMap<String, Work>()
            fun add(k: String, title: String, files: List<String>) { out[k] = out[k]?.let { it.copy(parts = it.parts + files) } ?: Work(k, title, type, files) }
            for (p in sorted) {
                val files = p.folder.names.sortedWith(NaturalOrder).map { if (p.folder.path.isEmpty()) it else "${p.folder.path}/$it" }
                val shows = Series.of(files)?.shows().orEmpty()
                when {
                    // 一个文件夹里放着好几部剧，各算各的
                    shows.isNotEmpty() && p.order.isEmpty() && (shows.size > 1 || shows.values.single().size < files.size) -> {
                        if (shows.size == 1) add(key, p.title, shows.values.single()) else shows.forEach { (show, eps) -> add("$key|$show", Format.videoTitle(Format.stripExt(Format.nameOf(eps[0]))), eps) }
                        // 剧以外的电影也各算一个，片头曲、预告这些不算
                        val eps = shows.values.flatten().toSet()
                        files.filter { it !in eps && !extraFile.containsMatchIn(Format.nameOf(it)) }.forEach { add(it, Format.videoTitle(Format.stripExt(Format.nameOf(it))), listOf(it)) }
                    }
                    shows.isNotEmpty() -> add(key, p.title, shows.values.flatten())
                    p.order.isNotEmpty() -> add(key, p.title, files)
                    else -> files.forEach { add(it, Format.videoTitle(Format.stripExt(Format.nameOf(it))), listOf(it)) }
                }
            }
            out.values
        }
    }

    /**
     * 挑一个。没看过的优先；都看过了就从其余的里挑：看到一半的接着看，看完的从头。
     * [drawn] 是这次打开以来挑过的，先不重复，挑完一轮再来。
     */
    fun choose(works: List<Work>, seen: Seen, drawn: MutableSet<String>, random: Random = Random.Default): Choice? {
        if (works.isEmpty()) return null
        var left = works.filter { it.key !in drawn }
        if (left.isEmpty()) {
            val last = drawn.lastOrNull()
            drawn -= works.mapTo(HashSet()) { it.key }
            left = works.filter { it.key != last }.ifEmpty { works }
        }
        val fresh = left.filter { w -> w.parts.none { it in seen.resume || it in seen.done } }
        val w = fresh.ifEmpty { left }.random(random)
        drawn -= w.key; drawn += w.key // 排到最后
        return start(w, seen)
    }

    /** 从哪里开始：最近没看完的那个；看完了前几个的是下一个；没看过、全看完了的从头 */
    fun start(w: Work, seen: Seen): Choice {
        w.parts.filter { it in seen.resume }.maxByOrNull { seen.resume.getValue(it) }?.let { return Choice(w, it, true) }
        val last = w.parts.indexOfLast { it in seen.done }
        return if (last in 0 until w.parts.lastIndex) Choice(w, w.parts[last + 1], true) else Choice(w, w.parts[0], false)
    }

    /**
     * 从播放记录整理出 [Seen]，只看 [root] 这个库的（键都是「库:路径」）。
     * [unfinished] 是没看完的（或看到一半的图片文件夹）和时间，[next] 是看完一集后该看的那集
     */
    fun seen(root: String, unfinished: Map<String, Long>, done: Set<String>, next: Map<String, NextUp> = emptyMap()): Seen {
        val p = "$root:"
        val resume = HashMap<String, Long>()
        for ((k, at) in unfinished) if (k.startsWith(p)) resume[k.removePrefix(p)] = at
        for ((k, n) in next) if (k.startsWith(p) && n.path.isNotEmpty()) resume.merge(n.path, n.time, ::maxOf)
        return Seen(resume, done.filter { it.startsWith(p) }.mapTo(HashSet()) { it.removePrefix(p) })
    }

    /** 打乱一批文件，太多时只取 [SHUFFLE_MAX] 个（电脑上的库由服务端做，规则一样） */
    fun shuffle(files: List<FileEntry>, random: Random = Random.Default): List<FileEntry> = files.shuffled(random).take(SHUFFLE_MAX)

    const val SHUFFLE_MAX = 1000
    /** 至少这么多张图才算一本漫画、一组图。和服务端 albumMin 一致 */
    private const val ALBUM_MIN = 3

    /** 手机上的库、离线时：从文件清单整理出服务端给的那种文件夹列表。[files] 是 [base] 里面（连同子文件夹）的全部文件 */
    fun folders(files: Collection<FileEntry>, type: MediaType): List<MediaFolder> = files.groupBy { up(it.path) }.mapNotNull { (p, xs) ->
        val mine = xs.filter { it.type == type }
        if (mine.isEmpty() || type == MediaType.IMAGE && (mine.size < ALBUM_MIN || xs.any { it.playable })) null
        else MediaFolder(p, mine.size, if (type == MediaType.VIDEO) mine.map { it.name } else emptyList())
    }

    /** [base] 的子文件夹里（不含这一层）一共有多少 */
    fun below(files: Collection<FileEntry>, base: String): app.remoteplayer.data.Below {
        val sub = files.filter { up(it.path) != base }
        return app.remoteplayer.data.Below(sub.count { it.isVideo }, sub.count { it.isAudio }, folders(sub, MediaType.IMAGE).size)
    }

    /**
     * 子文件夹加起来是不是只有一个系列（一部剧的几季）：这时「随机一个系列」没得挑，不用给。
     * [folders] 是这一层的子文件夹名，[own] 是这一层自己有没有能放的。认不准时当作不止一个
     */
    fun single(folders: List<String>, own: Boolean): Boolean {
        val main = folders.filterNot { extra.matches(it) }.ifEmpty { folders }
        val os = main.map(::ordinal)
        return !own && main.size > 1 && null !in os && os.map { it!!.first.lowercase() }.distinct().size == 1
    }
}
