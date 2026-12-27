package app.remoteplayer.ui.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.ThinSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.novel.percent
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.ui.components.tag
import kotlin.math.roundToInt

@Composable
fun MenuTop(title: String, subtitle: String, marked: Boolean, onBack: () -> Unit, onSearch: () -> Unit, onMark: () -> Unit) {
    // 底下一条细线：盖在正文上时看得出是一条菜单，不是把字切断了
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBehind { drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .clickable(interactionSource = null, indication = null) {}
            .statusBarsPadding().padding(horizontal = Dimens.xs, vertical = Dimens.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back), tint = MaterialTheme.colorScheme.onSurface) }
        Column(Modifier.weight(1f).padding(horizontal = Dimens.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onSearch) { Icon(Icons.Rounded.Search, tr(MR.strings.search_in_this_book), tint = MaterialTheme.colorScheme.onSurface) }
        IconButton(onMark) {
            Icon(
                if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (marked) tr(MR.strings.remove_the_bookmark_on_this_page) else tr(MR.strings.bookmark_this_page),
                tint = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** 进度条拖的是本章的页；[page] 从 0 数。[onEncoding] 为 null 时没有编码可换；[listening] 是正在听这本书 */
@Composable
fun MenuBottom(
    page: Int, pages: Int, fraction: Float, hasPrev: Boolean, hasNext: Boolean, dark: Boolean,
    onPage: (Int) -> Unit, onChapter: (Int) -> Unit,
    onToc: () -> Unit, onStyle: () -> Unit, onNight: () -> Unit, onEncoding: (() -> Unit)?, onMore: () -> Unit,
    listening: Boolean, onListen: () -> Unit,
) {
    val r = Style.SHEET.dp
    // 拖动时只改数字，松手才翻过去
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.roundToInt() ?: page
    Column(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = r, topEnd = r))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(interactionSource = null, indication = null) {}
            .navigationBarsPadding().padding(start = Dimens.sm, end = Dimens.sm, top = Dimens.lg, bottom = Dimens.sm),
    ) {
        Row(Modifier.padding(horizontal = Dimens.md)) {
            Text(tr(MR.strings.page_of, shown + 1, pages), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tr(MR.strings.of_the_book, percent(fraction)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onChapter(-1) }, enabled = hasPrev) { Icon(Icons.Rounded.SkipPrevious, tr(MR.strings.previous_chapter)) }
            ThinSlider(
                dragging ?: page.toFloat(), { dragging = it }, Modifier.weight(1f).semantics { contentDescription = tr(MR.strings.position_in_this_chapter) },
                enabled = pages > 1, valueRange = 0f..(pages - 1).coerceAtLeast(1).toFloat(),
                onValueChangeFinished = { dragging?.let { onPage(it.roundToInt()) }; dragging = null },
            )
            IconButton({ onChapter(1) }, enabled = hasNext) { Icon(Icons.Rounded.SkipNext, tr(MR.strings.next_chapter)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = Dimens.xs)) {
            MenuButton(Icons.AutoMirrored.Rounded.FormatListBulleted, tr(MR.strings.contents), Modifier.weight(1f).tag("novel-toc"), onClick = onToc)
            MenuButton(Icons.Rounded.TextFields, tr(MR.strings.layout), Modifier.weight(1f), onClick = onStyle)
            MenuButton(Icons.Rounded.Headphones, tr(MR.strings.read_aloud), Modifier.weight(1f).tag("novel-listen"), on = listening, onClick = onListen)
            MenuButton(if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, if (dark) tr(MR.strings.day) else tr(MR.strings.night), Modifier.weight(1f), onClick = onNight)
            if (onEncoding != null) MenuButton(Icons.Rounded.Translate, tr(MR.strings.encoding), Modifier.weight(1f), onClick = onEncoding)
            MenuButton(Icons.Rounded.MoreHoriz, tr(MR.strings.more), Modifier.weight(1f).tag("novel-more"), onClick = onMore)
        }
    }
}

@Composable
private fun MenuButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(vertical = Dimens.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.padding(bottom = Dimens.xs).clip(Pill), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(Dimens.icon), tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
