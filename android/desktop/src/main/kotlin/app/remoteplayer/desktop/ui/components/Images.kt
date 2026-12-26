package app.remoteplayer.desktop.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.remoteplayer.desktop.net.LocalApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import app.remoteplayer.ui.freshState
import okhttp3.HttpUrl

/** 缩略图、封面的内存缓存（按 URL），并限制同时下载数。 */
object Images {
    private val cache = PixelCache<ImageBitmap>(MAX_BYTES, FREE_AFTER) { it.width * it.height * 4L }
    private val gate = Semaphore(6)

    fun clear() = cache.clear()

    fun cached(url: HttpUrl): ImageBitmap? = cache[url.toString()]

    suspend fun load(api: LocalApi, url: HttpUrl): ImageBitmap? {
        val key = url.toString()
        if (key in cache) return cache[key]
        val r = gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    api.bytes(url)?.let { b -> org.jetbrains.skia.Image.makeFromEncoded(b).use { it.toComposeImageBitmap() } }
                }
            }
        }
        // 只记住确定的结果（有图，或服务端说没有图）；连不上之类的失败不记，否则服务短暂断开后这一整次运行都是空白
        if (r.isSuccess && cache.put(key, r.getOrNull())) withContext(Dispatchers.IO) { System.gc() }
        return r.getOrNull()
    }

    /**
     * 缩到很小再虚化，铺满窗口时只剩一团柔和的颜色。
     * 不在界面上直接用 blur：歌曲页每秒都在重画，每次都把整个窗口虚化一遍太费显卡
     */
    suspend fun soft(b: ImageBitmap): ImageBitmap = withContext(Dispatchers.Default) {
        val w = 48; val h = (48f * b.height / b.width).toInt().coerceIn(12, 192)
        org.jetbrains.skia.Surface.makeRasterN32Premul(w, h).use { s ->
            org.jetbrains.skia.Image.makeFromBitmap(b.asSkiaBitmap()).use { img ->
                val paint = org.jetbrains.skia.Paint().apply { imageFilter = org.jetbrains.skia.ImageFilter.makeBlur(5f, 5f, org.jetbrains.skia.FilterTileMode.CLAMP) }
                val whole = org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat())
                s.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(b.width.toFloat(), b.height.toFloat()), whole, org.jetbrains.skia.FilterMipmap(org.jetbrains.skia.FilterMode.LINEAR, org.jetbrains.skia.MipmapMode.LINEAR), paint, true)
            }
            s.makeImageSnapshot().use { it.toComposeImageBitmap() }
        }
    }

    /** 够放两三屏列表的图；一张列表里的图约 0.6 MB，首页大图近 4 MB */
    private const val MAX_BYTES = 128L shl 20
    private const val FREE_AFTER = 96L shl 20
}

/**
 * 按像素占的字节数限制大小的图片缓存，最久没用的先丢。没有图的也记着（null）。
 *
 * 像素在堆外，要等垃圾回收才还给系统；而堆里几乎没变多，虚拟机很久都不会回收。
 * 所以丢掉的攒到 [freeAfter] 字节时 [put] 返回 true，由调用方回收一次。不能一丢就释放：可能还显示着。
 */
internal class PixelCache<T : Any>(private val maxBytes: Long, private val freeAfter: Long, private val sizeOf: (T) -> Long) {
    private val map = LinkedHashMap<String, T?>(256, 0.75f, true)
    private var dropped = 0L
    var bytes = 0L; private set

    @Synchronized operator fun get(key: String): T? = map[key]
    @Synchronized operator fun contains(key: String) = map.containsKey(key)

    @Synchronized fun put(key: String, value: T?): Boolean {
        map.put(key, value)?.let(::drop)
        if (value != null) bytes += sizeOf(value)
        val old = map.entries.iterator()
        while ((bytes > maxBytes || map.size > MAX_COUNT) && old.hasNext()) {
            val e = old.next()
            if (e.key == key) break // 一张就超了也得留着它
            old.remove()
            e.value?.let(::drop)
        }
        if (dropped < freeAfter) return false
        dropped = 0
        return true
    }

    @Synchronized fun clear() { map.values.forEach { it?.let(::drop) }; map.clear() }

    private fun drop(value: T) { sizeOf(value).let { bytes -= it; dropped += it } }

    private companion object { const val MAX_COUNT = 4000 }
}

/** 异步加载远程图片；加载中或失败时显示 [placeholder]。 */
@Composable
fun RemoteImage(
    api: LocalApi,
    url: HttpUrl?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    placeholder: @Composable () -> Unit = {},
) {
    val bmp by freshState(url?.let { Images.cached(it) }, url) {
        if (url != null && value == null) value = Images.load(api, url)
    }
    val b = bmp
    if (b != null) Image(b, null, modifier, alignment, contentScale = contentScale)
    else Box(modifier) { placeholder() }
}
