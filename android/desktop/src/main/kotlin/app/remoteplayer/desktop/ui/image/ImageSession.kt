package app.remoteplayer.desktop.ui.image

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.win.Shell
import app.remoteplayer.i18n.*
import app.remoteplayer.util.MediaExts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.AnimationDisposalMode
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/** 一张解码好的图片。像素在堆外，不用了要 [close]，不能等垃圾回收。 */
class Picture(val bitmap: Bitmap?, /** 原图尺寸（大图解码时会缩小） */ val width: Int, val height: Int, val error: String? = null, val anim: Codec? = null) {
    fun close() { bitmap?.close(); anim?.close() }

    /** 把动图的第 [i] 帧画到 [bitmap]，返回这一帧要停多久 */
    fun frame(i: Int): Int {
        val c = anim!!
        val info = c.getFrameInfo(i)
        // 上一帧还留在画布上，能接着画就接着画，不用每帧从头解码
        val prior = if (i > 0 && info.requiredFrame in 0 until i && c.getFrameInfo(i - 1).disposalMethod != AnimationDisposalMode.RESTORE_PREVIOUS) i - 1 else -1
        c.readPixels(bitmap!!, i, prior)
        bitmap.notifyPixelsChanged()
        return if (info.duration < 20) 100 else info.duration // 和浏览器一致：没写间隔的按 0.1 秒
    }

    companion object {
        /** 超过这么多像素的大图缩小后再显示，免得占太多内存 */
        private const val MAX_PIXELS = 24_000_000.0
        private const val MAX_SIDE = 12_000.0

        fun decode(bytes: ByteArray): Picture {
            val data = Data.makeFromBytes(bytes)
            val codec = runCatching { Codec.makeFromData(data) }.getOrNull()
            if (codec != null && codec.frameCount > 1 && codec.width.toLong() * codec.height < MAX_PIXELS) {
                val b = Bitmap().apply { allocN32Pixels(codec.width, codec.height) }
                return Picture(b, codec.width, codec.height, anim = codec).also { it.frame(0) }
            }
            codec?.close()
            return Image.makeFromEncoded(bytes).use { img -> // 会按照片里记录的方向摆正
                val w = img.width; val h = img.height
                val k = minOf(1.0, sqrt(MAX_PIXELS / (w.toDouble() * h)), MAX_SIDE / maxOf(w, h))
                val tw = (w * k).toInt().coerceAtLeast(1); val th = (h * k).toInt().coerceAtLeast(1)
                val b = Bitmap().apply { allocN32Pixels(tw, th) }
                Canvas(b).use { it.drawImageRect(img, Rect.makeWH(w.toFloat(), h.toFloat()), Rect.makeWH(tw.toFloat(), th.toFloat()), FilterMipmap(FilterMode.LINEAR, if (k < 1) MipmapMode.LINEAR else MipmapMode.NONE), null, true) }
                b.setImmutable()
                Picture(b, w, h)
            }
        }
    }
}

/** 看一个文件夹里的图片：记住看到第几张，并提前解码前后各一张。只在界面线程调用。 */
class ImageSession(private val app: AppState, val root: Root, val files: List<FileEntry>, start: Int, private val scope: CoroutineScope) {
    var index by mutableIntStateOf(start.coerceIn(files.indices))
        private set
    private val loaded = mutableStateMapOf<Int, Picture>()
    private val loading = HashSet<Int>()
    private var wanted = setOf<Int>()
    private val gate = Semaphore(2)

    val current: Picture? get() = loaded[index]

    init { show(index) }

    fun show(i: Int) {
        if (i !in files.indices) return
        index = i
        wanted = listOf(i, i + 1, i - 1).filter { it in files.indices }.toSet()
        loaded.keys.filter { it !in wanted }.forEach { loaded.remove(it)?.close() }
        wanted.filter { it !in loaded && it !in loading }.forEach(::load)
    }

    fun retry() { loaded.remove(index)?.close(); show(index) }

    fun close() { wanted = emptySet(); loaded.values.forEach { it.close() }; loaded.clear() }

    private fun load(i: Int) {
        loading += i
        scope.launch {
            val p = withContext(NonCancellable) { gate.withPermit { if (i in wanted) read(files[i]) else null } }
            loading -= i
            if (p != null) { if (i in wanted) loaded[i] = p else p.close() }
            else if (i in wanted) load(i) // 刚放弃又翻回来了
        }
    }

    private suspend fun read(f: FileEntry): Picture = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(app.api.localPath(root, f.path))
            runCatching { Picture.decode(file.readBytes()) }.getOrElse {
                // Skia 不认识的格式（HEIC、AVIF、TIFF）交给 ffmpeg
                val jpeg = app.api.imageUrl(root, f.path)?.let { u -> runCatching { app.api.bytes(u) }.getOrNull() } ?: convert(file) ?: error(tr(MR.strings.this_picture_is_damaged_or_its_format))
                Picture.decode(jpeg)
            }
        }.getOrElse { Picture(null, 0, 0, it.message ?: tr(MR.strings.cant_open_this_picture)) }
    }

    /** 不在媒体库里的文件：直接用服务自带的 ffmpeg 转换 */
    private fun convert(f: File): ByteArray? {
        if (MediaExts.ext(f.name) !in CONVERT) return null
        val exe = Shell.serverExe?.parentFile?.resolve("ffmpeg\\ffmpeg.exe")?.takeIf { it.isFile } ?: return null
        val out = File.createTempFile("rp-img", ".jpg")
        try {
            val p = ProcessBuilder(exe.path, "-hide_banner", "-loglevel", "error", "-i", f.path, "-frames:v", "1", "-q:v", "2", "-y", out.path)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            return out.readBytes().takeIf { it.isNotEmpty() }
        } finally { out.delete() }
    }

    private companion object { val CONVERT = setOf(".heic", ".heif", ".avif", ".tif", ".tiff") }
}
