package app.remoteplayer.i18n

import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource
import java.util.Locale

actual fun tr(text: StringResource, vararg args: Any?): String =
    text.localized(locale()).let { if (args.isEmpty()) it else it.format(Locale.ROOT, *args) }

/**
 * 每种语言的数量写法怎么挑，返回 plurals.xml 里的 quantity。手机由系统挑，这里只管电脑播放器。
 * 不用 PluralsResource.localized：它要带上 14 MB 的 icu4j。加语言时照 Unicode CLDR 的整数规则加一行，漏了 TextsTest 会报
 */
val pluralForms: Map<String, (Int) -> String> = mapOf(
    "zh" to { _ -> "other" },
    "en" to { n -> if (n == 1) "one" else "other" },
)

/** 语言文件编译后，一种写法存成一条，叫「名字.写法」 */
actual fun trn(text: PluralsResource, n: Int, vararg args: Any?): String =
    StringResource(text.resourcesClassLoader, text.bundleName, "${text.key}.${pluralForms.getValue(locale().language)(n)}").localized(locale()).let { if (args.isEmpty()) it else it.format(Locale.ROOT, *args) }

private fun locale() = Locale.forLanguageTag(Lang.tag)
