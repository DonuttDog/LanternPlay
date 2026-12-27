package app.remoteplayer.data

import app.remoteplayer.text.*
import app.remoteplayer.util.MediaExts
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 文件类型。类型属于文件，不属于媒体库：一个文件夹里可以什么都有。 */
@Serializable
enum class MediaType(private val say: Say) {
    @SerialName("video") VIDEO(Say.VIDEO),
    @SerialName("audio") AUDIO(Say.MUSIC),
    @SerialName("image") IMAGE(Say.PICTURES),
    @SerialName("book") BOOK(Say.BOOKS);

    val title get() = say(say)
}

/** 一个库或文件夹里各类内容的数量 */
interface Counted {
    val folders: Int
    val videos: Int
    val songs: Int
    val images: Int
    /** 小说本数；[mainType] 和 [app.remoteplayer.util.Format.counts] 都不算它，由显示小说的页面自己加上 */
    val books: Int get() = 0
    /** 说明类的小文本，不算小说；只用来不把有它们的文件夹写成空的 */
    val notes: Int get() = 0

    /** 数量最多的类型（决定图标和颜色）；空的时候为 null */
    val mainType: MediaType?
        get() = listOf(MediaType.VIDEO to videos, MediaType.AUDIO to songs, MediaType.IMAGE to images).filter { it.second > 0 }.maxByOrNull { it.second }?.first

    /** 里面主要是什么：九成以上是同一类就算那一类，混着放的为 null */
    val kind: MediaType?
        get() = listOf(MediaType.VIDEO to videos, MediaType.AUDIO to songs, MediaType.IMAGE to images, MediaType.BOOK to books)
            .maxBy { it.second }.takeIf { it.second > 0 && it.second >= (videos + songs + images + books) * 0.9 }?.first
}

/** 电脑上的一个媒体库（/api/libraries） */
@Serializable
data class Library(
    val id: String,
    val name: String,
    override val folders: Int = 0,
    override val videos: Int = 0,
    override val songs: Int = 0,
    override val images: Int = 0,
    override val books: Int = 0,
    override val notes: Int = 0,
) : Counted

/**
 * 一个媒体库。[key] 是库 ID：电脑上的库由服务端分配，手机本机文件夹的库以 [LOCAL_PREFIX] 开头。
 * 进度、收藏、歌词偏移等都以 "key:路径" 记录。
 */
@Serializable
data class Root(val key: String, val title: String) {
    val isLocal: Boolean get() = key.startsWith(LOCAL_PREFIX)
    fun itemKey(path: String): String = "$key:$path"

    companion object {
        const val LOCAL_PREFIX = "local-"

        private val known = java.util.concurrent.ConcurrentHashMap<String, Root>()

        /** 记住库的名称，之后 [of] 只凭 key 就能还原 */
        fun register(r: Root): Root { known[r.key] = r; return r }
        fun of(l: Library): Root = register(Root(l.id, l.name))
        fun of(key: String): Root = known[key] ?: Root(key, key)
        /** 记录里存了当时的名称，库现在不在线时用它 */
        fun of(key: String, title: String): Root = known[key] ?: Root(key, title.ifEmpty { key })
    }
}

@Serializable
data class FolderEntry(
    val name: String,
    val path: String,
    val mtime: Long = 0,
    override val folders: Int = 0,
    override val videos: Int = 0,
    override val songs: Int = 0,
    override val images: Int = 0,
    override val books: Int = 0,
    override val notes: Int = 0,
    val hasCover: Boolean = false,
    /** 没有封面时，拿里面这个视频或图片的缩略图当文件夹的图；空的就画文件夹图标 */
    val preview: String = "",
    /** 放进电脑的时间；0 表示不知道 */
    val added: Long = 0,
) : Counted {
    val addedAt: Long get() = if (added > 0) added else mtime
}

@Serializable
data class FileEntry(
    val name: String,
    val path: String,
    val size: Long = 0,
    val mtime: Long = 0,
    val lyrics: String? = null,
    val subs: List<String> = emptyList(),
    val type: MediaType = MediaExts.typeOf(name) ?: MediaType.VIDEO,
    /** 放进电脑的时间；0 表示不知道（电脑端是旧版、手机上的文件夹） */
    val added: Long = 0,
) {
    val addedAt: Long get() = if (added > 0) added else mtime
    val isVideo: Boolean get() = type == MediaType.VIDEO
    val isAudio: Boolean get() = type == MediaType.AUDIO
    val isImage: Boolean get() = type == MediaType.IMAGE
    val isBook: Boolean get() = type == MediaType.BOOK
    /** 说明之类的小文本，不算小说 */
    val isNote: Boolean get() = isBook && MediaExts.isNote(name, size)
    /** 能进播放队列的（图片和小说不能） */
    val playable: Boolean get() = isVideo || isAudio
    val title: String get() = name.substringBeforeLast('.')
}

/** 分组顺序：视频 → 音乐 → 图片 → 小说；组内保持原来的排序 */
fun List<FileEntry>.grouped(): List<FileEntry> = sortedBy { it.type.ordinal }

/** 有哪几类文件 */
fun List<FileEntry>.types(): List<MediaType> = MediaType.entries.filter { t -> any { it.type == t } }

fun List<FileEntry>.only(type: MediaType?): List<FileEntry> = if (type == null) this else filter { it.type == type }

@Serializable
data class Listing(
    val root: String,
    val path: String,
    val name: String,
    val parent: String = "",
    val folders: List<FolderEntry> = emptyList(),
    val items: List<FileEntry> = emptyList(),
    /** 子文件夹里一共有多少；旧版电脑服务不给，就不出「连同子文件夹」的按钮 */
    val below: Below? = null,
    /** 连不上电脑时由手机上已下载的文件拼出来的列表 */
    @kotlinx.serialization.Transient val offline: Boolean = false,
    /** 这一层有几本小说因为关掉了「显示小说」而没列出来 */
    @kotlinx.serialization.Transient val hiddenBooks: Int = 0,
    /** 说明之类的小文本（[MediaExts.isNote]）：不算小说，页面上折叠起来 */
    @kotlinx.serialization.Transient val notes: List<FileEntry> = emptyList(),
) {
    val isEmpty: Boolean get() = folders.isEmpty() && items.isEmpty()
}

/** 子文件夹里（不含这一层，不管多深）一共有多少。[albums] 是图片文件夹的个数，不是张数 */
@Serializable
data class Below(val videos: Int = 0, val songs: Int = 0, val albums: Int = 0) {
    /** 有哪几类 */
    val types: List<MediaType>
        get() = listOf(MediaType.VIDEO to videos, MediaType.AUDIO to songs, MediaType.IMAGE to albums).filter { it.second > 0 }.map { it.first }
}

/** 直接放着某类文件的一个文件夹（/api/under）。[names] 只有视频有 */
@Serializable
data class MediaFolder(val path: String, val count: Int = 0, val names: List<String> = emptyList())

@Serializable
data class MediaFolders(val folders: List<MediaFolder> = emptyList())

/** 打乱好的一批文件（/api/shuffle），[total] 是一共有多少 */
@Serializable
data class ShuffledFiles(val total: Int = 0, val items: List<FileEntry> = emptyList())

@Serializable
data class SearchResult(
    val root: String,
    val folders: List<FolderEntry> = emptyList(),
    val items: List<FileEntry> = emptyList(),
    /** 连不上电脑，只搜了已下载到手机上的（本地生成，不来自服务端） */
    @kotlinx.serialization.Transient val offline: Boolean = false,
) {
    val isEmpty: Boolean get() = folders.isEmpty() && items.isEmpty()
}

@Serializable
data class ServerInfo(
    val app: String = "",
    val name: String = "",
    val version: String = "",
    val api: Int = 0,
    val paired: Boolean = false,
    val transcoding: Boolean = false,
    /** 这台设备能看到的媒体库 */
    val roots: List<Library> = emptyList(),
    /** 电脑上确实移除了的媒体库的 ID。不在 [roots] 里也不在这里的，可能只是没共享给这台手机；旧版电脑端不给，是空的 */
    val removed: List<String> = emptyList(),
) {
    /** 电脑端太旧：接口对不上，要先更新电脑端 */
    val outdated: Boolean get() = api < API_VERSION
}

/** 接口版本，与服务端 api.APIVersion 一致。2：文件自带类型，库不分类型 */
const val API_VERSION = 2

/** 局域网里发现的电脑 */
data class FoundServer(val name: String, val url: String)

/**
 * 电脑上同步的播放进度。ageMs 是这条记录距今多久（不依赖各设备时钟）。
 * posMs=0 时看 [finished]：true 是在别处看完了，false 是进度被清掉了（只看了几秒、拖回开头）。
 * 0.13.0 及以前的客户端不发 finished，它们传来的 0 一律按「清掉了」处理。
 */
@Serializable
data class RemoteProgress(val found: Boolean = false, val posMs: Long = 0, val durMs: Long = 0, val ageMs: Long = 0, val finished: Boolean = false)
