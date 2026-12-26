package app.remoteplayer.library

import app.remoteplayer.storage.CacheDirs
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.security.MessageDigest

/** 手机本机视频的缩略图：截取 10% 处（最多 60 秒）的画面，或者指定那一秒的大图，存成 jpg 缓存。 */
class LocalThumbFetcher(private val data: LocalThumb, private val context: Context) : Fetcher {
    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val base = if (data.private) File(context.cacheDir, CacheDirs.PRIVATE_LOCAL) else context.cacheDir
        val dir = File(base, "local-thumbs").apply { mkdirs() }
        val name = MessageDigest.getInstance("SHA-1").digest(data.uri.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        val at = data.atSec
        val file = File(dir, if (at == null) "$name.jpg" else "$name.at$at.jpg")
        if (!file.exists()) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, Uri.parse(data.uri))
                val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val atUs = (at?.times(1000) ?: (dur / 10).coerceAtMost(60_000)) * 1000
                val (w, h) = if (at == null) 480 to 270 else 1280 to 720
                val bmp: Bitmap = (
                    if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, h)
                    else r.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ) ?: return@withContext null
                val tmp = File.createTempFile(name, ".tmp", dir) // 小图和大图会同时生成，不能写同一个文件
                tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                // 大图每个视频只留最新的一张
                if (at != null) dir.listFiles { f -> f.name.startsWith("$name.at") }?.forEach { it.delete() }
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: Exception) {
                return@withContext null
            } finally {
                runCatching { r.release() }
            }
        }
        SourceFetchResult(ImageSource(file.toOkioPath(), FileSystem.SYSTEM), "image/jpeg", DataSource.DISK)
    }

    class Factory(private val context: Context) : Fetcher.Factory<LocalThumb> {
        override fun create(data: LocalThumb, options: Options, imageLoader: ImageLoader): Fetcher = LocalThumbFetcher(data, context)
    }
}
