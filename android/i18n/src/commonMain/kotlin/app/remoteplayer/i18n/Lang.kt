package app.remoteplayer.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource

/** 现在用哪种语言。[tag] 是 BCP 47 写法（zh-CN、en）；界面里读过它的地方，改了会自己重画 */
object Lang {
    const val CHINESE = "zh-CN"
    private const val ENGLISH = "en"
    /** 设置里选「跟随系统」 */
    const val AUTO = "auto"

    /** 有译文的语言和它自己的叫法，设置里照这个列。加语言时加在后面，见 docs/翻译.md */
    val all = listOf(CHINESE to "简体中文", ENGLISH to "English") // 不翻：各语言自己的叫法

    var tag by mutableStateOf(CHINESE)

    /** 词比汉字长的语言：按两三个汉字定的格子要放宽。中文保持原样 */
    val wide: Boolean get() = tag != CHINESE

    /** 设置里的选项：跟随系统，加上每种语言 */
    val choices: List<String> get() = listOf(AUTO) + all.map { it.first }
    fun title(choice: String): String = all.firstOrNull { it.first == choice }?.second ?: tr(MR.strings.follow_system)

    /** 选了 [choice]、系统语言是 [system] 时用哪种；系统语言没有译文的用英文 */
    fun resolve(choice: String, system: String): String =
        if (all.any { it.first == choice }) choice else match(system) ?: ENGLISH

    /** 有译文的语言里和 [tag] 最接近的：先要一模一样，再要同一种语言 */
    fun match(tag: String): String? {
        fun lang(t: String) = t.substringBefore('-').lowercase()
        return (all.firstOrNull { it.first.equals(tag, true) } ?: all.firstOrNull { lang(it.first) == lang(tag) })?.first
    }
}

/**
 * 取一句界面文字，填进 [args]。每次用的时候再取，不要存进常量或 remember，不然换语言后还是旧的。
 * 在哪都能调，不限于画界面的函数。
 */
expect fun tr(text: StringResource, vararg args: Any?): String

/** 和数量有关的文字：英文的 1 个和多个写法不同。[n] 只用来选写法，要显示的数也得放进 [args] */
expect fun trn(text: PluralsResource, n: Int, vararg args: Any?): String

/** 把几项连成一句里的列举：中文用「、」，英文用逗号 */
fun List<String>.joined(): String = if (isEmpty()) "" else reduce { a, b -> tr(MR.strings.list_two, a, b) }

/** 几句话接成一段，空的跳过：英文句子之间要空格，中文不用 */
fun sentences(vararg parts: String?): String = parts.filterNotNull().ifEmpty { listOf("") }.reduce { a, b -> tr(MR.strings.sentence_two, a, b) }
