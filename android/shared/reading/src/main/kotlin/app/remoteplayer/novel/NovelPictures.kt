package app.remoteplayer.novel

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 正在显示的几页用到的插图。[decode] 把文件内容变成能画的图，不大于给它的宽高就够；只在界面线程用。 */
class NovelPictures<T : Any>(private val reader: NovelReader, private val scope: CoroutineScope, private val decode: (ByteArray, Int, Int) -> T?) {
    private val pictures = mutableStateMapOf<String, T>()
    /** 每张插图正被几页用着；没有页用时就放掉，免得占着内存 */
    private val held = HashMap<String, Int>()

    /** 还没读好时返回 null */
    operator fun get(path: String): T? = pictures[path]

    /** 这一页要显示了、不显示了 */
    fun hold(p: ReaderPage) {
        for (line in p.lines) {
            val path = line.image?.path ?: continue
            held[path] = (held[path] ?: 0) + 1
            if (held[path] != 1) continue
            scope.launch {
                val bytes = reader.imageBytes(path) ?: return@launch
                val picture = withContext(Dispatchers.IO) { decode(bytes, reader.pageWidth, reader.pageHeight) } ?: return@launch
                if (path in held) pictures[path] = picture
            }
        }
    }

    fun release(p: ReaderPage) {
        for (line in p.lines) {
            val path = line.image?.path ?: continue
            val n = (held[path] ?: 1) - 1
            if (n > 0) held[path] = n else { held.remove(path); pictures.remove(path) }
        }
    }
}
