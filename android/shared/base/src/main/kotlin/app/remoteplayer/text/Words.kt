package app.remoteplayer.text

import java.util.Locale

/**
 * 共用代码要说的话。这里只有代号：文字在 android/i18n，由两端启动时接上（shared-ui 里的 AppWords），
 * 为什么不能直接取见 android/i18n/build.gradle.kts。代号就是语言文件里的名字换成大写。
 */
interface Words {
    val locale: Locale
    fun text(say: Say, args: Array<out Any?>): String
    fun plural(say: SayN, n: Int, args: Array<out Any?>): String

    companion object {
        /** 没接上时（不关心文字的单元测试）直接写代号 */
        @Volatile var current: Words = object : Words {
            override val locale: Locale = Locale.ROOT
            override fun text(say: Say, args: Array<out Any?>) = "$say${args.toList()}"
            override fun plural(say: SayN, n: Int, args: Array<out Any?>) = "$say${args.toList()}"
        }
    }
}

/** 取一句话，填进 [args]。用的时候再取，不要存起来，换了语言才跟着变 */
fun say(what: Say, vararg args: Any?): String = Words.current.text(what, args)

/** 和数量有关的话；[n] 只用来选单数还是复数，要显示的也得放进 [args] */
fun sayN(what: SayN, n: Int, vararg args: Any?): String = Words.current.plural(what, n, args)

/** 写日期、星期用的语言 */
fun wordsLocale(): Locale = Words.current.locale
