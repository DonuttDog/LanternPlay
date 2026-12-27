package app.remoteplayer.library

import app.remoteplayer.i18n.*
import app.remoteplayer.storage.Settings
import app.remoteplayer.storage.CacheDirs
import android.content.Context
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Folders
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.ShuffledFiles
import app.remoteplayer.data.SortOrder
import app.remoteplayer.data.only
import app.remoteplayer.net.Api
import app.remoteplayer.net.ApiException
import app.remoteplayer.net.Route
import app.remoteplayer.net.SmallImages
import app.remoteplayer.library.LocalLibraries
import app.remoteplayer.util.LrcEdit
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.RandomPick
import app.remoteplayer.util.RandomPlay
import app.remoteplayer.util.SubShift
import app.remoteplayer.util.TextDecode
import app.remoteplayer.video.StoryboardInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.remoteplayer.download.Downloads
import java.io.File

/**
 * 手机本机视频的缩略图请求，由 [app.remoteplayer.library.LocalThumbFetcher] 截取画面。
 * [private] 的存进锁上时会删掉的私密缓存（见 CacheDirs.PRIVATE_LOCAL）；[atSec] 给了就截第几秒的大图
 */
data class LocalThumb(val uri: String, val private: Boolean = false, val atSec: Long? = null)

/**
 * 统一的媒体访问：电脑上的库走 [Api]，手机本机文件夹走 [LocalLibraries]。
 * 电脑上的文件下载到手机后（[Downloads]）一律读手机上的副本；连不上电脑时列表和搜索只显示已下载的。
 * 页面和播放器只认 [Root] + 相对路径，不关心文件在哪里。
 */
class MediaRepo(
    private val context: Context, val api: Api, val local: LocalLibraries, val downloads: Downloads, private val settings: Settings,
    /** 是不是私密库：私密库生成的缩略图、字幕副本放进锁上时会删掉的目录 */
    val isPrivate: (Root) -> Boolean,
    sortOf: (Root) -> SortOrder,
    /** 这个库要不要列出小说 */
    private val showsBooks: (Root) -> Boolean,
) {

    /** 生成文件的缓存目录：私密库的放在 cache/private-local 下，锁上时整个删掉 */
    private fun genDir(root: Root, name: String): File =
        (if (isPrivate(root)) File(context.cacheDir, CacheDirs.PRIVATE_LOCAL).resolve(name) else File(context.cacheDir, name)).apply { mkdirs() }

    private val folders = Folders(sortOf, showsBooks) { root, path ->
        if (root.isLocal) local.list(root, path)
        else try { api.list(root, path) } catch (e: java.io.IOException) {
            // 连不上电脑（或者电脑上已经不共享这个库了）：显示已下载的
            downloads.listing(root, path) ?: throw e
        }
    }

    /** 列出文件夹，照用户给这个库选的排序 */
    suspend fun list(root: Root, path: String): Listing = folders.list(root, path)

    /** 只列下载到手机上的，不连电脑；这里没有下载完的返回 null */
    suspend fun listDownloaded(root: Root, path: String, byName: Boolean = false): Listing? = withContext(Dispatchers.Default) { downloads.listing(root, path) }?.let { folders.arrange(root, it.copy(offline = false), byName) }

    /** 「连同子文件夹」随机从哪里取：电脑上的库问电脑；手机上的库、离线时、只列已下载时（[saved]）从手上的文件清单整理 */
    fun below(root: Root, path: String, saved: Boolean) = object : RandomPlay.Source {
        /** 手上的文件清单 */
        private suspend fun mine(): List<FileEntry> = if (root.isLocal) local.under(root, path) else withContext(Dispatchers.Default) { downloads.under(root, path) }

        /** 问电脑；连不上时改用下载好的，一个都没有就照样报错 */
        private suspend fun <T> ask(remote: suspend () -> T, fromMine: (List<FileEntry>) -> T): T {
            if (saved || root.isLocal) return fromMine(mine())
            return try { remote() } catch (e: java.io.IOException) { fromMine(mine().ifEmpty { throw e }) }
        }

        override suspend fun under(type: MediaType) = ask({ api.under(root, path, type).folders }) { RandomPick.folders(it, type) }
        override suspend fun shuffled(type: MediaType) = ask({ api.shuffled(root, path, type) }) { xs -> xs.only(type).let { ShuffledFiles(it.size, RandomPick.shuffle(it)) } }
        override suspend fun files(folder: String) = (if (saved) listDownloaded(root, folder, byName = true) else folders.byName(root, folder))?.items.orEmpty()
    }

    suspend fun search(root: Root, q: String, under: String): SearchResult =
        searchAll(root, q, under).let { r -> if (showsBooks(root)) r else r.copy(items = r.items.filterNot { it.isBook }) }

    private suspend fun searchAll(root: Root, q: String, under: String): SearchResult {
        if (root.isLocal) return local.search(root, q, under)
        return try {
            api.search(root, q, under)
        } catch (e: java.io.IOException) {
            if (downloads.hasAny(root)) downloads.search(root, q, under) else throw e
        }
    }

    /** 整本小说。电脑上的先存一份到缓存，离线时还能接着看 */
    suspend fun readBook(root: Root, path: String): ByteArray = withContext(Dispatchers.IO) {
        if (root.isLocal) return@withContext local.readBytes(root, path) ?: throw ApiException(404, tr(MR.strings.cant_read_this_file_it_may_have_been))
        val file = downloads.fileOf(root, path) ?: run {
            val dir = genDir(root, NOVELS)
            // 只留最近看的 30 本
            dir.listFiles().orEmpty().filterNot { it.name.endsWith(".date") }.sortedByDescending { it.lastModified() }.drop(30)
                .forEach { it.delete(); File(it.path + ".date").delete() }
            api.fetch(root, path, File(dir, app.remoteplayer.download.Offline.localName(root.itemKey(path))), MAX_BOOK)
        }
        if (file.length() > MAX_BOOK) throw ApiException(413, tr(MR.strings.the_file_is_too_large_to_open))
        file.readBytes()
    }

    /** 已经下载到手机上了 */
    fun isDownloaded(root: Root, path: String): Boolean = !root.isLocal && downloads.fileOf(root, path) != null

    /** 播放地址：电脑文件是 HTTP 地址（下载了的是手机上的文件），本机文件是 content:// */
    suspend fun streamUri(root: Root, path: String): String = when {
        root.isLocal -> local.uriOf(root, path)?.toString() ?: throw ApiException(404, tr(MR.strings.file_not_found))
        else -> downloads.fileOf(root, path)?.let { android.net.Uri.fromFile(it).toString() } ?: api.streamUrl(root, path)
    }

    /** 歌曲封面给 Coil / 系统媒体卡片的地址；本机的只认旁边的图片，内嵌封面由播放器读出来 */
    fun coverModel(root: Root, path: String): String? = when {
        root.isLocal -> local.coverOfCached(root, path)?.toString()
        else -> downloads.artOf(root, path)?.let { android.net.Uri.fromFile(it).toString() } ?: api.coverUrl(root, path, token = false)
    }

    /** 音乐文件夹的封面；手机上的文件夹没有，由界面画一个 */
    fun folderCoverModel(root: Root, folder: String): String? = if (root.isLocal) null else api.folderCoverUrl(root, folder, token = false)

    fun thumbModel(root: Root, path: String): Any? = when {
        root.isLocal -> local.uriOfCached(root, path)?.let { LocalThumb(it.toString(), isPrivate(root)) }
        else -> downloads.artOf(root, path) ?: api.thumbUrl(root, path, token = false)
    }

    /** 视频停在第 [sec] 秒的大图 */
    suspend fun stillModel(root: Root, path: String, sec: Long): Any? = if (root.isLocal) localThumb(root, path)?.copy(atSec = sec) else api.stillUrl(root, path, sec)

    /** 整张图片给 Coil 的地址。各版本安卓都认得的格式取原文件，其余让电脑转成 JPEG */
    suspend fun imageModel(root: Root, path: String): Any = when {
        root.isLocal -> runCatching { local.uriOf(root, path) }.getOrNull() ?: ""
        else -> downloads.fileOf(root, path) ?: remoteImage(root, path)
    }

    /**
     * 看图时先取的那张。不在家时大图先要电脑压小的（宽 [widthPx] 就够铺满屏幕），放大时再用 [imageModel] 取原图；
     * 在家、已下载、原图看过还在手机上、图本来就小、会动的，都直接是原图。
     */
    suspend fun viewModel(root: Root, f: FileEntry, widthPx: Int, onPhone: (String) -> Boolean): Any {
        val full = imageModel(root, f.path)
        if (root.isLocal || full !is String || !settings.remoteSmallImages.value) return full
        val small = api.smallImageUrl(root, f.path, SmallImages.width(f.path, f.size, widthPx) ?: return full)
        val route = api.connection.link.value?.route
        if (route == Route.LAN) return full
        // 手机上有的先用，连不上电脑时也马上能看
        withContext(Dispatchers.IO) { listOf(full, small).firstOrNull(onPhone) }?.let { return it }
        return if (route == null && api.connection.probe()?.route == Route.LAN) full else small
    }

    private fun remoteImage(root: Root, path: String): Any = when {
        MediaExts.ext(path) in NATIVE_IMAGE -> api.streamUrl(root, path, token = false)
        else -> api.imageUrl(root, path, token = false)
    }

    private val NATIVE_IMAGE = setOf(".jpg", ".jpeg", ".jfif", ".png", ".gif", ".webp", ".bmp")

    /** 本机视频缩略图：需要时先读入索引（首页的最近播放等可能还没打开过这个库） */
    suspend fun localThumb(root: Root, path: String): LocalThumb? =
        runCatching { local.uriOf(root, path)?.let { LocalThumb(it.toString(), isPrivate(root)) } }.getOrNull()

    suspend fun lyrics(root: Root, path: String, lrcPath: String?): String? {
        if (!root.isLocal) {
            lrcPath?.let { downloads.sidecarOf(root, it) }?.let { f -> return withContext(Dispatchers.IO) { f.readText() } }
            return api.lyrics(root, path)
        }
        val p = lrcPath ?: return null
        return local.readBytes(root, p)?.let(TextDecode::decode)
    }

    suspend fun editLyricLine(root: Root, songPath: String, lrcPath: String?, timeMs: Long, oldText: String, newText: String) {
        if (!root.isLocal) return api.editLyricLine(root, songPath, timeMs, oldText, newText)
        val p = lrcPath ?: throw ApiException(404, tr(MR.strings.this_song_has_no_lrc_lyrics))
        val bytes = local.readBytes(root, p) ?: throw ApiException(404, tr(MR.strings.couldnt_read_the_lyrics))
        val text = TextDecode.decode(bytes)
        val out = try { LrcEdit.edit(text, timeMs, oldText, newText) } catch (e: LrcEdit.NotFound) { throw ApiException(409, e.message ?: tr(MR.strings.not_found)) }
        val body = try { TextDecode.encodeLike(bytes, out) } catch (e: TextDecode.CannotEncode) { throw ApiException(422, e.message.orEmpty()) }
        // 修改前在 App 私有目录留一份备份
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "lyrics-backup/${root.key}").apply { mkdirs() }
            File(dir, p.replace('/', '_') + "." + System.currentTimeMillis()).writeBytes(bytes)
        }
        local.writeBytes(root, p, body)
    }

    /** 字幕地址。本机字幕需要平移时在缓存目录生成一份平移后的副本。 */
    suspend fun subtitleUri(root: Root, path: String, offsetMs: Long): String {
        if (!root.isLocal) {
            val f = downloads.sidecarOf(root, path) ?: return api.fileUrl(root, path, offsetMs)
            if (offsetMs == 0L) return android.net.Uri.fromFile(f).toString()
            return withContext(Dispatchers.IO) { shifted(root, path, f.readText(), offsetMs) }
        }
        val uri = local.uriOf(root, path) ?: throw ApiException(404, tr(MR.strings.subtitles_not_found))
        if (offsetMs == 0L) return uri.toString()
        val bytes = local.readBytes(root, path) ?: return uri.toString()
        return withContext(Dispatchers.IO) { shifted(root, path, TextDecode.decode(bytes), offsetMs) }
    }

    /** 平移后的字幕副本（缓存目录） */
    private fun shifted(root: Root, path: String, text: String, offsetMs: Long): String {
        val ext = MediaExts.ext(path)
        val f = File(genDir(root, "subs"), "${(root.key + path).hashCode().toUInt()}_$offsetMs$ext")
        f.writeText(SubShift.shift(text, ext, offsetMs))
        return android.net.Uri.fromFile(f).toString()
    }

    /** 进度预览图只有电脑上的视频有 */
    suspend fun storyboard(root: Root, path: String): StoryboardInfo? = if (root.isLocal) null else api.storyboard(root, path)

    suspend fun storyboardImage(root: Root, path: String, i: Int): ByteArray? = if (root.isLocal) null else api.storyboardImage(root, path, i)

    companion object {
        /** 小说缓存的目录名 */
        const val NOVELS = "novels"
        private const val MAX_BOOK = 64L * 1024 * 1024
    }
}
