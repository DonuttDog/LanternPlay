package app.remoteplayer.storage

import android.content.Context
import android.net.Uri
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.util.MediaExts

/** 不经过媒体库直接打开的文件 */
object External {
    /** 从别的 App「打开方式」进来的单个文件：路径就是它的 content:// 地址，不留记录 */
    val root get() = Root(Root.LOCAL_PREFIX + "external", tr(MR.strings.external_files))
    fun isExternal(key: String) = key == root.key

    /** 读取 content:// 的文件名和大小；类型以打开它的 App 说的 [mime] 为准，没说就看扩展名 */
    fun describe(context: Context, uri: Uri, mime: String? = null): FileEntry {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: tr(MR.strings.unnamed)
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        val type = when (mime?.substringBefore('/')) {
            "video" -> MediaType.VIDEO
            "audio" -> MediaType.AUDIO
            "image" -> MediaType.IMAGE
            "text" -> MediaType.BOOK
            "application" -> if ("epub" in mime || "wordprocessingml" in mime) MediaType.BOOK else MediaExts.typeOf(name) ?: MediaType.VIDEO
            else -> MediaExts.typeOf(name) ?: MediaType.VIDEO
        }
        return FileEntry(name, uri.toString(), size, 0, type = type)
    }
}
