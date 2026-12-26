package app.remoteplayer.desktop.novel

import app.remoteplayer.data.Root
import app.remoteplayer.desktop.net.ApiException
import app.remoteplayer.desktop.net.LocalApi
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.novel.NovelHost
import app.remoteplayer.novel.NovelStyle
import app.remoteplayer.novel.TextRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/** 电脑上：书就在这台电脑的磁盘上，直接读；设置存在 desktop.json 里。[scope] 跟着一本书 */
class DeskNovelHost(private val api: LocalApi, private val store: DesktopStore, private val density: Float, scope: CoroutineScope) : NovelHost {
    override val novels get() = store.novels
    override val style: StateFlow<NovelStyle> = store.data.map { it.novelStyle }.stateIn(scope, SharingStarted.Eagerly, store.data.value.novelStyle)
    override fun setStyle(style: NovelStyle) = store.update { it.copy(novelStyle = style) }
    override val rules: StateFlow<List<TextRule>> = store.data.map { it.novelRules }.stateIn(scope, SharingStarted.Eagerly, store.data.value.novelRules)
    override fun setRules(rules: List<TextRule>) = store.update { it.copy(novelRules = rules) }

    override suspend fun read(root: Root, path: String): ByteArray {
        val abs = api.localPath(root, path)
        return withContext(Dispatchers.IO) {
            val f = File(abs)
            if (f.length() > MAX_BOOK) throw IOException("文件太大，打不开")
            f.readBytes()
        }
    }

    override fun type(style: NovelStyle) = SkiaType(style, density)
    override fun imageSize(input: InputStream) = measureImage(input)

    override fun explain(e: Exception) = when {
        e is ApiException && e.code == 404 || e is java.nio.file.NoSuchFileException || e is java.io.FileNotFoundException -> "没有找到这个文件，可能已经删除或移走"
        e is java.net.ConnectException || e is java.net.SocketTimeoutException -> "连不上本机的留灯服务"
        else -> e.message ?: "没有读到这个文件，请再试一次"
    }

    private companion object { const val MAX_BOOK = 64L * 1024 * 1024 }
}
