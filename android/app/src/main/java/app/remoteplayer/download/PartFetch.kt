package app.remoteplayer.download

import app.remoteplayer.net.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Date

/** 电脑回应里说的文件大小和修改时间（毫秒，只精确到秒）；没说的为 null */
data class RemoteFile(val size: Long?, val mtime: Long?, /** 刚改过没多久：可能还在复制或下载，下完要再核对一次 */ val fresh: Boolean = false) {
    fun sameAs(o: RemoteFile) = size == o.size && mtime == o.mtime

    companion object {
        private const val FRESH_MS = 2 * 60_000L

        fun of(code: Int, h: Headers): RemoteFile {
            val size = if (code == 200) h["Content-Length"]?.toLongOrNull() else h["Content-Range"]?.substringAfterLast('/')?.toLongOrNull()
            val mtime = h.getDate("Last-Modified")?.time
            val now = h.getDate("Date")?.time // 用电脑的时钟比，手机的可能不准
            return RemoteFile(size, mtime, mtime != null && now != null && now - mtime < FRESH_MS)
        }
    }
}

/** 下载一个文件到 .part，断了能接着下 */
class PartFetch(private val client: OkHttpClient) {
    /**
     * 下载 [url] 到 [part]。[mtime] 是 [part] 里已有内容对应的修改时间：电脑上的文件没再变过才接着下，变了就从头下，
     * 免得把两个版本拼在一起。为 0 时不核对（很早以前的下载没有记）；为 null 时总是从头下。
     * [onStart] 在写入之前调用一次，告诉电脑上的文件此刻多大、什么时候改的。
     */
    suspend fun get(url: String, part: File, mtime: Long?, onStart: (RemoteFile) -> Unit = {}, onProgress: (Long) -> Unit = {}): RemoteFile = withContext(Dispatchers.IO) {
        if (mtime == null) part.delete()
        val have = if (part.exists()) part.length() else 0L
        val req = Request.Builder().url(url).apply {
            if (have > 0) {
                header("Range", "bytes=$have-")
                if (mtime != null && mtime > 0) header("If-Range", Headers.Builder().add("d", Date(mtime)).build()["d"]!!)
            }
        }.build()
        val call = client.newCall(req)
        val hook = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { r ->
                val remote = RemoteFile.of(r.code, r.headers)
                if (r.code == 416 && have > 0) return@use remote // 已经全部下完了
                if (!r.isSuccessful) throw ApiException(r.code, "HTTP ${r.code}")
                onStart(remote)
                val append = Offline.append(have, r.code)
                if (have > 0) android.util.Log.i("RemotePlayer", "下载续传：已有 $have 字节，电脑回应 ${r.code}，${if (append) "接着写" else "从头写"}")
                var total = if (append) have else 0L
                FileOutputStream(part, append).use { out ->
                    val src = r.body.byteStream()
                    val buf = ByteArray(64 * 1024)
                    var lastUi = 0L
                    while (true) {
                        ensureActive()
                        val n = src.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        val now = System.currentTimeMillis()
                        if (now - lastUi > 300) { lastUi = now; onProgress(total) }
                    }
                }
                remote
            }
        } finally {
            hook?.dispose()
        }
    }

    /** 只问电脑上的文件此刻多大、什么时候改的 */
    suspend fun head(url: String): RemoteFile = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).head().build()).execute().use { r ->
            if (!r.isSuccessful) throw ApiException(r.code, "HTTP ${r.code}")
            RemoteFile.of(r.code, r.headers)
        }
    }
}
