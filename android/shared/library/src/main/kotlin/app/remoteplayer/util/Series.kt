package app.remoteplayer.util

import app.remoteplayer.text.*

/**
 * 从文件名认出一个文件夹里放的是不是连续剧，下一集是哪个。认不准就当不是：
 * 放着几部电影的文件夹不能乱说「下一集」。
 */
object Series {
    /** 一个文件名读出来的：[show] 是片名（只留字母和文字，用来比是不是同一部），[clear] 是集数写得很明确（S01E02、第 3 集） */
    data class Mark(val show: String, val season: Int, val number: Int, val clear: Boolean)

    private const val CN = "[0-9零一二两三四五六七八九十百]+"
    private val seasonEpisode = Regex("(?i)(?<![a-z0-9])s(\\d{1,2})[ ._-]?ep?(\\d{1,4})(?![0-9])")
    private val cnEpisode = Regex("第\\s*($CN)\\s*[集话話回期]")
    private val cnSeason = Regex("第\\s*($CN)\\s*季")
    private val season = Regex("(?i)(?<![a-z0-9])(?:season[ ._]?|s)(\\d{1,2})(?![a-z0-9])")
    private val ep = Regex("(?i)(?<![a-z0-9])ep?[ ._]?(\\d{1,4})(?![a-z0-9])")
    private val bracket = Regex("[\\[【](\\d{1,3})(?:v\\d)?[]】]")
    /** 光是一个数字；带小数的（总集篇 12.5）不认 */
    private val plain = Regex("(?<![0-9a-zA-Z.])(\\d{1,3})(?![0-9a-zA-Z]|\\.\\d)")
    private val word = Regex("[^\\p{L}]+")

    /** [name] 不带扩展名；读不出第几集返回 null */
    fun mark(name: String): Mark? {
        fun show(cut: IntRange, s: String = name) = Format.videoTitle(s.take(cut.first)).lowercase().replace(word, "")
        val s = cnSeason.find(name) ?: season.find(name)
        val sn = s?.let { number(it.groupValues[1]) } ?: 1
        fun cutAt(m: MatchResult) = if (s != null && s.range.first < m.range.first) s.range else m.range
        seasonEpisode.find(name)?.let { return Mark(show(it.range), it.groupValues[1].toInt(), it.groupValues[2].toInt(), true) }
        cnEpisode.find(name)?.let { m -> number(m.groupValues[1])?.let { return Mark(show(cutAt(m)), sn, it, true) } }
        ep.find(name)?.let { return Mark(show(cutAt(it)), sn, it.groupValues[1].toInt(), true) }
        bracket.find(name)?.let { return Mark(show(cutAt(it)), sn, it.groupValues[1].toInt(), true) }
        val title = Format.videoTitle(name)
        return plain.findAll(title).lastOrNull()?.let { Mark(title.take(it.range.first).lowercase().replace(word, ""), sn, it.groupValues[1].toInt(), false) }
    }

    /** 阿拉伯数字或中文数字；认不出返回 null */
    internal fun number(t: String): Int? {
        t.toIntOrNull()?.let { return it }
        var total = 0
        var cur = 0
        for (c in t) when (c) {
            '百' -> { total += maxOf(cur, 1) * 100; cur = 0 }
            '十' -> { total += maxOf(cur, 1) * 10; cur = 0 }
            '两' -> cur = 2
            '零' -> cur = 0
            else -> cur = "零一二三四五六七八九".indexOf(c).takeIf { it >= 0 } ?: return null
        }
        return total + cur
    }

    /** 一个文件夹里认出来的连续剧 */
    class Folder internal constructor(private val marks: Map<String, Mark>) {
        private val seasons = marks.values.map { it.season }.distinct().size > 1

        operator fun contains(path: String) = path in marks

        /** 接着 [path] 的下一集；是最后一集、或者不是剧集时为 null */
        fun next(path: String): String? {
            val m = marks[path] ?: return null
            return marks.entries.filter { (_, o) -> o.show == m.show && order(o) > order(m) }.minByOrNull { order(it.value) }?.key
        }

        /** 「第 3 集」；文件夹里不止一季时带上第几季 */
        fun label(path: String): String? = marks[path]?.let { if (seasons) say(Say.SEASON_EPISODE, it.season, it.number) else say(Say.EPISODE, it.number) }

        /** 里面有几部剧，每部的各集按先后排好 */
        fun shows(): Map<String, List<String>> = marks.entries.groupBy { it.value.show }.mapValues { (_, g) -> g.sortedBy { order(it.value) }.map { it.key } }

        private fun order(m: Mark) = m.season * 100_000L + m.number
    }

    /** [paths] 是一个文件夹里的视频；不像连续剧返回 null */
    fun of(paths: List<String>): Folder? {
        val all = paths.mapNotNull { p -> mark(Format.stripExt(Format.nameOf(p)))?.let { p to it } }
        // 同一部要有好几集才算；光一个数字的更容易认错（「速度与激情 7、8」是两部电影），要求更多
        val good = all.groupBy { it.second.show }.values.flatMap { g ->
            val clear = g.count { it.second.clear }
            if (clear >= 2) g.filter { it.second.clear }
            else if (g.map { it.second.number }.distinct().size >= 3 && consecutive(g.map { it.second.number }) && !movies(g.first().second.show, g.map { it.first })) g
            else emptyList()
        }
        return if (good.isEmpty()) null else Folder(good.toMap())
    }

    /**
     * 这个文件夹接着看哪一集：没看完的（[unfinished]，路径到最后看的时间）和看完上一集该看的 [next] 里，取最近的。
     * 不是连续剧、还没看过、或者看到最后一集了，返回 null。返回路径和「第 N 集」
     */
    fun resume(paths: List<String>, unfinished: Map<String, Long>, next: app.remoteplayer.data.NextUp?): Pair<String, String>? {
        if (unfinished.isEmpty() && next == null) return null
        val f = of(paths) ?: return null
        val last = unfinished.filterKeys { it in f }.maxByOrNull { it.value }
        val path = if (next != null && next.path in f && next.time >= (last?.value ?: 0)) next.path else last?.key ?: return null
        return f.label(path)?.let { path to it }
    }

    /** 数字大体连着：中间缺的不超过一半 */
    private fun consecutive(n: List<Int>): Boolean = n.distinct().let { d -> d.max() - d.min() + 1 <= d.size * 2 }

    /** 文件名里带年份的多半是电影（某某 1 2001、某某 2 2003） */
    private fun movies(show: String, paths: List<String>) =
        show.isNotEmpty() && paths.count { year.containsMatchIn(Format.nameOf(it)) } * 2 > paths.size
    private val year = Regex("(?<!\\d)(19|20)\\d{2}(?!\\d)")
}
