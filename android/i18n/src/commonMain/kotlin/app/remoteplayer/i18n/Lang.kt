package app.remoteplayer.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource

/** 现在用哪种语言。[tag] 是 BCP 47 写法（zh-CN、en）；界面里读过它的地方，改了会自己重画 */
object Lang {
    const val CHINESE = "zh-CN"

    var tag by mutableStateOf(CHINESE)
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
