package app.remoteplayer.ui.theme

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import app.remoteplayer.ui.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 封面主色：缩成小图后挑出来，按图片缓存 */
object CoverColor {
    private val cache = LruCache<Any, Long>(96)
    /** 0 表示「这张图没有合适的颜色」 */
    private const val NONE = 0L

    fun cached(model: Any?): Long? = model?.let { cache.get(it) }?.takeIf { it != NONE }

    suspend fun of(ctx: Context, model: Any?): Long? {
        if (model == null) return null
        cache.get(model)?.let { return it.takeIf { c -> c != NONE } }
        val c = withContext(Dispatchers.Default) {
            runCatching {
                val req = ImageRequest.Builder(ctx).data(model).size(48).allowHardware(false).build()
                val r = SingletonImageLoader.get(ctx).execute(req) as? SuccessResult ?: return@runCatching null
                val bmp = r.image.toBitmap()
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                Palette.dominant(px)
            }.getOrNull()
        }
        cache.put(model, c ?: NONE)
        return c
    }
}

/** 某张封面的主色（还没算出来或没有合适颜色时为 null） */
@Composable
fun rememberCoverColor(model: Any?): Color? {
    val ctx = LocalContext.current
    val v by produceState(CoverColor.cached(model), model) { value = CoverColor.of(ctx, model) }
    return v?.let { Color(it) }
}

/**
 * 让 [content] 里的强调色跟着封面变，颜色变化平滑过渡。只有放歌页用：别的地方强调色只有一种，看到就知道是「正在放」「选中了」。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CoverAccent(model: Any?, content: @Composable () -> Unit) {
    val dark = LocalDark.current
    val cs = MaterialTheme.colorScheme
    val raw = rememberCoverColor(model)
    val accent = raw?.let { Palette.accentFrom(it.toArgbLong(), dark) }
    val bg = cs.background.toArgbLong()
    val spec = tween<Color>(LocalTiming.current.hero, easing = Motion.decelerate)
    val primary by animateColorAsState(accent?.let { Color(it) } ?: cs.primary, spec, label = "p")
    val onPrimary by animateColorAsState(accent?.let { Color(Palette.onAccent(it, dark)) } ?: cs.onPrimary, spec, label = "op")
    val container by animateColorAsState(accent?.let { Color(Palette.mix(bg, it, if (dark) 0.28 else 0.18)) } ?: cs.primaryContainer, spec, label = "pc")
    val onContainer by animateColorAsState(
        accent?.let { Color(if (dark) Palette.mix(it, 0xFFFFFFFF, 0.55) else Palette.mix(it, 0xFF000000, 0.45)) } ?: cs.onPrimaryContainer, spec, label = "opc",
    )
    val secondary by animateColorAsState(accent?.let { Color(Palette.mix(bg, it, if (dark) 0.14 else 0.1)) } ?: cs.secondaryContainer, spec, label = "sc")
    MaterialExpressiveTheme(
        colorScheme = cs.copy(primary = primary, onPrimary = onPrimary, primaryContainer = container, onPrimaryContainer = onContainer, secondaryContainer = secondary, surfaceTint = primary),
        motionScheme = MaterialTheme.motionScheme, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography, content = content,
    )
}

fun Color.toArgbLong(): Long = (toArgb().toLong() and 0xFFFFFFFFL)
