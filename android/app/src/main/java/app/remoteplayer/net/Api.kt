package app.remoteplayer.net

import app.remoteplayer.i18n.*
import app.remoteplayer.util.SaidException
import app.remoteplayer.util.Said
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import app.remoteplayer.data.API_VERSION
import app.remoteplayer.data.ApiJson
import app.remoteplayer.data.FreshItems
import app.remoteplayer.data.FreshLibraries
import app.remoteplayer.data.FreshSource
import app.remoteplayer.data.ProgressService
import app.remoteplayer.data.Listing
import app.remoteplayer.data.MediaFolders
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.RemoteProgress
import app.remoteplayer.data.Root
import app.remoteplayer.data.SearchResult
import app.remoteplayer.data.ServerInfo
import app.remoteplayer.data.ShuffledFiles
import app.remoteplayer.storage.Settings

/** 电脑回的错误，或者本机库里等同的情况。[said] 为 false 时没有给原因，[message] 只是状态码 */
class ApiException(val code: Int, message: String, override val said: Boolean = true) : IOException(message), Said

/** 现在找不到电脑（各个地址都探测过了） */
class OfflineException(message: String) : SaidException(message)

/** 与电脑端服务通信。地址与令牌来自 [Settings]，请求时自动带上令牌。 */
class Api(private val settings: Settings) : FreshSource, ProgressService {
    val json = ApiJson
    val connection = Connection(settings)

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(connection.pool).socketFactory(connection.sockets) // 换网时由它丢掉旧连接
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .sslSocketFactory(Connection.sslContext(connection.trust).socketFactory, connection.trust)
        .hostnameVerifier { _, _ -> true } // 自签证书没有域名；身份由证书指纹（PinnedTrustManager）保证
        .addInterceptor { chain ->
            var req = chain.request()
            // 虚拟地址 → 当前可用的真实地址（局域网 / 远程 / 自定义）
            val virtual = req.url.host == Connection.VIRTUAL_HOST
            if (virtual) {
                val link = connection.current() ?: throw OfflineException(connection.lastError.value ?: tr(MR.strings.cant_connect_to_the_pc))
                val real = link.base.toHttpUrl()
                req = req.newBuilder().url(req.url.newBuilder().scheme(real.scheme).host(real.host).port(real.port).build()).build()
            }
            // 令牌只发给配对的电脑：配对页上手动输入的地址可能是任何设备，不能把令牌明文发过去
            val token = settings.token.value
            if (virtual && token.isNotEmpty() && req.header("Authorization") == null) {
                req = req.newBuilder().header("Authorization", "Bearer $token").build()
            }
            req = req.newBuilder().header("Accept-Language", Lang.tag).build() // 电脑按它回报错的文字
            try {
                (if (virtual) chain.withReadTimeout(Connection.silentLimitSec(req.url.encodedPath), TimeUnit.SECONDS) else chain).proceed(req)
            } catch (e: IOException) {
                // 连接层失败（换网、电脑离线）：重新选路，下一次请求会走新地址
                android.util.Log.w("RemotePlayer", "请求失败 ${req.url.encodedPath}: ${e.javaClass.simpleName}: ${e.message}")
                if (virtual && Connection.lostConnection(e, chain.call().isCanceled())) connection.invalidate()
                throw e
            }
        }
        .build()

    private val base get() = Connection.VIRTUAL_BASE

    private fun url(path: String, vararg q: Pair<String, String?>, withToken: Boolean = false): String {
        val b = Uri.parse(base + path).buildUpon()
        for ((k, v) in q) if (v != null) b.appendQueryParameter(k, v)
        if (withToken) b.appendQueryParameter("token", settings.token.value)
        return b.build().toString()
    }

    /** 列表、歌词这类只读的请求：断在半路时换条连接再来一次（等到超时的不算，已经等得够久了） */
    private suspend fun get(u: String): String = try {
        getOnce(u)
    } catch (e: IOException) {
        if (!Connection.lostConnection(e, false)) throw e
        getOnce(u)
    }

    private suspend fun getOnce(u: String): String = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(u).build()).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw failed(r.code, body)
            body
        }
    }

    private fun failed(code: Int, body: String) = errorMessage(body).let { ApiException(code, it ?: "HTTP $code", said = it != null) }

    private fun errorMessage(body: String): String? = runCatching {
        json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content
    }.getOrNull()

    suspend fun info(baseUrl: String = base): ServerInfo = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(baseUrl.trimEnd('/') + "/api/info").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw ApiException(r.code, "HTTP ${r.code}", said = false)
            val info = json.decodeFromString<ServerInfo>(r.body.string())
            if (info.app != "RemotePlayer") throw ApiException(0, tr(MR.strings.app_isnt_running_at_this_address))
            info
        }
    }

    /** 用配对码换取令牌，同时记下电脑 HTTPS 证书的指纹（之后在外网只信任这张证书）。 */
    suspend fun pair(baseUrl: String, code: String): String = withContext(Dispatchers.IO) {
        val payload = kotlinx.serialization.json.buildJsonObject {
            put("code", kotlinx.serialization.json.JsonPrimitive(code.trim()))
            put("name", kotlinx.serialization.json.JsonPrimitive(android.os.Build.MODEL ?: tr(MR.strings.phone)))
        }
        val body = payload.toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url(baseUrl.trimEnd('/') + "/api/pair").post(body).build()
        client.newCall(req).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw failed(r.code, text)
            val o = json.parseToJsonElement(text).jsonObject
            o["fingerprint"]?.jsonPrimitive?.content?.let { settings.certFingerprint.set(it) }
            // 局域网里先在这个端口上核对证书再发令牌；旧版电脑不给，用默认的
            o["httpsPort"]?.jsonPrimitive?.content?.toIntOrNull()?.takeIf { it in 1..65535 }?.let { settings.remotePort.set(it) }
            o["token"]!!.jsonPrimitive.content
        }
    }

    /** 修改电脑上 .lrc 中某个时间点的歌词文字（需在设置里开启“允许修改歌词”）。 */
    suspend fun editLyricLine(root: Root, path: String, timeMs: Long, oldText: String, newText: String) = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            kotlinx.serialization.json.JsonObject.serializer(),
            kotlinx.serialization.json.buildJsonObject {
                put("root", kotlinx.serialization.json.JsonPrimitive(root.key))
                put("path", kotlinx.serialization.json.JsonPrimitive(path))
                put("timeMs", kotlinx.serialization.json.JsonPrimitive(timeMs))
                put("oldText", kotlinx.serialization.json.JsonPrimitive(oldText))
                put("newText", kotlinx.serialization.json.JsonPrimitive(newText))
            },
        ).toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url(url("/api/lyrics/line")).post(body).build()).execute().use { r ->
            val text = r.body.string()
            if (!r.isSuccessful) throw failed(r.code, text)
        }
    }

    /** 电脑上记录的进度 */
    override suspend fun progress(root: Root, path: String): RemoteProgress =
        json.decodeFromString<RemoteProgress>(get(url("/api/progress", "root" to root.key, "path" to path)))

    /** 服务端出错时抛异常（留到下次补传） */
    override suspend fun putProgress(root: Root, path: String, posMs: Long, durMs: Long, ageMs: Long, finished: Boolean): Unit = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            kotlinx.serialization.json.JsonObject.serializer(),
            kotlinx.serialization.json.buildJsonObject {
                put("root", kotlinx.serialization.json.JsonPrimitive(root.key))
                put("path", kotlinx.serialization.json.JsonPrimitive(path))
                put("posMs", kotlinx.serialization.json.JsonPrimitive(posMs))
                put("durMs", kotlinx.serialization.json.JsonPrimitive(durMs))
                if (ageMs > 0) put("ageMs", kotlinx.serialization.json.JsonPrimitive(ageMs))
                if (finished) put("finished", kotlinx.serialization.json.JsonPrimitive(true))
            },
        ).toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url(url("/api/progress")).post(body).build()).execute().use { r ->
            // 401（配对失效）、5xx 不能当成已同步；404/403（文件没了、库不再共享）再传也没用，算了
            if (!r.isSuccessful && r.code != 404 && r.code != 403) throw ApiException(r.code, "HTTP ${r.code}", said = false)
        }
    }

    override suspend fun freshIn(roots: List<Root>): FreshLibraries = json.decodeFromString(get(url("/api/fresh", "roots" to roots.joinToString(",") { it.key })))
    override suspend fun freshIn(root: Root, path: String): FreshItems = json.decodeFromString(get(url("/api/fresh/in", "root" to root.key, "path" to path)))
    override suspend fun freshSeen(root: Root, path: String, all: Boolean, first: String) = withContext(Dispatchers.IO) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("root", kotlinx.serialization.json.JsonPrimitive(root.key))
            put("path", kotlinx.serialization.json.JsonPrimitive(path))
            put("all", kotlinx.serialization.json.JsonPrimitive(all))
            put("first", kotlinx.serialization.json.JsonPrimitive(first))
        }.toString().toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url(url("/api/fresh/seen")).post(body).build()).execute().use { r -> if (!r.isSuccessful) throw ApiException(r.code, "HTTP ${r.code}", said = false) }
    }

    /**
     * 取整个文件存到 [cache]，电脑上的修改时间另记在同名的 .date 里（[cache] 自己的时间是上次打开的时间）。
     * 电脑上的没变就用已有的；连不上电脑而手机上有旧的，也用旧的。
     */
    suspend fun fetch(root: Root, path: String, cache: java.io.File, limit: Long): java.io.File = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(streamUrl(root, path, token = false))
        val date = java.io.File(cache.path + ".date")
        val since = date.takeIf { cache.exists() && it.exists() }?.readText()
        if (since != null) req.header("If-Modified-Since", since)
        try {
            client.newCall(req.build()).execute().use { r ->
                if (r.code == 304 && since != null) return@use
                if (!r.isSuccessful) throw failed(r.code, r.body.string())
                if (r.body.contentLength() > limit) throw ApiException(413, tr(MR.strings.the_file_is_too_large_to_open))
                val tmp = java.io.File(cache.path + ".tmp")
                tmp.outputStream().use { out -> r.body.byteStream().copyTo(out) }
                date.delete()
                if (!tmp.renameTo(cache)) throw SaidException(tr(MR.strings.couldnt_save))
                r.header("Last-Modified")?.let { date.writeText(it) }
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            if (!cache.exists()) throw e
        }
        cache.setLastModified(System.currentTimeMillis())
        cache
    }

    /** [from]：手机上装着的版本，电脑据此看有没有对应的差异包 */
    fun appLatestUrl(from: String) = url("/api/app/latest", "from" to from)
    fun appPatchUrl(from: String) = url("/api/app/patch", "from" to from)
    fun appDownloadUrl() = url("/api/app/apk")

    /** 服务端按文件名排好的；换别的顺序在手机上做（见 Folders），电脑端是旧版也能用 */
    suspend fun list(root: Root, path: String): Listing = withContext(Dispatchers.IO) { // 上万个文件的列表解析要上百毫秒，不能占着界面线程
        json.decodeFromString<Listing>(get(url("/api/list", "v" to "$API_VERSION", "root" to root.key, "path" to path, "books" to "1", "ebooks" to "1")))
    }

    suspend fun search(root: Root, q: String, under: String): SearchResult = withContext(Dispatchers.IO) {
        json.decodeFromString(get(url("/api/search", "v" to "$API_VERSION", "root" to root.key, "q" to q, "path" to under, "books" to "1", "ebooks" to "1")))
    }

    /** [path] 和它的子文件夹里，直接放着 [type] 的文件夹 */
    suspend fun under(root: Root, path: String, type: MediaType): MediaFolders = withContext(Dispatchers.IO) {
        json.decodeFromString(get(url("/api/under", "root" to root.key, "path" to path, "type" to type.name.lowercase())))
    }

    /** 上面那些文件夹里的文件，打乱好的一批 */
    suspend fun shuffled(root: Root, path: String, type: MediaType): ShuffledFiles = withContext(Dispatchers.IO) {
        json.decodeFromString(get(url("/api/shuffle", "root" to root.key, "path" to path, "type" to type.name.lowercase())))
    }

    suspend fun lyrics(root: Root, path: String): String? = try {
        get(url("/api/lyrics", "root" to root.key, "path" to path))
    } catch (e: ApiException) {
        if (e.code == 404) null else throw e
    }

    suspend fun probeDuration(root: Root, path: String): Long {
        val o = json.parseToJsonElement(get(url("/api/probe", "root" to root.key, "path" to path))).jsonObject
        return ((o["duration"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
    }

    /** 进度预览图描述；电脑还在生成（202）时返回 null。 */
    suspend fun storyboard(root: Root, path: String): app.remoteplayer.video.StoryboardInfo? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url("/api/storyboard", "root" to root.key, "path" to path)).build()).execute().use { r ->
            val body = r.body.string()
            when {
                r.code == 202 -> null
                !r.isSuccessful -> throw failed(r.code, body)
                else -> json.decodeFromString<app.remoteplayer.video.StoryboardInfo>(body)
            }
        }
    }

    suspend fun storyboardImage(root: Root, path: String, i: Int): ByteArray? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url("/api/storyboard/img", "root" to root.key, "path" to path, "i" to i.toString())).build()).execute().use { r ->
            if (r.isSuccessful) r.body.bytes() else null
        }
    }

    // 媒体地址同时把令牌放进 query，保证 FFmpeg 解封装等不经过拦截器的路径也能访问
    // token=false 的地址给 Coil 用：它走 [client]，令牌在请求头里；地址里不带令牌，重新配对后图片缓存仍然有效
    fun streamUrl(root: Root, path: String, token: Boolean = true) = url("/api/stream", "root" to root.key, "path" to path, withToken = token)
    fun thumbUrl(root: Root, path: String, token: Boolean = true) = url("/api/thumb", "root" to root.key, "path" to path, withToken = token)
    /** 视频在第 [sec] 秒的大图；旧版电脑端不认识 at，给的是普通缩略图 */
    fun stillUrl(root: Root, path: String, sec: Long) = url("/api/thumb", "root" to root.key, "path" to path, "at" to sec.toString(), withToken = false)
    /** 歌曲封面（同名图片、文件夹封面或内嵌的） */
    fun coverUrl(root: Root, path: String, token: Boolean = true) = url("/api/cover", "root" to root.key, "path" to path, withToken = token)
    /** 一个音乐文件夹的封面 */
    fun folderCoverUrl(root: Root, folder: String, token: Boolean = true) = url("/api/cover", "root" to root.key, "folder" to folder, withToken = token)
    /** 电脑转成 JPEG 的图片 */
    fun imageUrl(root: Root, path: String, token: Boolean = true) = url("/api/image", "root" to root.key, "path" to path, withToken = token)
    /** 压小到宽 [width] 的图片（[SmallImages.WIDTHS] 之一） */
    fun smallImageUrl(root: Root, path: String, width: Int) = url("/api/image", "root" to root.key, "path" to path, "w" to width.toString(), withToken = false)
    fun fileUrl(root: Root, path: String, offsetMs: Long = 0) =
        url("/api/file", "root" to root.key, "path" to path, "offset" to offsetMs.takeIf { it != 0L }?.toString(), withToken = true)
    /** [quality]：0 原分辨率，1 720p，2 480p */
    fun transcodeUrl(root: Root, path: String, startMs: Long, quality: Int = 0) =
        url(
            "/api/transcode", "root" to root.key, "path" to path, "start" to "%.3f".format(java.util.Locale.ROOT, startMs / 1000.0),
            "q" to when (quality) { 1 -> "saver"; 2 -> "low"; else -> null }, withToken = true,
        )
}
