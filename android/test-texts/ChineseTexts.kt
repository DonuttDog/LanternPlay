package app.remoteplayer

import app.remoteplayer.text.Say
import app.remoteplayer.text.SayN
import app.remoteplayer.text.Words
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** 单元测试里直接读中文语言文件。要核对文字的测试在开头调一次 [use]，各模块的测试共用这个文件 */
object ChineseTexts : Words {
    fun use() { Words.current = this }

    private val dir = generateSequence(File("").absoluteFile) { it.parentFile }.map { it.resolve("i18n/src/commonMain/moko-resources/zh") }.first { it.isDirectory }
    private fun load(file: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(dir.resolve(file)).documentElement.childNodes
        .let { l -> (0 until l.length).map { l.item(it) } }.filterIsInstance<Element>().associate { it.getAttribute("name") to it.textContent.trim().replace("\\n", "\n") }
    /** 名字 → 内容。中文的复数只有一种写法 */
    val strings by lazy { load("strings.xml") }
    val plurals by lazy { load("plurals.xml") }

    override val locale: Locale = Locale.SIMPLIFIED_CHINESE
    override fun text(say: Say, args: Array<out Any?>) = fill(strings.getValue(say.name.lowercase()), args)
    override fun plural(say: SayN, n: Int, args: Array<out Any?>) = fill(plurals.getValue(say.name.lowercase()), args)
    private fun fill(text: String, args: Array<out Any?>) = if (args.isEmpty()) text else text.format(Locale.ROOT, *args)
}
