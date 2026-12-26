package app.remoteplayer.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.remoteplayer.net.ApiException
import app.remoteplayer.video.StoryboardInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 一个视频的进度预览图。创建后在 [scope] 里请求描述：电脑还在生成时（202）每 3 秒重试，最多 10 次。
 * 拼图按需下载，放进约 24MB 的 LruCache，并预取下一张。
 */
class Storyboard(private val repo: app.remoteplayer.library.MediaRepo, private val root: app.remoteplayer.data.Root, private val path: String, private val scope: CoroutineScope) {
    val key: String get() = root.itemKey(path)
    private val _info = MutableStateFlow<StoryboardInfo?>(null)
    val info: StateFlow<StoryboardInfo?> = _info.asStateFlow()

    private val cache = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }
    private val lock = Mutex()
    private val job: Job = scope.launch {
        repeat(10) {
            val r = try {
                repo.storyboard(root, path)
            } catch (e: ApiException) {
                return@launch // 404 等：这个视频没有预览图
            } catch (e: Exception) {
                null
            }
            if (r != null) {
                _info.value = r; return@launch
            }
            delay(3000)
        }
    }

    fun cached(i: Int): ImageBitmap? = cache.get(i)?.asImageBitmap()

    suspend fun image(i: Int): ImageBitmap? {
        val info = _info.value ?: return null
        if (i !in 0 until info.images) return null
        val b = load(i)
        if (i + 1 < info.images && cache.get(i + 1) == null) scope.launch { load(i + 1) }
        return b?.asImageBitmap()
    }

    private suspend fun load(i: Int): Bitmap? = lock.withLock {
        cache.get(i) ?: withContext(Dispatchers.IO) {
            runCatching { repo.storyboardImage(root, path, i)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
        }?.also { cache.put(i, it) }
    }

    fun close() {
        job.cancel()
        cache.evictAll()
    }
}
