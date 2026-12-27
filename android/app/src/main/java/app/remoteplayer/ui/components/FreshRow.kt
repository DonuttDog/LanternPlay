package app.remoteplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.remoteplayer.data.Fresh
import app.remoteplayer.data.FreshGroup
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.theme.Dimens

/** 媒体库里最上面的「新加的」一排，和首页的「继续」一个样子 */
@Composable
fun FreshRow(root: Root, items: List<FreshGroup>, modifier: Modifier = Modifier, onClear: () -> Unit, onOpen: (FreshGroup) -> Unit, onMenu: (FreshGroup) -> Unit) = Column(modifier.tag("fresh")) {
    SectionHeader(tr(MR.strings.new__2), actionLabel = tr(MR.strings.mark_all_as_seen), onAction = onClear)
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
        items(items, key = { it.first }) { g ->
            ItemCard(Fresh.card(root, g), Fresh.note(g), Modifier.width(widthAt(CONTINUE_HEIGHT, g.type)), onClick = { onOpen(g) }) { onMenu(g) }
        }
    }
}
