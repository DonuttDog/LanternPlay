package app.remoteplayer.download

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.FolderEntry
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.SortOrder
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.NaturalOrder
import app.remoteplayer.util.RandomPick
import kotlinx.serialization.Serializable
import java.security.MessageDigest

@Serializable
enum class DlState { QUEUED, RUNNING, PAUSED, DONE, FAILED }

/** 一个下载到手机的文件（电脑库里的路径 + 手机上的存放位置和状态） */
@Serializable
data class DlItem(
    val root: String,
    /** 下载时库的名称：库现在不在线时显示用 */
    val rootTitle: String = "",
    val path: String,
    val name: String,
    val type: MediaType,
    /** 电脑上的大小（用来判断电脑上的文件后来改过没有） */
    val size: Long = 0,
    val mtime: Long = 0,
    /** 电脑上的歌词、字幕路径（和在线时一样，播放时再换成手机上的副本） */
    val lyrics: String? = null,
    val subs: List<String> = emptyList(),
    /** 下载目录里的文件名 */
    val file: String,
    /** 缩略图或封面在下载目录里的文件名 */
    val art: String? = null,
    /** 字幕、歌词：电脑上的路径 → 下载目录里的文件名 */
    val sidecars: Map<String, String> = emptyMap(),
    val state: DlState = DlState.QUEUED,
    /** 已下载的字节（暂停、完成时更新；下载中的实时进度另外记） */
    val done: Long = 0,
    /** 手机上文件的实际大小（转成 JPEG 的图片和电脑上的不一样） */
    val stored: Long = 0,
    val error: String? = null,
    val added: Long = 0,
    /** 追剧时自动下的：看过去以后自动删（见 Following） */
    val auto: Boolean = false,
    /** 放进电脑的时间，按添加时间排时用（[added] 是加入下载的时间） */
    val pcAdded: Long = 0,
) {
    val key: String get() = Offline.key(root, path)
    val folder: String get() = Format.parentOf(path)
    val complete: Boolean get() = state == DlState.DONE
    val active: Boolean get() = state == DlState.QUEUED || state == DlState.RUNNING

    /** 在线列表里的同一个文件 */
    fun toEntry() = FileEntry(name, path, size, mtime, lyrics, subs, type, pcAdded)

    /** 电脑上的文件后来变了（大小不一样） */
    fun outdatedBy(f: FileEntry) = complete && f.size > 0 && size > 0 && f.size != size

    /** 没下成的原因，给用户看的 */
    val reason: String? get() = if (error == Offline.GONE) tr(MR.strings.this_file_cant_be_found_on_the_pc) else error

    /** 上次没下成，现在值得再试：当时电脑上找不到（移动硬盘没插）、或者文件后来又变了（当时还在复制） */
    fun worthRetry(f: FileEntry) = state == DlState.FAILED && (error == Offline.GONE || f.size != size || f.mtime / 1000 != mtime / 1000)
}

/** 一个文件夹里下载了多少（「已下载」页的一行） */
data class DlFolder(
    val root: String,
    val rootTitle: String,
    val path: String,
    val count: Int,
    val complete: Int,
    val failed: Int,
    val paused: Int,
    val bytes: Long,
    val videos: Int,
    val songs: Int,
    val images: Int,
    val latest: Long,
    val books: Int = 0,
    /** 列表上的图用哪个文件的：第一个视频或图片，只有歌时是第一首 */
    val preview: String = "",
) {
    val name: String get() = Format.nameOf(path)
}

/** 下载相关的纯计算（便于测试） */
object Offline {
    /** 下载失败的原因：电脑上没有这个文件。原样存进下载记录、拿来比较，所以这句话是个记号，不能改、不能跟着语言变 */
    const val GONE = "电脑上找不到这个文件了" // 不翻：存在下载记录里的标记，显示时换成 MR.strings

    fun key(root: String, path: String) = "$root:$path"

    /** 下载目录里的文件名：路径的哈希 + 扩展名，避开各种特殊字符和 ".." */
    fun localName(path: String, ext: String = MediaExts.ext(path)): String =
        MessageDigest.getInstance("SHA-1").digest(path.toByteArray()).joinToString("") { "%02x".format(it) }.take(24) + ext

    /** [files]（库目录名 to 文件名）里 [items] 都没用到的 */
    fun stray(files: List<Pair<String, String>>, items: Collection<DlItem>): List<Pair<String, String>> {
        val used = items.flatMapTo(HashSet()) { i -> (listOfNotNull(i.file, i.file + ".part", i.art) + i.sidecars.values).map { dirName(i.root) to it } }
        return files.filter { it !in used }
    }

    /** 库 ID 做目录名（服务端分配的 ID 本来就只有字母数字和短横线，这里再保险一下） */
    fun dirName(root: String) = root.replace(Regex("[^A-Za-z0-9_-]"), "_")

    /** 图片里手机不一定认得的格式：下载电脑转好的 JPEG */
    private val NATIVE_IMAGE = setOf(".jpg", ".jpeg", ".jfif", ".png", ".gif", ".webp", ".bmp")
    fun needsConvert(f: FileEntry) = f.isImage && MediaExts.ext(f.path) !in NATIVE_IMAGE

    /** 文件夹的图用哪个文件的：排在最前的视频或图片 */
    fun previewOf(files: List<FileEntry>): String = files.filter { it.isVideo || it.isImage }.minWithOrNull(compareBy(NaturalOrder) { it.name })?.path.orEmpty()

    private fun under(path: String, folder: String) = folder.isEmpty() || path.startsWith("$folder/")

    /**
     * 离线时某个文件夹的列表：这一层下载完的文件，加上含有下载文件的子文件夹。
     * 什么都没有时返回 null（让调用方显示原来的错误）。
     */
    fun listing(items: Collection<DlItem>, root: String, path: String): Listing? {
        val mine = items.filter { it.root == root && it.complete && under(it.path, path) }
        if (mine.isEmpty()) return null
        val prefix = if (path.isEmpty()) "" else "$path/"
        val files = mine.filter { it.folder == path }.map { it.toEntry() }
        val folders = mine.filter { it.folder != path }
            .groupBy { prefix + it.path.removePrefix(prefix).substringBefore('/') }
            .map { (p, xs) ->
                val direct = xs.filter { it.folder == p }
                val subs = xs.filter { it.folder != p }.map { it.path.removePrefix("$p/").substringBefore('/') }.distinct().size
                FolderEntry(
                    Format.nameOf(p), p, xs.maxOf { it.mtime }, subs,
                    direct.count { it.type == MediaType.VIDEO }, direct.count { it.type == MediaType.AUDIO }, direct.count { it.type == MediaType.IMAGE }, books = direct.count { it.type == MediaType.BOOK },
                    preview = previewOf(direct.map { it.toEntry() }),
                    added = xs.maxOf { it.pcAdded },
                )
            }
        return Listing(root, path, if (path.isEmpty()) mine.first().rootTitle else Format.nameOf(path), Format.parentOf(path), SortOrder().folders(folders), SortOrder().files(files), below = RandomPick.below(mine.map { it.toEntry() }, path), offline = true)
    }

    /** [path] 里面下载完的全部文件，不管多深 */
    fun filesUnder(items: Collection<DlItem>, root: String, path: String): List<FileEntry> =
        items.filter { it.root == root && it.complete && under(it.path, path) }.map { it.toEntry() }

    /** 离线搜索：文件名或文件夹名里含有 [q]（不分大小写） */
    fun search(items: Collection<DlItem>, root: String, q: String, under: String): SearchResult {
        val needle = q.trim().lowercase()
        val mine = items.filter { it.root == root && it.complete && under(it.path, under) }
        if (needle.isEmpty()) return SearchResult(root, offline = true)
        val files = mine.filter { it.name.lowercase().contains(needle) }.map { it.toEntry() }.sortedWith(compareBy(NaturalOrder) { it.path })
        val folders = mine.flatMap { parents(it.folder, under) }.distinct()
            .filter { Format.nameOf(it).lowercase().contains(needle) }
            .map { p -> FolderEntry(Format.nameOf(p), p) }
            .sortedWith(compareBy(NaturalOrder) { it.path })
        return SearchResult(root, folders, files, offline = true)
    }

    /** [folder] 和它的上级文件夹（不含 [stop] 及以上） */
    private fun parents(folder: String, stop: String): List<String> {
        val out = mutableListOf<String>()
        var p = folder
        while (p.isNotEmpty() && p != stop) { out += p; p = Format.parentOf(p) }
        return out
    }

    /** 按文件夹汇总，最近加入的在前 */
    fun folders(items: Collection<DlItem>): List<DlFolder> =
        items.groupBy { it.root to it.folder }.map { (k, xs) ->
            DlFolder(
                k.first, xs.first().rootTitle, k.second, xs.size,
                xs.count { it.complete }, xs.count { it.state == DlState.FAILED }, xs.count { it.state == DlState.PAUSED },
                xs.sumOf { if (it.complete) it.stored.takeIf { s -> s > 0 } ?: it.size else it.done },
                xs.count { it.type == MediaType.VIDEO }, xs.count { it.type == MediaType.AUDIO }, xs.count { it.type == MediaType.IMAGE },
                xs.maxOf { it.added }, xs.count { it.type == MediaType.BOOK },
                previewOf(xs.map { it.toEntry() }).ifEmpty { xs.filter { it.type == MediaType.AUDIO }.minWithOrNull(compareBy(NaturalOrder) { it.name })?.path.orEmpty() },
            )
        }.sortedByDescending { it.latest }

    /** 某个文件夹（[recursive] 时含子文件夹）里的下载 */
    fun inFolder(items: Collection<DlItem>, root: String, folder: String, recursive: Boolean): List<DlItem> =
        items.filter { it.root == root && if (recursive) under(it.path, folder) else it.folder == folder }

    /** 一层文件夹里下载完了几个（文件夹那一行显示「已下载 3/12」用） */
    fun doneIn(items: Collection<DlItem>, root: String, folder: String): Int = items.count { it.root == root && it.complete && under(it.path, folder) }

    /**
     * 续传时服务器的回应怎么处理：[have] 是已有的字节，[code] 是 HTTP 状态。
     * 返回 true 表示接着写，false 表示从头写（服务器不支持断点、或文件变了）。
     */
    fun append(have: Long, code: Int): Boolean = have > 0 && code == 206

    /** 这些文件要下载的总字节（已经下完、大小没变的不算） */
    fun bytesToGet(files: List<FileEntry>, existing: Map<String, DlItem>, root: String): Long =
        files.filterNot { f -> existing[key(root, f.path)]?.let { it.complete && it.size == f.size } == true }.sumOf { it.size }
}
