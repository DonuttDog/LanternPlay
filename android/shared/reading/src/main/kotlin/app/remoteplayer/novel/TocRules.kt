package app.remoteplayer.novel

import app.remoteplayer.text.*
import app.remoteplayer.util.Said
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.regex.PatternSyntaxException

/** 章节规则。默认规则来自 Legado with MD3 的 txtTocRule.json（提交 b63553c，GPL-3.0）。 */
@Serializable
data class TocRule(val id: Int, val name: String, val rule: String, val enable: Boolean = true) {
    /** 显示的名字；[name] 是上游写的 */
    val title: String get() = titles.getOrNull(id)?.let { say(it) } ?: name
}

data class Chapter(val paragraph: Int, val title: String)

class RegexTimeout : RuntimeException(say(Say.THE_RULE_IS_TOO_COMPLEX_AND_TIMED_OUT)), Said

/** 自带规则的名字，按 toc-rules.json 的顺序。那个文件照搬上游，里面的名字只有中文 */
private val titles = listOf(
    Say.TABLE_OF_CONTENTS_LEADING_SPACES,
    Say.TABLE_OF_CONTENTS,
    Say.TABLE_OF_CONTENTS_WITH_SYNOPSIS,
    Say.TABLE_OF_CONTENTS_CLASSICS_AND_LIGHT,
    Say.NUMBERS_ONLY,
    Say.CHINESE_NUMERALS_ONLY,
    Say.MIXED_NUMBERS_ONLY,
    Say.NUMBER_OPTIONAL_SEPARATOR_TITLE,
    Say.CHINESE_NUMERAL_SEPARATOR_TITLE,
    Say.MIXED_NUMBER_SEPARATOR_TITLE,
    Say.MAIN_TEXT_HEADING_THEN_TITLE_OR_NUMBER,
    Say.CHAPTER_SECTION_PART_EPISODE_NUMBER,
    Say.CHAPTER_WITHOUT_SYNOPSIS,
    Say.SYMBOL_NUMBER_TITLE,
    Say.TITLE_IN_PAIRED_SYMBOLS,
    Say.TITLE_AFTER_A_SYMBOL,
    Say.CHAPTER_OR_VOLUME_MARK_NUMBER_TITLE,
    Say.TITLE_WITH_NO_INDENT,
    Say.CHINESE_TITLE_WITH_NO_INDENT,
    Say.REPEATED_TITLE_KEEP_FIRST,
    Say.REPEATED_TITLE_KEEP_LAST,
    Say.BOOK_TITLE_NUMBER_IN_BRACKETS,
    Say.BOOK_TITLE_NUMBER,
    Say.TITLE_BETWEEN_SPECIAL_CHARACTERS,
    Say.SPLIT_BY_LENGTH,
    Say.GENERAL_RULE,
)

object TocRules {
    /** 比上游多启用一条带「回、话」的；`\d` 换成了包含全角数字的写法，电脑和安卓的正则对它解释不同。 */
    val defaults: List<TocRule> by lazy {
        val text = TocRules::class.java.getResourceAsStream("/novel/toc-rules.json")!!.use { it.readBytes().decodeToString() }
        Json.decodeFromString<List<TocRule>>(text)
    }

    /** 两处匹配至少隔这么多字节才各算一章（约三百个汉字）。上游是 1000 字，短章节的书会数少。 */
    internal const val MIN_GAP = 600
    /** 比这更长的行不可能是标题，不拿去匹配：快得多，写坏的规则也不容易卡住。 */
    private const val MAX_TITLE = 200
    private const val BLOCK_CHARS = 200_000
    private const val BATCH = 200

    /** 自动得出的章节；[rule] 为 null 时是书自带的目录，或者没认出来 */
    class Auto(val rule: TocRule?, val chapters: List<Chapter>)

    /**
     * 有自带的目录就用它，没有才用规则认。
     * 有的 EPUB 目录里只有书名和版权页，一「章」长得离谱，这时用规则找得到多得多的章节就听规则的。
     */
    fun auto(book: Book): Auto {
        val own = book.contents
        if (own.isNotEmpty() && book.byteCount / own.size <= LONG_CHAPTER) return Auto(null, own)
        val rule = pick(book)
        val found = rule?.let { runCatching { chapters(book, it.rule) }.getOrNull() }.orEmpty()
        return if (own.isEmpty() || found.size > own.size * 2) Auto(rule, found) else Auto(null, own)
    }

    /** 平均每章超过这么多字节（约五万字）就不像真的目录 */
    private const val LONG_CHAPTER = 100_000

    /** 自动选规则：开头一段文字里认出章节最多的，一样多时取靠前的；少于两章算没认出。 */
    fun pick(book: Book, rules: List<TocRule> = defaults, minGap: Int = MIN_GAP): TocRule? {
        val sample = blocks(book).take(1).toList()
        var best: TocRule? = null
        var most = 1
        for (rule in rules) {
            if (!rule.enable) continue
            val found = try {
                find(sample.asSequence(), compile(rule.rule), 2000)
            } catch (_: PatternSyntaxException) {
                continue
            } catch (_: RegexTimeout) {
                continue
            }
            var count = 0
            var last = -1
            for (chapter in found) if (last < 0 || book.byteLength(last, chapter.paragraph) > minGap) {
                count++
                last = chapter.paragraph
            }
            if (count > most) {
                most = count
                best = rule
            }
        }
        return best
    }

    /** @throws PatternSyntaxException 规则写错 @throws RegexTimeout 规则太慢 */
    fun chapters(book: Book, rule: String, timeoutMillis: Long = 10_000): List<Chapter> =
        find(blocks(book), compile(rule), timeoutMillis)

    private fun find(blocks: Sequence<Block>, regex: Regex, timeoutMillis: Long): List<Chapter> =
        runTimed("toc-rule", timeoutMillis) { collect(blocks, regex, it) }

    private fun collect(blocks: Sequence<Block>, regex: Regex, until: Long): List<Chapter> {
        val out = mutableListOf<Chapter>()
        val seen = mutableMapOf<String, Int>()
        for (block in blocks) {
            if (Thread.interrupted() || System.nanoTime() - until > 0) throw RegexTimeout()
            for (match in regex.findAll(Deadline(block.text, until))) {
                val title = match.value.trim { it.isWhitespace() || Character.isSpaceChar(it) }
                if (title.isEmpty() || isSentence(title)) continue
                // 从标题的第一个可见字算段落，规则可能把前面的换行也匹配进来
                val at = match.range.first + match.value.indexOf(title)
                val paragraph = block.paragraphAt(at)
                if (out.lastOrNull()?.paragraph == paragraph) continue
                numbered.find(title)?.let {
                    val (number, unit, next) = it.destructured
                    // 新的一卷里章号可以从头再来
                    if (unit in volumes) seen.keys.removeAll { key -> !key.endsWith(unit) }
                    val before = seen[number + unit]
                    // 「第四回中既将……」折行后落在行首，或者标题连写了两遍
                    if (before != null && (next.isEmpty() && title.length > it.value.length || paragraph - before <= 5)) continue
                    seen[number + unit] = paragraph
                }
                out += Chapter(paragraph, title.lineSequence().first().trim())
            }
        }
        return out
    }

    fun compile(rule: String) = Regex(rule, RegexOption.MULTILINE)

    /** 「第三章里他提到过，」这种正文里的话：章字后面直接接着写，又以句中或句末标点收尾。 */
    private fun isSentence(title: String): Boolean = sentence.containsMatchIn(title)

    private val sentence = Regex("^\\s*第[^章节回话卷集部篇]{1,12}[章节回话卷集部篇][^\\s　:：、.．·\\-—].*[，。；、,;]\\s*$")

    /** 章号、单位，以及单位后面的分隔符（直接接着写字时为空）。 */
    private val numbered = Regex("^第\\s*([^章节回话卷集部篇\\s]{1,12})\\s*([章节回话卷集部篇])([\\s　:：、.．·\\-—]?)")
    private val volumes = setOf("卷", "集", "部", "篇")

    private class Block(val text: String, val first: Int, val offsets: IntArray, val count: Int) {
        fun paragraphAt(offset: Int): Int {
            val at = offsets.binarySearch(offset, 0, count)
            return first + if (at >= 0) at else -at - 2
        }
    }

    /** 整段整段地拼，不会从标题中间切开。每块前面垫一个换行，给规则里的向前查看用。 */
    private fun blocks(book: Book): Sequence<Block> = sequence {
        var index = 0
        while (index < book.size) {
            val first = index
            val text = StringBuilder("\n")
            var offsets = IntArray(1024)
            var batch = emptyList<String>()
            var batchAt = index
            while (index < book.size && (index == first || text.length < BLOCK_CHARS)) {
                val n = index - first
                if (n == offsets.size) offsets = offsets.copyOf(n * 2)
                offsets[n] = text.length
                if (index >= batchAt + batch.size) {
                    // 短行多的书成批取；段落长的书大多不用取
                    val until = minOf(index + BATCH, book.size)
                    batchAt = index
                    batch = if (book.byteLength(index, until) <= (until - index) * MAX_TITLE) book.lines(index, until) else emptyList()
                }
                if (book.byteLength(index, index + 1) <= MAX_TITLE * 4)
                    (batch.getOrNull(index - batchAt) ?: book[index]).let { if (it.length <= MAX_TITLE) text.append(it) }
                text.append('\n')
                index++
            }
            yield(Block(text.toString(), first, offsets, index - first))
        }
    }
}

/**
 * 跑用户写的正则，最多等 [timeoutMillis]。
 * 安卓的正则在系统底层跑，拿到的是整段文字的副本，不会再来取字符，所以上游那种「取字符时看时间」在手机上不起作用。
 * 这里放到单独的线程里跑，到时间就不等了；那个线程在手机上停不下来，不会拖住界面，但会一直占着处理器，记在 [StuckRegex] 里。
 */
object StuckRegex {
    private val threads = java.util.concurrent.ConcurrentHashMap.newKeySet<Thread>()
    internal fun add(t: Thread) { threads += t }

    /** 有没有超时了还在算的 */
    fun any(): Boolean { threads.removeAll { !it.isAlive }; return threads.isNotEmpty() }
}

/** 见 [StuckRegex]；超时抛 [RegexTimeout] */
internal fun <T> runTimed(name: String, timeoutMillis: Long, block: (until: Long) -> T): T {
    val until = System.nanoTime() + timeoutMillis * 1_000_000
    val task = java.util.concurrent.FutureTask { block(until) }
    val thread = Thread(task, name).apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    return try {
        task.get(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
    } catch (_: java.util.concurrent.TimeoutException) {
        StuckRegex.add(thread)
        throw RegexTimeout()
    } catch (e: java.util.concurrent.ExecutionException) {
        throw e.cause ?: e
    } finally {
        task.cancel(true)
    }
}

/** 在电脑上，正则取字符时检查时间，超时的线程能真正停下来。做法取自 Legado 的 RegexDeadlineSequence。 */
internal class Deadline(private val source: CharSequence, private val until: Long) : CharSequence {
    private var reads = 0
    override val length get() = source.length
    override fun get(index: Int): Char {
        if (++reads and 0xFF == 0 && System.nanoTime() - until > 0) throw RegexTimeout()
        return source[index]
    }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = source.subSequence(startIndex, endIndex)
    override fun toString() = source.toString()
}
