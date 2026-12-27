import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.MediaType
import app.remoteplayer.i18n.*
import app.remoteplayer.text.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** 界面文字：各语言对得上，代码里不再写死中文 */
class TextsTest {
    private val dir = File("../i18n/src/commonMain/moko-resources")
    private val langs = dir.listFiles()!!.filter { it.isDirectory }.associate { it.name to read(it) }
    private val english = langs.getValue("base")

    /** 一种语言的全部文字：名字（复数的后面带 #one 这类）→ 内容 */
    private fun read(lang: File): Map<String, String> {
        val out = linkedMapOf<String, String>()
        fun put(k: String, v: String) { assertTrue("${lang.name} 里 $k 写了两遍", out.put(k, v) == null) }
        for (f in lang.listFiles()!!.filter { it.extension == "xml" }) {
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
            for (e in root.children()) {
                val name = e.getAttribute("name")
                if (e.tagName == "plurals") e.children().forEach { put("$name#${it.getAttribute("quantity")}", it.textContent) } else put(name, e.textContent)
            }
        }
        return out
    }
    private fun Element.children() = (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()
    private fun args(s: String) = Regex("""%(\d)\${'$'}s""").findAll(s).map { it.groupValues[1] }.toSet()

    @After fun back() { Lang.tag = Lang.CHINESE }

    /** 中文、英文要齐。别的语言可以缺（缺的显示英文），但不能多 */
    @Test fun sameNames() {
        fun names(m: Map<String, String>) = m.keys.map { it.substringBefore('#') }.toSet()
        assertEquals(names(english), names(langs.getValue("zh")))
        for ((lang, m) in langs) assertEquals("$lang 里多出来的", emptySet<String>(), names(m) - names(english))
    }

    @Test fun placeholdersMatch() {
        for ((lang, m) in langs) for ((k, v) in m) {
            val base = english[k] ?: english.getValue(k.substringBefore('#') + "#other")
            // 英文的单数可以不写数字（One song），其余的要一样多
            if (!k.endsWith("#one")) assertEquals("$lang $k", args(base), args(v))
            val rest = v.replace(Regex("""%\d\${'$'}s"""), "")
            if (args(base).isNotEmpty()) assertTrue("$lang $k 里的百分号要写成 %%：$v", '%' !in rest.replace("%%", "")) else assertTrue("$lang $k 没有变量，百分号写一个就行：$v", "%%" !in v)
        }
    }

    /** 安卓会去掉首尾空格、把连着的空格并成一个。要拼的句子写成一整句带变量的，别靠空格拼 */
    @Test fun noOuterSpaces() {
        for ((lang, m) in langs) for ((k, v) in m) assertTrue("$lang $k：「$v」", v.isNotBlank() && v == v.trim() && "  " !in v)
    }

    /** 安卓把这几个当特殊写法，会丢字。引号用 “”，反斜杠用变量传进来 */
    @Test fun noAndroidSpecials() {
        for ((lang, m) in langs) for ((k, v) in m) assertTrue("$lang $k：「$v」", '"' !in v && '\\' !in v.replace("\\n", "") && v[0] !in "@?")
    }

    @Test fun englishHasNoChinese() = english.forEach { (k, v) -> assertTrue("$k：$v", !cjk.containsMatchIn(v)) }

    /** 电脑系统是中文时选英文，要真的出英文，不能退回系统语言 */
    @Test fun picksLanguage() {
        val system = Locale.getDefault()
        try {
            for (default in listOf(Locale.SIMPLIFIED_CHINESE, Locale.US)) {
                Locale.setDefault(default)
                fun about(tag: String): String { Lang.tag = tag; return tr(MR.strings.about) }
                assertEquals(listOf("关于", "About", "About"), listOf("zh-CN", "en", "fr").map(::about))
            }
        } finally { Locale.setDefault(system) }
        Lang.tag = "en"
        assertEquals("1 file · 2 MB", trn(MR.plurals.files, 1, 1, "2 MB"))
        assertEquals("3 files · 2 MB", trn(MR.plurals.files, 3, 3, "2 MB"))
        assertEquals("a, b, c", listOf("a", "b", "c").joined())
        Lang.tag = Lang.CHINESE
        assertEquals("1 个文件 · 2 MB", trn(MR.plurals.files, 1, 1, "2 MB"))
        assertEquals("a、b", listOf("a", "b").joined())
    }

    /**
     * 界面代码里不写死中文。日志不算；要存盘的标记这类不能翻的，在那一行末尾注释「不翻：原因」。
     */
    @Test fun noChineseInCode() {
        val root = File("..")
        val found = listOf("app/src/main", "desktop/src/main", "shared-ui", "shared").flatMap { root.resolve(it).walkTopDown().filter { f -> f.extension == "kt" && "/src/test/" !in f.invariantSeparatorsPath && "/build/" !in f.invariantSeparatorsPath } }
            .filter { it.name !in rules }
            .mapNotNull { f -> hard(f.readText()).firstOrNull()?.let { f.relativeTo(root).invariantSeparatorsPath to it } }.toMap()
        assertEquals("这几行的中文要放进 i18n", emptyMap<String, String>(), found)
    }

    /** 里面的中文是认书名、章节、集数、标点用的规则，或要存盘的标记，不是给人看的 */
    private val rules = setOf(
        "MediaFiles.kt", "Format.kt", "Reader.kt", "Series.kt", "RandomPick.kt", "PlayQueue.kt", "Records.kt",
        "TocRules.kt", "RuleMaker.kt", "HardWrap.kt", "SpeechText.kt", "ChineseLineBreaker.kt", "NovelText.kt", "PageLayout.kt", "EpubReader.kt", "DocxReader.kt",
    )

    private fun hard(text: String): List<String> {
        // 先把注释换成空的，字符串里的 // 不算注释
        val skip = Regex(""""(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])'|/\*[\s\S]*?\*/|//.*""")
        val code = skip.replace(text) { m -> if (m.value[0] != '/') m.value else if ("不翻：" in m.value) "\u0000" else "\n".repeat(m.value.count { it == '\n' }) }
        return code.lines().filter { cjk.containsMatchIn(it) && '\u0000' !in it && !Regex("""\bLog\.[a-z]+\(""").containsMatchIn(it) }.map { it.trim() }
    }

    /** 共用代码的代号和语言文件里的名字一样，单元测试才能按代号找到文字 */
    @Test fun wordsMatch() {
        val text = File("../shared-ui/app/remoteplayer/text/AppWords.kt").readText()
        val pairs = Regex("""SayN?\.(\w+) -> MR\.\w+\.(\w+)""").findAll(text).map { it.groupValues[1].lowercase() to it.groupValues[2] }.toList()
        assertTrue(pairs.size > 200)
        assertEquals(emptyList<Any>(), pairs.filter { (say, name) -> say != name })
    }

    /** 共用代码的话也跟着换语言，日期按那种语言写 */
    @Test fun sharedCodeFollows() {
        Words.current = AppWords
        fun note(tag: String, days: Long): String {
            Lang.tag = tag
            val now = java.time.Instant.parse("2026-03-20T04:00:00Z")
            return Fresh.note(FreshGroup("剧", "剧", folder = true, videos = 2, episodes = true, first = "a", added = now.toEpochMilli() - days * 86_400_000), now.toEpochMilli(), java.time.ZoneId.of("UTC"))
        }
        assertEquals(listOf("今天 · 2 集", "周二 · 2 集", "3 月 1 日 · 2 集"), listOf(0L, 3, 19).map { note("zh-CN", it) })
        assertEquals(listOf("Today · 2 episodes", "Tue · 2 episodes", "Mar 1 · 2 episodes"), listOf(0L, 3, 19).map { note("en", it) })
        assertEquals("Unknown sequence after the backslash \\", say(Say.UNKNOWN_SEQUENCE_AFTER_THE_BACKSLASH, "\\"))
    }

    /** 新装的跟随系统：是中文就用中文，不是就用英文；自己选过的照选的 */
    @Test fun resolvesLanguage() {
        for ((system, want) in mapOf("zh-CN" to "zh-CN", "zh-Hant-TW" to "zh-CN", "en-GB" to "en", "fr-FR" to "en", "und" to "en")) {
            assertEquals(system, want, Lang.resolve(Lang.AUTO, system))
        }
        assertEquals("zh-CN", Lang.resolve("zh-CN", "en-US"))
        assertEquals("en", Lang.resolve("en", "zh-CN"))
        assertEquals("去掉了的语言按系统的", "zh-CN", Lang.resolve("xx", "zh-CN"))
    }

    /** 能选的语言，每一处都要有译文 */
    @Test fun everyLanguageEverywhere() {
        val tags = Lang.all.map { it.first }
        val res = File("../app/src/main/res")
        assertEquals(tags, Regex("android:name=\"([^\"]+)\"").findAll(res.resolve("xml/locales_config.xml").readText()).map { it.groupValues[1] }.toList())
        for (tag in tags - "en") {
            val lang = tag.substringBefore('-')
            for (f in listOf(dir.resolve("$lang/strings.xml"), dir.resolve("$lang/plurals.xml"), res.resolve("values-$lang/strings.xml"),
                File("../../server/internal/texts/locales/$lang.json"), File("../../installer/$lang.isl"))) assertTrue("$tag 没有 $f", f.isFile)
        }
        fun names(f: String) = Regex("name=\"(\\w+)\"").findAll(res.resolve(f).readText()).map { it.groupValues[1] }.toSet()
        for (tag in tags - "en") assertEquals(names("values/strings.xml"), names("values-${tag.substringBefore('-')}/strings.xml"))
    }

    /** 安装程序的两种语言条目、参数一致，用到的都有 */
    @Test fun installerTexts() {
        val root = File("../../installer")
        fun read(lang: String) = root.resolve("$lang.isl").readLines().dropWhile { it != "[CustomMessages]" }.drop(1)
            .filter { "=" in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val en = read("en")
        val zh = read("zh")
        assertEquals(en.keys, zh.keys)
        for ((k, v) in en) {
            fun args(s: String) = Regex("%\\d").findAll(s).map { it.value }.toSet()
            assertEquals(k, args(v), args(zh.getValue(k)))
            assertTrue(k, !cjk.containsMatchIn(v) && v.isNotBlank())
        }
        val used = Regex("\\{cm:(\\w+)}|CustomMessage\\('(\\w+)'\\)").findAll(root.resolve("RemotePlayer.iss").readText())
            .map { it.groupValues[1] + it.groupValues[2] }.toSet()
        assertEquals(used, en.keys)
    }

    @Test fun seesChinese() {
        assertEquals(listOf("""val a = "中"""", """b("http://x", "文")"""), hard("""
            val a = "中" // 说明
            /* 注
               释 */
            Log.i("日志")
            b("http://x", "文")
            const val M = "标记" // 不翻：存盘用
        """))
    }

    private companion object { val cjk = Regex("[\u3000-\u303f\u3400-\u9fff\uff00-\uffef]") }
}
