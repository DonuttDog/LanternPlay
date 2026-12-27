package app.remoteplayer.i18n

import dev.icerock.moko.resources.PluralsResource
import dev.icerock.moko.resources.StringResource
import java.util.Locale

actual fun tr(text: StringResource, vararg args: Any?): String =
    text.localized(locale()).let { if (args.isEmpty()) it else it.format(Locale.ROOT, *args) }

actual fun trn(text: PluralsResource, n: Int, vararg args: Any?): String =
    text.localized(locale(), n).let { if (args.isEmpty()) it else it.format(Locale.ROOT, *args) }

private fun locale() = Locale.forLanguageTag(Lang.tag)
