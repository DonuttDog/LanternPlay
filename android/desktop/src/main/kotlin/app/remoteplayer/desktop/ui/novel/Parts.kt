package app.remoteplayer.desktop.ui.novel

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.remoteplayer.ui.ThinSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.LocalDark
import app.remoteplayer.desktop.ui.theme.schemeOf
import app.remoteplayer.i18n.Lang
import app.remoteplayer.novel.PageInfo
import app.remoteplayer.novel.Paper
import app.remoteplayer.novel.ReaderPage
import app.remoteplayer.novel.percent
import app.remoteplayer.novel.snap
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

// 阅读页和书架共用的小部件

val Paper.background get() = Color(seeds.bg)
val Paper.faint get() = Color(faintInk)

/** 阅读页里的一切都用纸的颜色；圆角、字重、动画和播放器一样 */
@Composable
fun NovelTheme(paper: Paper, content: @Composable () -> Unit) {
    val scheme = remember(paper) { schemeOf(paper.seeds, paper.dark) }
    MaterialTheme(colorScheme = scheme, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) {
        CompositionLocalProvider(
            LocalDark provides paper.dark, androidx.compose.material3.LocalContentColor provides scheme.onSurface,
            androidx.compose.foundation.LocalScrollbarStyle provides defaultScrollbarStyle().copy(unhoverColor = scheme.onSurface.copy(alpha = 0.2f), hoverColor = scheme.onSurface.copy(alpha = 0.45f)),
            content = content,
        )
    }
}

// ---- 页眉页脚 ----

internal val INFO_HEIGHT = 32.dp

/** 现在几点；整分时更新一次 */
@Composable
internal fun clock(): String {
    val text by produceState("") {
        while (true) {
            value = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    return text
}

/** 本章第几页；一次显示两页时写成「3-4 / 12」 */
internal fun pageText(first: ReaderPage, last: ReaderPage) =
    (if (last.index > first.index) "${first.index + 1}-${last.index + 1}" else "${first.index + 1}") + " / ${first.count}"

@Composable
internal fun InfoLine(first: ReaderPage?, last: ReaderPage?, title: String, left: PageInfo, right: PageInfo, clock: String, color: Color, modifier: Modifier) {
    fun text(i: PageInfo) = when (i) {
        PageInfo.NONE -> ""
        PageInfo.CHAPTER -> first?.chapterTitle?.ifEmpty { title }.orEmpty()
        PageInfo.TITLE -> title
        PageInfo.PAGE -> if (first != null && last != null) pageText(first, last) else ""
        PageInfo.PROGRESS -> last?.let { percent(it.progress) }.orEmpty()
        PageInfo.CLOCK -> clock
    }
    Row(modifier.fillMaxWidth().height(INFO_HEIGHT), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
        Text(text(left), Modifier.weight(1f), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text(right), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
    }
}

// ---- 面板里的 ----

/** 几选一的分段按钮，选中的是一颗实心胶囊 */
@Composable
internal fun Segments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(4.dp)) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = 32.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 36.dp).clip(MaterialTheme.shapes.small)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = if (Lang.wide) 8.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.typography.bodyMedium, maxLines = if (Lang.wide) 2 else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 左边名字，右边内容。英文放不下：左边放宽，[above] 的（几个选项挤一行）名字改放上面 */
@Composable
internal fun LabeledRow(label: String, above: Boolean = false, content: @Composable RowScope.() -> Unit) {
    if (above && Lang.wide) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = Dimens.sm)) {
            Text(label, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, content = content)
        }
        return
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(if (Lang.wide) 88.dp else 56.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** 一行：左边名字，右边几个选项 */
@Composable
internal fun <T> ChoiceRow(label: String, options: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit) = LabeledRow(label, above = true) {
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
        options.forEach { o -> Choice(title(o), o == selected, Modifier.weight(1f)) { onSelect(o) } }
    }
}

/** 滑块一行；按 [step] 一档一档走，数字对得齐 */
@Composable
internal fun ValueSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float, text: (Float) -> String, onChange: (Float) -> Unit) = LabeledRow(label) {
    ThinSlider(
        value.coerceIn(range), { v -> snap(v, range, step).let { if (it != value) onChange(it) } },
        Modifier.weight(1f).semantics { contentDescription = label; stateDescription = text(value) }, valueRange = range,
    )
    Text(text(value), Modifier.width(48.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
}

@Composable
internal fun ToggleRow(title: String, on: Boolean, summary: String? = null, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { set(!on) }.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }
}

@Composable
internal fun PanelHint(text: String) = Text(
    text, Modifier.fillMaxWidth().padding(Dimens.xxl), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
)

/** 长列表右边的滚动条，上千章的书靠它快速拖 */
@Composable
internal fun BoxScope.ListBar(state: LazyListState) = VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp))
