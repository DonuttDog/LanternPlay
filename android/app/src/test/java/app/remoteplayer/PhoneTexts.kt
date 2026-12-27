package app.remoteplayer

import app.remoteplayer.i18n.TextSource
import app.remoteplayer.i18n.textSource

/** 单元测试里没有手机资源：按编号查出名字，再从中文语言文件里取。要核对文字的测试在开头调一次 [use] */
object PhoneTexts : TextSource {
    fun use() { ChineseTexts.use(); textSource = this }

    private fun names(kind: String) = Class.forName("app.remoteplayer.i18n.R$$kind").fields.associate { it.getInt(null) to it.name }
    private val strings by lazy { names("string") }
    private val plurals by lazy { names("plurals") }
    override fun text(id: Int) = ChineseTexts.strings.getValue(strings.getValue(id))
    override fun plural(id: Int, n: Int) = ChineseTexts.plurals.getValue(plurals.getValue(id))
}
