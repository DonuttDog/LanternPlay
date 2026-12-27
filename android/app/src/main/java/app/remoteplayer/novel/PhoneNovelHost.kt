package app.remoteplayer.novel

import android.content.Context
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.Settings
import app.remoteplayer.library.MediaRepo
import app.remoteplayer.data.Root
import app.remoteplayer.storage.External
import app.remoteplayer.util.Errors
import java.io.InputStream

/** 手机上：书从 [app.remoteplayer.library.MediaRepo] 读，设置存在 Settings 里 */
class PhoneNovelHost(private val context: Context, override val novels: NovelStore, private val settings: Settings, private val repo: MediaRepo) : NovelHost {
    override val style get() = settings.novelStyle.state
    override fun setStyle(style: NovelStyle) = settings.novelStyle.set(style)
    override val rules get() = settings.novelRules.state
    override fun setRules(rules: List<TextRule>) = settings.novelRules.set(rules)
    override suspend fun read(root: Root, path: String) = repo.readBook(root, path)

    override fun nameOf(root: Root, path: String) =
        if (External.isExternal(root.key)) External.describe(context, android.net.Uri.parse(path)).name else super.nameOf(root, path)

    override fun type(style: NovelStyle) = PaintType(context, style)
    override fun imageSize(input: InputStream) = measureImage(input)
    override fun explain(e: Exception) = Errors.friendly(e, tr(MR.strings.couldnt_read_this_file_please_try_again))
}
