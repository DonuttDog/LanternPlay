package app.remoteplayer.desktop.novel

import dev.icerock.moko.resources.StringResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.remoteplayer.i18n.*
import app.remoteplayer.novel.GlyphMeasurer
import app.remoteplayer.novel.NovelStyle
import app.remoteplayer.novel.NovelType
import app.remoteplayer.novel.Paper
import app.remoteplayer.novel.ReaderPage
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontEdging
import org.jetbrains.skia.FontHinting
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Typeface
import java.io.InputStream
import kotlin.math.roundToInt

val Paper.ink get() = Color(seeds.fg)

/** 电脑上装着的字体 */
object DeskFonts {
    /** 装了思源宋体的优先用它，屏幕上比中易宋体清楚 */
    private val serif = listOf("Source Han Serif SC", "思源宋体", "Noto Serif CJK SC", "Noto Serif SC", "SimSun", "宋体", "NSimSun") // 不翻：字体名
    private val sans = listOf("Microsoft YaHei", "微软雅黑", "Source Han Sans SC", "Noto Sans CJK SC", "SimHei") // 不翻：字体名
    private val lang = arrayOf("zh-Hans", "zh-CN")

    /** 不用翻列表就能选的几种：显示的名字和字体名 */
    val common: List<Pair<StringResource, String>> by lazy {
        listOf(
            MR.strings.font_kai to listOf("KaiTi", "楷体"), // 不翻：字体名
            MR.strings.font_fangsong to listOf("FangSong", "仿宋"), // 不翻：字体名
            MR.strings.font_dengxian to listOf("DengXian", "等线"), // 不翻：字体名
        )
            .mapNotNull { (title, names) -> names.firstOrNull { find(it, FontStyle.NORMAL) != null }?.let { title to it } }
    }

    val installed: List<String> by lazy {
        // @ 开头的是竖排用的
        FontMgr.default.let { m -> (0 until m.familiesCount).map(m::getFamilyName) }.filter { it.isNotBlank() && !it.startsWith("@") && !it.startsWith(".") }.distinct().sorted()
    }

    private fun find(name: String, style: FontStyle): Typeface? = runCatching { FontMgr.default.matchFamilyStyle(name, style) }.getOrNull()

    /** [font] 是 [NovelStyle.font]；没装的字体退回宋体，再不行用系统给的 */
    fun face(font: String, style: FontStyle): Typeface {
        val names = when (font) { NovelStyle.SERIF -> serif; NovelStyle.SANS -> sans; else -> listOf(font) + serif }
        return names.firstNotNullOfOrNull { find(it, style) } ?: fallback('中'.code, style) ?: Typeface.makeEmpty() // 不翻：按这个字找能写中文的字体
    }

    /** 字体里没有这个字时，找一个有的 */
    fun fallback(codePoint: Int, style: FontStyle): Typeface? = runCatching { FontMgr.default.matchFamilyStyleCharacter(null, style, lang, codePoint) }.getOrNull()
}

/** 一种字号的正文或标题：字体里缺的字各自换到有它的字体上。量字宽和画字都用它，位置才对得上。只给一个线程用。 */
internal class Glyphs(font: String, private val sizePx: Float, private val bold: Boolean) : GlyphMeasurer {
    private val style = if (bold) FontStyle.BOLD else FontStyle.NORMAL
    private val main = of(DeskFonts.face(font, style))
    private val others = HashMap<Int, Font>()
    private val fonts = HashMap<String, Font>()
    private val widths = HashMap<String, Float>()

    private fun of(face: Typeface) = Font(face, sizePx).apply {
        edging = FontEdging.ANTI_ALIAS
        isSubpixel = true
        hinting = FontHinting.NONE
        // 宋体这类没有粗体的字体，描粗一点
        isEmboldened = bold && !face.isBold
    }

    fun font(cluster: String): Font = fonts.getOrPut(cluster) { pick(cluster) }

    private fun pick(cluster: String): Font {
        val face = main.typeface ?: return main
        val missing = cluster.codePoints().filter { !Character.isWhitespace(it) && face.getUTF32Glyph(it).toInt() == 0 }.findFirst()
        if (missing.isEmpty) return main
        return others.getOrPut(missing.asInt) { DeskFonts.fallback(missing.asInt, style)?.let(::of) ?: main }
    }

    override fun width(cluster: String): Float = widths.getOrPut(cluster) { font(cluster).measureTextWidth(cluster) }

    // 各种字体自己报的行高差很多（宋体 1.0、雅黑 1.3），统一成字号的 1.2 倍，换字体时行距才不跳
    override val lineHeight = sizePx * 1.2f
    override val baseline = main.metrics.let { m -> (lineHeight - (m.descent - m.ascent)) / 2 - m.ascent }
}

/** 按 [NovelStyle] 准备好的字体。[density] 是 Windows 的缩放比例 */
class SkiaType(override val style: NovelStyle, override val density: Float) : NovelType {
    override val sizePx = style.fontSp * density

    private fun glyphs(title: Boolean) = Glyphs(style.font, if (title) sizePx * style.titleScale else sizePx, title || style.bold)

    // 只在界面线程画
    internal val body by lazy(LazyThreadSafetyMode.NONE) { glyphs(false) }
    internal val title by lazy(LazyThreadSafetyMode.NONE) { glyphs(true) }

    override fun measurer(title: Boolean): GlyphMeasurer = glyphs(title)
}

/** 要涂底色的一段；位置是原文里的 */
class Highlight(val paragraph: Int, val from: Int, val until: Int, val color: Color)

/** 把一页画在 [topLeft]（版心左上角）。[picture] 按路径给插图，还没读好时返回 null */
fun DrawScope.drawNovelPage(page: ReaderPage, type: SkiaType, ink: Color, topLeft: Offset, highlights: List<Highlight>, picture: (String) -> ImageBitmap?) {
    val canvas = drawContext.canvas.skiaCanvas
    val paint = Paint().apply { color = ink.toArgb(); isAntiAlias = true }
    for (line in page.lines) {
        val image = line.image
        if (image != null) {
            val at = topLeft + Offset(line.x[0], line.top)
            val size = Size(line.right - line.x[0], line.bottom - line.top)
            val bitmap = picture(image.path)
            if (bitmap == null) drawRect(ink.copy(alpha = 0.06f), at, size)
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
        val glyphs = if (line.title) type.title else type.body
        for ((i, c) in line.clusters.withIndex()) if (c.isNotBlank()) canvas.drawString(c, topLeft.x + line.x[i], topLeft.y + line.baseline, glyphs.font(c), paint)
    }
}

/** 只读图片开头，量出宽高；照片的说明太长、开头读不出来时再读全部 */
internal fun measureImage(input: InputStream): Pair<Int, Int>? {
    fun size(b: ByteArray) = runCatching { Codec.makeFromData(Data.makeFromBytes(b)).use { it.width to it.height } }.getOrNull()?.takeIf { it.first > 0 && it.second > 0 }
    val head = input.readNBytes(64 * 1024)
    return size(head) ?: if (head.size < 64 * 1024) null else size(head + input.readNBytes(32 * 1024 * 1024))
}

/** 解码插图。比版心大的先缩到放得下，省内存 */
internal fun decodeImage(bytes: ByteArray, maxWidth: Int, maxHeight: Int): ImageBitmap? = runCatching {
    Image.makeFromEncoded(bytes).use { img ->
        val k = minOf(1f, maxWidth.toFloat() / img.width, maxHeight.toFloat() / img.height)
        if (k >= 0.8f) return@use img.toComposeImageBitmap()
        val w = (img.width * k).roundToInt().coerceAtLeast(1)
        val h = (img.height * k).roundToInt().coerceAtLeast(1)
        Surface.makeRasterN32Premul(w, h).use { s ->
            s.canvas.drawImageRect(img, Rect.makeWH(img.width.toFloat(), img.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
            s.makeImageSnapshot().use { it.toComposeImageBitmap() }
        }
    }
}.getOrNull()
