package app.remoteplayer.desktop.net

import app.remoteplayer.data.API_VERSION
import app.remoteplayer.data.ApiJson
import app.remoteplayer.data.Counted
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.FreshItems
import app.remoteplayer.data.FreshLibraries
import app.remoteplayer.data.FreshSource
import app.remoteplayer.data.ProgressService
import app.remoteplayer.data.Library
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaFolders
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.RemoteProgress
import app.remoteplayer.data.Root
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.ServerInfo
import app.remoteplayer.data.ShuffledFiles
import app.remoteplayer.data.SortOrder
import app.remoteplayer.i18n.*
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.RandomPlay
import app.remoteplayer.util.TextDecode
import app.remoteplayer.video.StoryboardInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit

/** 不在任何媒体库里的文件（拖进来、「打开方式」打开的）。path 是用 / 分隔的绝对路径，不经过服务。 */
object External {
    const val KEY = "file"
    val root = Root(KEY, tr(MR.strings.pc_files))
}

val Root.isExternal: Boolean get() = key == External.KEY

class ApiException(val code: Int, message: String) : IOException(message)

/**
 * 连接本机留灯服务。身份凭证是服务每次启动写下的
 * %LOCALAPPDATA%\RemotePlayer\local.key（{"port":..,"key":..}），只有当前 Windows 用户能读。
 */
class LocalApi : FreshSource, ProgressService {
    private val json = ApiJson
    /** 告诉服务这个播放器能看小说（TXT）和电子书（EPUB、DOCX），不说就不列出来 */
    private val BOOKS = arrayOf<Pair<String, String?>>("books" to "1", "ebooks" to "1")

    @Serializable
    private data class KeyFile(val port: Int = 8686, val key: String = "")

    @Volatile private var keyFile: KeyFile? = null

    @Volatile private var keyTime = 0L

    /** 服务每次启动都换密钥：文件变了就重读。不能只等 401，/api/info 对旧密钥也返回成功（当作没配对，媒体库为空） */
    private fun keyFile(reload: Boolean = false): KeyFile {
        val dir = System.getenv("LOCALAPPDATA") ?: (System.getProperty("user.home") + "\\AppData\\Local")
        val f = File(dir, "RemotePlayer\\local.key")
        val time = f.lastModified()
        if (!reload && time == keyTime) keyFile?.let { return it }
        val k = runCatching { json.decodeFromString<KeyFile>(f.readText()) }.getOrNull()
            ?: throw IOException(tr(MR.strings.the_app_service_wasnt_found_on_this_pc))
        keyFile = k
        keyTime = time
        return k
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            // 服务重启后密钥会变：遇到 401 重新读一次 local.key 再试
            var k = keyFile()
            val req = chain.request()
            fun send(kf: KeyFile) = chain.proceed(
                req.newBuilder().url(req.url.newBuilder().port(kf.port).build()).header("X-RP-Local", kf.key)
                    .header("Accept-Language", Lang.tag).build(),
            )
            var r = send(k)
            if (r.code == 401) {
                r.close()
                k = keyFile(reload = true)
                r = send(k)
            }
            r
        }
        .build()

    private fun url(path: String, vararg q: Pair<String, String?>): HttpUrl {
        val b = "http://127.0.0.1:${runCatching { keyFile().port }.getOrDefault(8686)}$path".toHttpUrl().newBuilder()
        q.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun errorMessage(body: String): String? =
        runCatching { json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()

    private suspend fun get(u: HttpUrl): String = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(u).build()).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw ApiException(r.code, errorMessage(text) ?: "HTTP ${r.code}")
            text
        }
    }

    /** 取图片等二进制内容；服务端明确说没有（4xx）返回 null，服务出错或连不上抛异常（调用方别把这种结果当成「没有图」记住） */
    suspend fun bytes(u: HttpUrl): ByteArray? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(u).build()).execute().use { r ->
            when {
                r.isSuccessful -> r.body.bytes()
                r.code in 400..499 -> null
                else -> throw IOException("HTTP ${r.code}")
            }
        }
    }

    suspend fun info(): ServerInfo = json.decodeFromString<ServerInfo>(get(url("/api/info")))
        .also { if (!it.paired) throw IOException(tr(MR.strings.the_app_service_is_starting)) } // 密钥对不上：稍后重试

    /** 按文件名排好的；换别的顺序见 Folders */
    suspend fun list(root: Root, path: String): Listing =
        if (root.isExternal) listExternal(root, path) else withContext(Dispatchers.IO) { // 上万个文件的列表解析要上百毫秒，不能占着界面线程
            json.decodeFromString<Listing>(get(url("/api/list", "v" to API_VERSION.toString(), "root" to root.key, "path" to path, *BOOKS)))
        }

    private suspend fun listExternal(root: Root, path: String): Listing = withContext(Dispatchers.IO) {
        val dir = File(path)
        val all = dir.listFiles { f -> f.isFile && !MediaExts.skip(f.name) }.orEmpty()
        val subs = all.filter { MediaExts.ext(it.name) in MediaExts.playerSubs }.map { it.name }
        val songs = all.filter { MediaExts.typeOf(it.name) == MediaType.AUDIO }.map { MediaExts.stem(it.name) }.toSet()
        val files = all.filter { f -> MediaExts.typeOf(f.name).let { it != null && !(it == MediaType.IMAGE && MediaExts.isCover(f.name, songs)) } }.map { f ->
            val base = f.nameWithoutExtension
            FileEntry(
                f.name, f.path.replace('\\', '/'), f.length(), f.lastModified(),
                lyrics = File(dir, "$base.lrc").takeIf { it.exists() }?.path?.replace('\\', '/'), subs = MediaExts.subsFor(f.name, subs),
                added = runCatching { Files.readAttributes(f.toPath(), BasicFileAttributes::class.java).creationTime().toMillis() }.getOrDefault(0),
            )
        }
        Listing(root.key, path, dir.name, items = SortOrder().files(files))
    }

    suspend fun search(root: Root, q: String, under: String = ""): SearchResult = withContext(Dispatchers.IO) {
        json.decodeFromString(get(url("/api/search", "v" to API_VERSION.toString(), "root" to root.key, "q" to q, "path" to under, *BOOKS)))
    }

    /** 「连同子文件夹」随机从哪里取。[files] 列出一个文件夹 */
    fun below(root: Root, path: String, files: suspend (folder: String) -> List<FileEntry>) = object : RandomPlay.Source {
        private fun u(api: String, type: MediaType) = url(api, "root" to root.key, "path" to path, "type" to type.name.lowercase())
        override suspend fun under(type: MediaType) = withContext(Dispatchers.IO) { json.decodeFromString<MediaFolders>(get(u("/api/under", type))).folders }
        override suspend fun shuffled(type: MediaType) = withContext(Dispatchers.IO) { json.decodeFromString<ShuffledFiles>(get(u("/api/shuffle", type))) }
        override suspend fun files(folder: String) = files.invoke(folder)
    }

    /** 文件在这台电脑上的绝对路径（只有本机播放器能拿到） */
    suspend fun localPath(root: Root, path: String): String =
        if (root.isExternal) File(path).also { if (!it.isFile) throw IOException(tr(MR.strings.the_file_doesnt_exist)) }.absolutePath else json.parseToJsonElement(get(url("/api/local/path", "root" to root.key, "path" to path))).jsonObject["path"]!!.jsonPrimitive.content

    suspend fun libraries(): List<Library> = json.decodeFromString(get(url("/api/libraries")))

    suspend fun lyrics(root: Root, path: String): String? = if (root.isExternal) withContext(Dispatchers.IO) {
        File(path.substringBeforeLast('.') + ".lrc").takeIf { it.isFile }?.readBytes()?.let(TextDecode::decode)
    } else try {
        get(url("/api/lyrics", "root" to root.key, "path" to path))
    } catch (e: ApiException) {
        if (e.code == 404) null else throw e
    }

    suspend fun editLyricLine(root: Root, path: String, timeMs: Long, oldText: String, newText: String) = withContext(Dispatchers.IO) {
        if (root.isExternal) throw IOException(tr(MR.strings.add_this_folder_as_a_library_first_to))
        val body = buildJsonObject {
            put("root", JsonPrimitive(root.key)); put("path", JsonPrimitive(path)); put("timeMs", JsonPrimitive(timeMs))
            put("oldText", JsonPrimitive(oldText)); put("newText", JsonPrimitive(newText))
        }.toString().toRequestBody("application/json".toMediaType())
        send(Request.Builder().url(url("/api/lyrics/line")).post(body).build())
    }

    /** 服务端记录的（可能来自手机的）进度 */
    override suspend fun progress(root: Root, path: String): RemoteProgress =
        if (root.isExternal) RemoteProgress() else json.decodeFromString(get(url("/api/progress", "root" to root.key, "path" to path)))

    /** 服务就在这台电脑上，不会迟到，用不着 [ageMs] */
    override suspend fun putProgress(root: Root, path: String, posMs: Long, durMs: Long, ageMs: Long, finished: Boolean): Unit = withContext(Dispatchers.IO) {
        if (root.isExternal) return@withContext
        val body = buildJsonObject {
            put("root", JsonPrimitive(root.key)); put("path", JsonPrimitive(path))
            put("posMs", JsonPrimitive(posMs)); put("durMs", JsonPrimitive(durMs))
            if (finished) put("finished", JsonPrimitive(true))
        }.toString().toRequestBody("application/json".toMediaType())
        send(Request.Builder().url(url("/api/progress")).post(body).build())
    }

    override suspend fun freshIn(roots: List<Root>): FreshLibraries = json.decodeFromString(get(url("/api/fresh", "roots" to roots.joinToString(",") { it.key })))
    override suspend fun freshIn(root: Root, path: String): FreshItems = json.decodeFromString(get(url("/api/fresh/in", "root" to root.key, "path" to path)))
    override suspend fun freshSeen(root: Root, path: String, all: Boolean, first: String) {
        withContext(Dispatchers.IO) {
            send(Request.Builder().url(url("/api/fresh/seen")).post(jsonBody(buildJsonObject {
                put("root", JsonPrimitive(root.key)); put("path", JsonPrimitive(path)); put("all", JsonPrimitive(all)); put("first", JsonPrimitive(first))
            })).build())
        }
    }

    private fun send(req: Request): String = client.newCall(req).execute().use { r ->
        val text = r.body.string()
        if (!r.isSuccessful) throw ApiException(r.code, errorMessage(text) ?: "HTTP ${r.code}")
        text
    }

    private fun jsonBody(o: kotlinx.serialization.json.JsonObject) = o.toString().toRequestBody("application/json".toMediaType())

    // ---------- 媒体库、设备管理（只有本机播放器能调用） ----------

    suspend fun adminState(): AdminState = withContext(Dispatchers.IO) {
        json.decodeFromString(send(Request.Builder().url(url("/api/admin/state")).build()))
    }

    /** 托盘和管理网页的语言跟着播放器 */
    suspend fun setLanguage(choice: String) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/language")).post(jsonBody(buildJsonObject { put("language", JsonPrimitive(choice)) })).build())
    }

    suspend fun addLibrary(name: String, path: String, shareAll: Boolean) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/libraries")).post(jsonBody(buildJsonObject {
            put("name", JsonPrimitive(name))
            put("path", JsonPrimitive(path)); put("shareAll", JsonPrimitive(shareAll))
        })).build())
    }

    suspend fun updateLibrary(id: String, body: kotlinx.serialization.json.JsonObject) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/libraries/$id")).post(jsonBody(body)).build())
    }

    /** 改媒体库的位置。[force] 为 false 时，新位置里对不上原来的文件会抛 409，message 是给用户看的说明 */
    suspend fun moveLibrary(id: String, path: String, force: Boolean) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/libraries/$id/path")).post(jsonBody(buildJsonObject {
            put("path", JsonPrimitive(path)); put("force", JsonPrimitive(force))
        })).build())
    }

    suspend fun removeLibrary(id: String) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/libraries/$id")).delete().build())
    }

    suspend fun updateDevice(id: String, body: kotlinx.serialization.json.JsonObject) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/devices/$id")).post(jsonBody(body)).build())
    }

    suspend fun removeDevice(id: String) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/devices/$id")).delete().build())
    }

    suspend fun tailnet(): TailnetState = withContext(Dispatchers.IO) {
        json.decodeFromString(send(Request.Builder().url(url("/api/admin/tailnet")).build()))
    }

    /** on / off / login / logout */
    suspend fun tailnetAction(action: String) = withContext(Dispatchers.IO) {
        send(Request.Builder().url(url("/api/admin/tailnet")).post(jsonBody(buildJsonObject { put("action", JsonPrimitive(action)) })).build())
    }

    /** 进度预览图描述；电脑还在生成（202）时返回 null */
    suspend fun storyboard(root: Root, path: String): StoryboardInfo? = withContext(Dispatchers.IO) {
        if (root.isExternal) throw IOException(tr(MR.strings.no_preview_pictures))
        client.newCall(Request.Builder().url(url("/api/storyboard", "root" to root.key, "path" to path)).build()).execute().use { r ->
            val body = r.body.string()
            when {
                r.code == 202 -> null
                !r.isSuccessful -> throw ApiException(r.code, errorMessage(body) ?: "HTTP ${r.code}")
                else -> json.decodeFromString<StoryboardInfo>(body)
            }
        }
    }

    fun storyboardImageUrl(root: Root, path: String, i: Int) = url("/api/storyboard/img", "root" to root.key, "path" to path, "i" to i.toString())
    fun thumbUrl(root: Root, path: String): HttpUrl? = if (root.isExternal) null else url("/api/thumb", "root" to root.key, "path" to path)
    /** 转成 JPEG 的图片：本机解码不了的格式（HEIC、AVIF、TIFF）用 */
    fun imageUrl(root: Root, path: String): HttpUrl? = if (root.isExternal) null else url("/api/image", "root" to root.key, "path" to path)
    fun coverUrl(root: Root, songPath: String): HttpUrl? = if (root.isExternal) null else url("/api/cover", "root" to root.key, "path" to songPath)
    /** 视频在第 [sec] 秒的大图；旧版服务不认识 at，给的是普通缩略图 */
    fun stillUrl(root: Root, path: String, sec: Long): HttpUrl? = if (root.isExternal) null else url("/api/thumb", "root" to root.key, "path" to path, "at" to sec.toString())
    /** 「继续」「最近」里的音乐：[path] 是文件夹；不在库里的是歌本身 */
    fun songCover(root: Root, path: String) = if (root.isExternal) coverUrl(root, path) else folderCoverUrl(root, path)
    fun folderCoverUrl(root: Root, folder: String) = url("/api/cover", "root" to root.key, "folder" to folder)
}

@Serializable
data class AdminLibrary(
    val id: String,
    val name: String,
    val path: String,
    val private: List<String> = emptyList(),
    val shareAll: Boolean = false,
    val shareWith: List<String> = emptyList(),
    val remote: Boolean = false,
    override val folders: Int = 0,
    override val videos: Int = 0,
    override val songs: Int = 0,
    override val images: Int = 0,
    override val books: Int = 0,
    override val notes: Int = 0,
) : Counted

@Serializable
data class AdminDevice(
    val id: String,
    val name: String,
    val lastSeen: Long = 0,
    val lastIp: String = "",
    val remote: Boolean = false,
    val editLyrics: Boolean = false,
)

@Serializable
data class TailnetState(
    val enabled: Boolean = false,
    val available: Boolean = false,
    val status: app.remoteplayer.data.TailnetStatus = app.remoteplayer.data.TailnetStatus(),
)

@Serializable
data class AdminState(
    val libraries: List<AdminLibrary> = emptyList(),
    val devices: List<AdminDevice> = emptyList(),
    val pairCode: String = "",
    val allowPublic: Boolean = false,
)
