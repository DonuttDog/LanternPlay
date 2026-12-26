package app.remoteplayer.novel

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.util.TypedValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** 按 [NovelStyle] 准备好的画笔。量字宽和画字用同样的参数，位置才对得上。 */
class PaintType(context: Context, override val style: NovelStyle) : NovelType {
    override val sizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, style.fontSp, context.resources.displayMetrics)
    override val density = context.resources.displayMetrics.density
    private val face: Typeface = when (style.font) {
        NovelStyle.SANS -> Typeface.SANS_SERIF
        NovelStyle.SERIF -> Typeface.SERIF
        else -> NovelFonts.file(context, style.font)?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() } ?: Typeface.SANS_SERIF
    }

    internal fun paint(title: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = if (title) sizePx * this@PaintType.style.titleScale else sizePx
        typeface = if (title || this@PaintType.style.bold) Typeface.create(face, Typeface.BOLD) else face
    }

    // 只在界面线程画
    internal val body = paint(false)
    internal val title = paint(true)

    override fun measurer(title: Boolean): GlyphMeasurer = PaintMeasurer(paint(title))
}

/** 量字宽，记住量过的字。只给一个线程用。 */
internal class PaintMeasurer(private val paint: Paint) : GlyphMeasurer {
    private val widths = HashMap<String, Float>()
    private val metrics = paint.fontMetrics
    override fun width(cluster: String): Float = widths.getOrPut(cluster) { paint.measureText(cluster) }
    override val lineHeight = metrics.descent - metrics.ascent
    override val baseline = -metrics.ascent
}

/** 要涂底色的一段；位置是原文里的 */
data class NovelHighlight(val paragraph: Int, val from: Int, val until: Int, val color: Color)

/** 把一页画在 [topLeft]（版心左上角）。[picture] 按路径给插图，还没读好时返回 null */
fun DrawScope.drawNovelPage(
    page: ReaderPage, type: PaintType, textColor: Color, titleColor: Color = textColor,
    topLeft: Offset = Offset.Zero, highlights: List<NovelHighlight> = emptyList(),
    picture: (String) -> ImageBitmap? = { null },
) {
    type.body.color = textColor.toArgb()
    type.title.color = titleColor.toArgb()
    val canvas = drawContext.canvas.nativeCanvas
    for (line in page.lines) {
        val image = line.image
        if (image != null) {
            val at = topLeft + Offset(line.x[0], line.top)
            val size = Size(line.right - line.x[0], line.bottom - line.top)
            val bitmap = picture(image.path)
            if (bitmap == null) drawRect(textColor.copy(alpha = 0.06f), at, size)
            else drawImage(
                bitmap, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()),
                dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)), filterQuality = FilterQuality.Medium,
            )
            continue
        }
        for (h in highlights) if (h.paragraph == line.start.paragraph) {
            val (left, right) = line.span(h.from, h.until) ?: continue
            drawRect(h.color, topLeft + Offset(left, line.top), Size(right - left, line.bottom - line.top))
        }
        val paint = if (line.title) type.title else type.body
        for (i in line.clusters.indices) canvas.drawText(line.clusters[i], topLeft.x + line.x[i], topLeft.y + line.baseline, paint)
    }
}
