package app.remoteplayer.novel

import app.remoteplayer.text.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNames
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** 一条替换规则：把 [from] 显示成 [to]，[to] 为空就是删掉。[regex] 时 [to] 里可以用 `$1` 引用括号里的内容。 */
@Serializable
data class TextRule(val from: String, val to: String = "", val regex: Boolean = false, val enabled: Boolean = true)

/** 替换后的文字；[origin] 是每个字在原文里的位置，没换过时为 null；[hits] 是换了几处 */
class Replaced(val text: String, val origin: IntArray?, val hits: Int = 0)

/**
 * 显示时替换文字，不动原文件。先一趟换完所有按字面的规则（所以两个名字可以对调；长的优先，一样时前面的优先），
 * 再按顺序跑正则。写错的正则跳过；太慢的跳过并告诉 [onSlow]，之后也不再用它。
 */
class TextReplacer(rules: List<TextRule>, private val timeoutMillis: Long = 3_000, private val onSlow: (TextRule) -> Unit = {}) {
    private val byFirst: Map<Char, List<TextRule>> = rules.filter { it.enabled && !it.regex && it.from.isNotEmpty() }
        .distinctBy { it.from }
        .sortedByDescending { it.from.length }
        .groupBy { it.from[0] }

    @Volatile private var patterns: List<Pair<TextRule, Pattern>> =
        rules.filter { it.enabled && it.regex && TextRules.check(it) == null }.map { it to Pattern.compile(it.from) }

    fun apply(text: String): Replaced = apply(listOf(text)).first()

    /** 有正则时会等到跑完或超时，不要在界面线程调；一次多给几段，比一段一段调快得多。 */
    fun apply(texts: List<String>): List<Replaced> {
        var out = texts.map(::literal)
        for (entry in patterns) {
            val before = out
            try {
                out = runTimed("text-rule", timeoutMillis) { until -> before.map { matched(it, entry.second, entry.first.to, until) } }
            } catch (_: RegexTimeout) {
                patterns = patterns - entry
                onSlow(entry.first)
            }
        }
        return out
    }

    private fun literal(text: String): Replaced {
        if (byFirst.isEmpty()) return Replaced(text, null)
        var out: StringBuilder? = null
        var origin = IntArray(0)
        var i = 0
        var hits = 0
        fun put(c: Char, from: Int) {
            val sb = out!!
            if (sb.length == origin.size) origin = origin.copyOf(origin.size * 2 + 16)
            origin[sb.length] = from
            sb.append(c)
        }
        while (i < text.length) {
            val hit = byFirst[text[i]]?.firstOrNull { text.startsWith(it.from, i) }
            if (hit == null) {
                if (out != null) put(text[i], i)
                i++
                continue
            }
            if (out == null) {
                out = StringBuilder(text.length + 16).append(text, 0, i)
                origin = IntArray(text.length + 16) { it }
            }
            hits++
            hit.to.forEach { put(it, i) }
            i += hit.from.length
        }
        val sb = out ?: return Replaced(text, null)
        val map = origin.copyOf(sb.length + 1)
        map[sb.length] = text.length
        return Replaced(sb.toString(), map, hits)
    }

    private fun matched(source: Replaced, pattern: Pattern, to: String, until: Long): Replaced {
        if (Thread.interrupted() || System.nanoTime() - until > 0) throw RegexTimeout()
        val m = pattern.matcher(Deadline(source.text, until))
        fun originOf(i: Int) = source.origin?.get(i) ?: i
        // StringBuilder 版的 appendReplacement 要安卓 14
        val out = StringBuffer()
        var origin: IntArray? = null
        var last = 0
        var hits = source.hits
        while (m.find()) {
            // 匹配到空的（比如「a*」）不算，否则每个字之间都会插东西
            if (m.end() == m.start()) continue
            hits++
            val from = out.length
            m.appendReplacement(out, to)
            val gap = m.start() - last
            val old = origin ?: IntArray(0)
            origin = IntArray(out.length) { i ->
                when {
                    i < from -> old[i]
                    i < from + gap -> originOf(last + i - from)
                    else -> originOf(m.start())
                }
            }
            last = m.end()
        }
        val head = origin ?: return source
        val from = out.length
        m.appendTail(out)
        return Replaced(out.toString(), IntArray(out.length + 1) { if (it < from) head[it] else originOf(last + it - from) }, hits)
    }
}

/** 规则的检查、导入和导出 */
object TextRules {
    /** 规则能不能用；能用返回 null，否则是给人看的原因 */
    fun check(rule: TextRule): String? {
        if (rule.from.isEmpty()) return say(Say.THE_TEXT_TO_REPLACE_IS_EMPTY)
        if (!rule.regex) return null
        try {
            Pattern.compile(rule.from)
        } catch (e: PatternSyntaxException) {
            return explain(e)
        }
        return try {
            // 加一个空的分支，保证能匹配上，好检查 $1 之类有没有对应的括号
            val m: Matcher = Pattern.compile("(?:${rule.from})|").matcher("")
            m.find()
            m.appendReplacement(StringBuffer(), rule.to)
            null
        } catch (_: RuntimeException) {
            say(Say.THE_REPLACEMENT_IS_WRONG_MUST_BE, "\\$")
        }
    }

    /** 把正则的报错说成中文。电脑和安卓的原文不一样，按里面的关键词认 */
    fun explain(e: PatternSyntaxException): String {
        val d = e.description.orEmpty().lowercase()
        fun has(vararg words: String) = words.any { it in d }
        val why = when {
            has("look-behind", "look behind") -> say(Say.CANT_CONTAIN_OR_OTHER_UNLIMITED_REPEATS)
            has("back-ref", "back ref", "named capturing group <", "non-existent") -> say(Say.IT_REFERS_TO_A_GROUP_THAT_DOESNT_EXIST)
            has("escape", "backslash") -> say(Say.UNKNOWN_SEQUENCE_AFTER_THE_BACKSLASH, "\\")
            has("interval", "repetition", "counted closure") -> say(Say.THE_COUNT_IN_THE_BRACES_IS_WRONG)
            has("character range", "character class", "bracket", "[x-y]") -> say(Say.THE_SQUARE_BRACKETS_DONT_MATCH_OR_WHATS)
            has("parenthes", "group", "')'") -> say(Say.THE_PARENTHESES_DONT_MATCH_OR_WHATS)
            has("dangling") -> say(Say.THERE_IS_NOTHING_TO_REPEAT_BEFORE_OR)
            else -> say(Say.IT_ISNT_WRITTEN_CORRECTLY)
        }
        return if (e.index in 0..e.pattern.length) say(Say.PROBLEM_IN_THE_REGULAR_EXPRESSION_NEAR, minOf(e.index + 1, maxOf(e.pattern.length, 1)), why) else say(Say.PROBLEM_IN_THE_REGULAR_EXPRESSION, why)
    }

    /** 按 [incoming] 更新 [old]：要替换的文字一样的换成新的，其余加在后面 */
    fun merge(old: List<TextRule>, incoming: List<TextRule>): List<TextRule> {
        fun key(r: TextRule) = r.from to r.regex
        val fresh = incoming.associateBy(::key)
        val had = old.mapTo(HashSet(), ::key)
        return old.map { fresh[key(it)] ?: it } + fresh.values.filter { key(it) !in had }
    }

    /** 字段名用 Legado 替换规则的，两边可以互相导入 */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Serializable
    private data class Saved(
        @JsonNames("regex") val pattern: String = "",
        val replacement: String = "",
        val isRegex: Boolean = false,
        @JsonNames("enable") val isEnabled: Boolean = true,
    )

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; prettyPrint = true; encodeDefaults = true }

    fun export(rules: List<TextRule>): String = json.encodeToString(rules.map { Saved(it.from, it.to, it.regex, it.enabled) })

    /**
     * 读导出的文件；也认手写的清单，一行一条：「原文=>改成」，中间也可以用 → 或制表符，正则在行首加「re:」。
     * @throws IllegalArgumentException 一条都认不出来
     */
    fun parse(text: String): List<TextRule> {
        val body = text.trim().removePrefix("\uFEFF")
        val rules = if (body.startsWith("[")) {
            runCatching { json.decodeFromString<List<Saved>>(body) }.getOrDefault(emptyList()).map { TextRule(it.pattern, it.replacement, it.isRegex, it.isEnabled) }
        } else {
            body.lines().mapNotNull { line ->
                val mark = listOf("=>", "→", "\t").firstOrNull { it in line } ?: return@mapNotNull null
                val from = line.substringBefore(mark).trim()
                TextRule(from.removePrefix("re:").trim(), line.substringAfter(mark).trim(), regex = from.startsWith("re:"))
            }
        }.filter { it.from.isNotEmpty() }
        require(rules.isNotEmpty()) { say(Say.NO_REPLACEMENT_RULES_FOUND_IN_THIS_FILE) }
        return merge(emptyList(), rules)
    }
}
