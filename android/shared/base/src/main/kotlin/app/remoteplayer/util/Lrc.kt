package app.remoteplayer.util

/** 一行歌词。同一时间点的多行（如原文 + 翻译）合并为一行，用换行分隔。 */
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** 返回 positionMs 时应高亮的行号；还没到第一行返回 -1。 */
    fun indexAt(positionMs: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                ans = mid; lo = mid + 1
            } else hi = mid - 1
        }
        return ans
    }

    companion object {
        private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
        private val metaTag = Regex("""^\[[a-zA-Z]+:.*]$""")

        /** 解析标准 LRC：支持一行多个时间标签、[offset:]、毫秒/厘秒/十分秒，以及无时间轴的纯文本歌词。 */
        fun parse(text: String): Lyrics {
            val raw = text.replace("﻿", "").lines()
            val offset = raw.firstNotNullOfOrNull { offsetTag.find(it)?.groupValues?.get(1)?.toLongOrNull() } ?: 0L
            val entries = ArrayList<LyricLine>()
            val plain = ArrayList<String>()
            for (line in raw) {
                val l = line.trim()
                if (l.isEmpty()) continue
                val tags = timeTag.findAll(l).toList()
                if (tags.isEmpty()) {
                    if (!metaTag.matches(l)) plain += l
                    continue
                }
                // 文本是最后一个时间标签之后的内容
                val body = l.substring(tags.last().range.last + 1).trim()
                for (m in tags) {
                    val min = m.groupValues[1].toLong()
                    val sec = m.groupValues[2].toLong()
                    val frac = m.groupValues[3]
                    val ms = when (frac.length) {
                        0 -> 0L
                        1 -> frac.toLong() * 100
                        2 -> frac.toLong() * 10
                        else -> frac.toLong()
                    }
                    // offset 为正表示歌词提前出现
                    val t = (min * 60_000 + sec * 1000 + ms - offset).coerceAtLeast(0)
                    entries += LyricLine(t, body)
                }
            }
            if (entries.isEmpty()) {
                return Lyrics(plain.map { LyricLine(-1, it) }, synced = false)
            }
            entries.sortBy { it.timeMs }
            val merged = ArrayList<LyricLine>(entries.size)
            for (e in entries) {
                val last = merged.lastOrNull()
                if (last != null && last.timeMs == e.timeMs) {
                    merged[merged.size - 1] = when {
                        last.text.isEmpty() -> e
                        e.text.isEmpty() -> last
                        else -> last.copy(text = last.text + "\n" + e.text)
                    }
                } else merged += e
            }
            return Lyrics(merged, synced = true)
        }
    }
}
