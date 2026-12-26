package app.remoteplayer.ui.art

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.remoteplayer.novel.coverName
import app.remoteplayer.novel.coverText
import app.remoteplayer.novel.isVertical

// 没有图片的书和歌画成什么样。手机和电脑共用这个文件（两边各自编译，见两个 build.gradle.kts 的 shared-ui）

/** 布面、染纸的颜色，都压得比较沉，几十本排在一起也不花 */
private val cloths = longArrayOf(0xFF27414F, 0xFF7B3230, 0xFF47563F, 0xFF3A3A44, 0xFF8A5A33, 0xFF5B3A4B, 0xFF2F5A57, 0xFF6A5B45).map { Color(it) }
/** 平装书的浅色封面 */
private val papers = longArrayOf(0xFFE6E0D2, 0xFFCFD8D6, 0xFFE3C9A8, 0xFFD5CFDA, 0xFFC9D2BC).map { Color(it) }
private val ink = Color(0xFF26231F)
private val label = Color(0xFFF1EADB)
private val foil = Color(0xFFDCC491)

/** 按名字固定挑一个；[salt] 不同，挑的结果互不相干（颜色和装帧才不会总是成对出现） */
private fun pick(s: String, salt: Int, n: Int): Int {
    var h = (s.hashCode() + salt * 0x61C88647)
    h = (h xor (h ushr 16)) * 0x45D9F3B
    h = (h xor (h ushr 16)) * 0x45D9F3B
    return Math.floorMod(h xor (h ushr 16), n)
}
private fun clothOf(name: String) = cloths[pick(name, 1, cloths.size)]

/**
 * 没有封面图的书：按书名固定成一种装帧，书名照真书的样子印在上面。
 * 三种：线装书的题签、浅色平装、烫金布面。尺寸都按封面宽度算，缩小了还是同一张封面。
 */
@Composable
fun BookCover(title: String, modifier: Modifier = Modifier) {
    val kind = remember(title) { pick(title, 7, 3) }
    val cloth = remember(title) { clothOf(title) }
    val paper = remember(title) { papers[pick(title, 3, papers.size)] }
    val name = remember(title) { coverText(title) }
    val whole = remember(title) { coverName(title) }
    BoxWithConstraints(
        modifier.aspectRatio(0.71f).clip(RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 4.dp, bottomEnd = 4.dp))
            .background(if (kind == 1) paper else cloth).clearAndSetSemantics {},
    ) {
        val u = maxWidth / 100
        val han = isVertical(whole)
        when (kind) {
            0 -> if (han) {
                val line = minOf(u * 15, u * 100 / name.size)
                Box(Modifier.offset(u * 15, u * 11).background(label).padding(u * 1.5f).border(u * 0.7f, ink.copy(alpha = 0.55f)).padding(horizontal = u * 3, vertical = u * 4)) { Vertical(name, line, ink) }
            } else Box(Modifier.align(Alignment.TopCenter).padding(start = u * 6, top = u * 20).width(u * 74).background(label).padding(u * 1.5f).border(u * 0.7f, ink.copy(alpha = 0.55f)).padding(u * 5)) {
                Latin(whole, u, u * 11, ink, TextAlign.Center)
            }
            1 -> {
                Box(Modifier.offset(u * 42, u * 82).width(u * 78).aspectRatio(1f).background(cloth, CircleShape))
                Box(Modifier.padding(start = u * 15, top = u * 13, end = u * 8)) {
                    if (han) Blocks(name, if (name.size <= 4) u * 27 else u * 21, if (name.size <= 4) 2 else 3) else Latin(whole, u, u * 14, ink, TextAlign.Start)
                }
            }
            else -> {
                Box(Modifier.fillMaxSize().padding(start = u * 14, top = u * 8, end = u * 8, bottom = u * 8).border(u * 0.9f, foil.copy(alpha = 0.75f)).padding(u * 2.4f).border(u * 0.5f, foil.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    if (han) Vertical(name, minOf(u * 19, u * 96 / name.size), foil) else Box(Modifier.padding(u * 6)) { Latin(whole, u, u * 12, foil, TextAlign.Center) }
                }
            }
        }
        Hinge(u)
    }
}

/** 封面靠书脊那条压痕 */
@Composable
private fun BoxScope.Hinge(u: Dp) = Box(
    Modifier.align(Alignment.CenterStart).fillMaxHeight().width(u * 9).background(
        Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.22f), 0.45f to Color.White.copy(alpha = 0.06f), 0.7f to Color.Black.copy(alpha = 0.2f), 1f to Color.Transparent),
    ),
)

/** 竖排：中文字体自己的行高比 lineHeight 大，设了也压不下去，所以每个字占多高由外面定 */
@Composable
private fun Vertical(name: List<String>, line: Dp, color: Color) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    name.forEach { BasicText(it, Modifier.height(line).wrapContentHeight(unbounded = true), style = serif(line * 0.84f, color)) }
}

/** 大字横排，一行 [per] 个 */
@Composable
private fun Blocks(name: List<String>, line: Dp, per: Int) = Column {
    name.chunked(per).forEach { BasicText(it.joinToString(""), Modifier.height(line).wrapContentHeight(unbounded = true), style = serif(line * 0.88f, ink), softWrap = false, maxLines = 1) }
}

/** 西文和中英混排的书名横排；最长的单词放不下时整个缩小，不从单词中间断开 */
@Composable
private fun Latin(title: String, u: Dp, size: Dp, color: Color, align: TextAlign) {
    val longest = remember(title) { Regex("[A-Za-z0-9]+").findAll(title).maxOfOrNull { it.value.length } ?: 1 }
    val s = minOf(size, u * 62 / (longest * 0.6f))
    BasicText(title, style = serif(s, color).copy(textAlign = align, lineHeight = with(LocalDensity.current) { (s * 1.2f).toSp() }), maxLines = 5, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun serif(size: Dp, color: Color) = TextStyle(color, with(LocalDensity.current) { size.toSp() }, FontWeight.SemiBold, fontFamily = FontFamily.Serif)

/** 一格书架：把库里的几本书 [titles] 立着排开，书脊上印书名，放得下几本排几本 */
@Composable
fun BookShelf(titles: List<String>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier.fillMaxSize().clearAndSetSemantics {}) {
        val size0 = 11.5.dp
        var x = 12.dp.toPx()
        for (t in titles) {
            val w = (22 + pick(t, 5, 5) * 3).dp.toPx()
            if (x + w > size.width - 8.dp.toPx()) break
            val h = size.height * (0.76f + pick(t, 11, 5) * 0.04f)
            val top = size.height - h
            val pale = pick(t, 7, 3) == 1
            val back = if (pale) papers[pick(t, 3, papers.size)] else clothOf(t)
            val front = if (pale) ink else foil
            drawRoundRect(back, Offset(x, top), Size(w, h + 4.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            // 书脊是圆的：两边暗，中间略亮
            drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.28f)), x, x + w), Offset(x, top), Size(w, h))
            for (dy in listOf(7, 10)) drawRect(front.copy(alpha = 0.6f), Offset(x, top + dy.dp.toPx()), Size(w, 0.8.dp.toPx()))
            val room = h - 20.dp.toPx()
            val whole = coverName(t)
            if (isVertical(whole)) {
                val name = coverText(t)
                val line = minOf(size0.toPx() * 1.25f, room / name.size)
                name.forEachIndexed { i, c ->
                    val m = measurer.measure(c, TextStyle(front, (line / 1.22f).toSp(), FontWeight.SemiBold, fontFamily = FontFamily.Serif))
                    drawText(m, topLeft = Offset(x + (w - m.size.width) / 2, top + 14.dp.toPx() + line * i + (line - m.size.height) / 2))
                }
            } else {
                val m = measurer.measure(whole, TextStyle(front, size0.toSp(), FontWeight.SemiBold, fontFamily = FontFamily.Serif), TextOverflow.Ellipsis, false, 1, androidx.compose.ui.unit.Constraints(maxWidth = room.toInt().coerceAtLeast(1)))
                val from = Offset(x + (w + m.size.height) / 2, top + 14.dp.toPx())
                withTransform({ translate(from.x, from.y); rotate(90f, Offset.Zero) }) { drawText(m) }
            }
            x += w + 1.5.dp.toPx()
        }
    }
}

/** 没有封面图的歌：纸套里的一张唱片，颜色按名字固定 */
@Composable
fun SongSleeve(title: String, modifier: Modifier = Modifier) {
    val back = remember(title) { clothOf(title) }
    val center = remember(title) { papers[pick(title, 3, papers.size)] }
    Canvas(modifier.background(back)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension * 0.38f
        drawCircle(Color(0xFF17171A), r, c)
        for (i in 1..3) drawCircle(Color.White.copy(alpha = 0.09f), r * (0.5f + i * 0.13f), c, style = Stroke((size.minDimension * 0.006f).coerceAtLeast(0.5f)))
        drawCircle(center, r * 0.38f, c)
        drawCircle(Color(0xFF17171A), r * 0.06f, c)
    }
}

/** 没有封面图的歌，播放页背景用的颜色 */
fun sleeveColor(title: String): Color = clothOf(title)

/** 首页大图里没有画面的书和歌，用压暗的封面色铺底 */
fun backdropColor(title: String): Color = lerp(clothOf(title), Color.Black, 0.45f)
