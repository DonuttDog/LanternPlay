package app.remoteplayer.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.Counted
import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.LibraryPreview
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.hoverScale
import app.remoteplayer.ui.art.BookShelf
import app.remoteplayer.ui.art.SongSleeve
import app.remoteplayer.ui.freshState
import app.remoteplayer.util.Format

/**
 * 一个库：上面是库里的真实画面（一大两小；小说是一格书架），下面直接写名字和数量，不另外套卡片。
 * 有新加的（[fresh]）时画面先放它们，下面写上新加了几个。
 * 私密的（[root] 为 null 或 [private]）只画图标，不去取里面的东西。
 */
@Composable
internal fun LibraryCard(modifier: Modifier, app: AppState, root: Root?, title: String, icon: ImageVector, counted: Counted?, private: Boolean, sub: String?, fresh: List<FreshGroup> = emptyList(), onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val usual by freshState(if (root == null || private) emptyList() else LibraryPreview.last(root), root?.key, private, counted?.let(LibraryPreview::countsOf)) {
        if (root != null && !private && counted != null) value = LibraryPreview.of(root, counted) { app.folders.byName(root, it) }
    }
    val picks = remember(fresh, usual) { Fresh.picks(fresh, usual) }
    Column(modifier.hoverScale(src).clickable(src, null, onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(src, ripple(), onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            when {
                private || root == null || picks.isEmpty() -> Icon(icon, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                picks.first().type == MediaType.BOOK -> BookShelf(picks.map { Format.stripExt(it.name) })
                picks.size < 3 -> Picture(app, root, picks.first(), Modifier.fillMaxSize())
                else -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Picture(app, root, picks[0], Modifier.weight(2f).fillMaxSize())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Picture(app, root, picks[1], Modifier.weight(1f).fillMaxSize())
                        Picture(app, root, picks[2], Modifier.weight(1f).fillMaxSize())
                    }
                }
            }
        }
        Text(title, Modifier.padding(top = Dimens.sm), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // 放不下时省略前面的总数，新加了几个一直看得到
        if (sub != null) Row {
            Text(sub, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Fresh.label(fresh)?.let {
                val dot = SpanStyle(MaterialTheme.colorScheme.onSurfaceVariant)
                Text(buildAnnotatedString { withStyle(dot) { append(" · ") }; append(it) }, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Picture(app: AppState, root: Root, p: LibraryPreview.Pick, modifier: Modifier) =
    if (p.type == MediaType.AUDIO) RemoteImage(app.api, app.api.coverUrl(root, p.path), modifier) { SongSleeve(Format.nameOf(Format.parentOf(p.path)).ifEmpty { p.name }, Modifier.fillMaxSize()) }
    else RemoteImage(app.api, app.api.thumbUrl(root, p.path), modifier)
