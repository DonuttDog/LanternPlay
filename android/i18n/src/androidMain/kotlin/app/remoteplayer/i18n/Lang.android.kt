package app.remoteplayer.i18n

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource
import java.util.Locale

/** 文字从哪来：正常是手机资源；单元测试里没有手机资源，换成直接读语言文件的 */
interface TextSource {
    fun text(id: Int): String
    fun plural(id: Int, n: Int): String
}

private class FromResources(private val app: Context) : TextSource {
    @Volatile private var last: Pair<String, Resources>? = null

    /** 按 App 自己选的语言取，不看手机是什么语言 */
    private fun resources(): Resources {
        val tag = Lang.tag
        last?.let { if (it.first == tag) return it.second }
        val config = Configuration(app.resources.configuration).apply { setLocales(LocaleList(Locale.forLanguageTag(tag))) }
        return app.createConfigurationContext(config).resources.also { last = tag to it }
    }
    override fun text(id: Int) = resources().getString(id)
    override fun plural(id: Int, n: Int) = resources().getQuantityText(id, n).toString()
}

/** 没接上时（不关心文字的单元测试）直接写编号 */
var textSource: TextSource = object : TextSource {
    override fun text(id: Int) = "#$id"
    override fun plural(id: Int, n: Int) = "#$id"
}

/** App 一启动就调，之后才能用 [tr] */
fun startTexts(app: Context) { textSource = FromResources(app.applicationContext ?: app) }

actual fun tr(text: StringResource, vararg args: Any?): String =
    textSource.text(text.resourceId).let { if (args.isEmpty()) it else it.format(Locale.ROOT, *args) }

actual fun trn(text: PluralsResource, n: Int, vararg args: Any?): String =
    textSource.plural(text.resourceId, n).let { if (args.isEmpty()) it else it.format(Locale.ROOT, *args) }
