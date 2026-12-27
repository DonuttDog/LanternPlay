package app.remoteplayer.ui.novel

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.remoteplayer.ui.ThinSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.remoteplayer.i18n.Lang
import app.remoteplayer.novel.snap
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.Style
import app.remoteplayer.ui.theme.Pill

/** 从底部升起的面板：不压暗正文，改了什么马上看得到 */
@Composable
fun Panel(modifier: Modifier = Modifier, maxHeight: Dp, content: @Composable ColumnScope.() -> Unit) {
    val r = Style.SHEET.dp
    Column(
        modifier.widthIn(max = 560.dp).fillMaxWidth()
            .clip(RoundedCornerShape(topStart = r, topEnd = r))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            // 点面板空白处不能算点正文
            .clickable(interactionSource = null, indication = null) {}
            .navigationBarsPadding().imePadding().heightIn(max = maxHeight).padding(top = Dimens.md),
    ) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).padding(bottom = Dimens.md).size(32.dp, 4.dp)
                .clip(Pill).background(MaterialTheme.colorScheme.outlineVariant),
        )
        content()
    }
}

/** 面板标题，右边可以放一个文字按钮 */
@Composable
fun PanelTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 20.dp, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (action != null) TextButton(onAction) { Text(action, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** 几选一的分段按钮，选中的那格亮一层。这里只是换一页看，不用灯的颜色 */
@Composable
fun Segments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val lit = MaterialTheme.colorScheme.run { onSurface.copy(alpha = 0.16f).compositeOver(surfaceContainerHigh) }
            val bg by animateColorAsState(if (on) lit else lit.copy(alpha = 0f), label = "seg")
            Box(
                Modifier.weight(1f).heightIn(min = 38.dp).clip(MaterialTheme.shapes.small).background(bg).selectable(on, role = Role.Tab) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).clip(MaterialTheme.shapes.small)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = if (Lang.wide) 8.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = style, maxLines = if (Lang.wide) 2 else 1, textAlign = TextAlign.Center, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 一行：左边名字，右边几个选项 */
@Composable
fun <T> ChoiceRow(label: String, options: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit) {
    LabeledRow(label, above = true) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            options.forEach { o -> Choice(title(o), o == selected, Modifier.weight(1f)) { onSelect(o) } }
        }
    }
}

/** 左边名字，右边内容。英文放不下：左边放宽，[above] 的（几个选项挤一行）名字改放上面 */
@Composable
fun LabeledRow(label: String, above: Boolean = false, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    if (above && Lang.wide) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = Dimens.sm)) {
            Text(label, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, content = content)
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.width(if (Lang.wide) 88.dp else 52.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

/** 滑块一行；按 [step] 一档一档走，数字对得齐 */
@Composable
fun ValueSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float, text: (Float) -> String, onChange: (Float) -> Unit) {
    LabeledRow(label) {
        ThinSlider(
            value.coerceIn(range), { v -> snap(v, range, step).let { if (it != value) onChange(it) } },
            Modifier.weight(1f).semantics { contentDescription = label; stateDescription = text(value) }, valueRange = range,
        )
        Text(text(value), Modifier.width(48.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
    }
}
