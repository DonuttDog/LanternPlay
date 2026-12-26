package app.remoteplayer.desktop.ui.novel

import app.remoteplayer.desktop.novel.ink
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.novel.DeskFonts
import app.remoteplayer.desktop.storage.DESK_NOVEL_STYLE
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.novel.NovelLook
import app.remoteplayer.novel.NovelStyle
import app.remoteplayer.novel.NovelTap
import app.remoteplayer.novel.NovelTurn
import app.remoteplayer.novel.PageInfo
import app.remoteplayer.novel.Paper
import app.remoteplayer.novel.Papers
import app.remoteplayer.novel.argb
import app.remoteplayer.ui.Palette
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 排版、主题、翻页三页；改了立即生效，正文就在左边看得到 */
@Composable
internal fun ColumnScope.StylePanel(
    style: NovelStyle, look: NovelLook, pages: Int, night: Boolean,
    onStyle: (NovelStyle) -> Unit, onLook: (NovelLook) -> Unit, onPages: (Int) -> Unit, onFonts: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var custom by remember { mutableStateOf(false) }
    Segments(listOf("排版", "主题", "翻页"), tab, Modifier.padding(horizontal = Dimens.lg)) { tab = it; custom = false }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = Dimens.sm, bottom = Dimens.md)) {
        when {
            tab == 0 -> TypeTab(style, onStyle, onFonts)
            tab == 1 && custom -> CustomPaper(look, onLook) { custom = false }
            tab == 1 -> PaperTab(look, night, onLook) { custom = true }
            else -> TurnTab(look, pages, onLook, onPages)
        }
    }
}

@Composable
private fun TypeTab(s: NovelStyle, set: (NovelStyle) -> Unit, onFonts: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    LabeledRow("字号") {
        Row(
            Modifier.weight(1f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable fun step(label: String, name: String, by: Int) = Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clickable(role = Role.Button) { set(s.copy(fontSp = (s.fontSp + by).coerceIn(FONT_RANGE))) }.semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = if (by < 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge) }
            step("A−", "字小一点", -1)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("${s.fontSp.roundToInt()}", style = MaterialTheme.typography.titleMedium) }
            step("A+", "字大一点", 1)
        }
    }
    LabeledRow("字体") {
        Flow(Modifier.weight(1f)) {
            val short = listOf("宋体" to NovelStyle.SERIF, "黑体" to NovelStyle.SANS) + DeskFonts.common
            short.forEach { (title, name) -> Choice(title, s.font == name) { set(s.copy(font = name)) } }
            if (short.none { it.second == s.font }) Choice(s.font, true, onClick = onFonts)
            Choice("更多…", false, onClick = onFonts)
        }
    }
    ValueSlider("行距", s.lineSpacing, 1f..2.5f, 0.05f, ::two) { set(s.copy(lineSpacing = it)) }
    ValueSlider("段距", s.paragraphSpacing, 0f..2f, 0.1f, ::one) { set(s.copy(paragraphSpacing = it)) }
    ValueSlider("页边距", s.marginHorizontalDp.toFloat(), 0f..160f, 4f, ::whole) { set(s.copy(marginHorizontalDp = it.roundToInt())) }
    Row(Modifier.fillMaxWidth().clickable { more = !more }.heightIn(min = 44.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (more) "收起" else "字距、上下边、缩进、对齐、标题", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (more) {
        ValueSlider("字距", s.letterSpacing, 0f..0.3f, 0.01f, ::two) { set(s.copy(letterSpacing = it)) }
        ValueSlider("上下边", s.marginVerticalDp.toFloat(), 0f..96f, 4f, ::whole) { set(s.copy(marginVerticalDp = it.roundToInt())) }
        ValueSlider("标题", s.titleScale, 1f..2f, 0.1f, ::one) { set(s.copy(titleScale = it)) }
        ChoiceRow("缩进", listOf(0, 1, 2), s.indent, { if (it == 0) "不缩进" else "$it 字" }) { set(s.copy(indent = it)) }
        ToggleRow("两端对齐", s.justify) { set(s.copy(justify = it)) }
        ToggleRow("正文加粗", s.bold) { set(s.copy(bold = it)) }
        QuietText({ set(DESK_NOVEL_STYLE.copy(font = s.font)) }, Modifier.padding(horizontal = Dimens.sm)) { Text("恢复默认排版") }
    }
}

internal val FONT_RANGE = 12f..48f

/** 这台电脑上装着的全部字体 */
@Composable
internal fun FontPanel(style: NovelStyle, onStyle: (NovelStyle) -> Unit) {
    var filter by remember { mutableStateOf("") }
    val all by produceState<List<String>?>(null) { value = withContext(Dispatchers.IO) { DeskFonts.installed } }
    val shown = all.orEmpty().filter { it.contains(filter.trim(), ignoreCase = true) }
    OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.lg), placeholder = { Text("找字体") }, singleLine = true)
    if (all != null && shown.isEmpty()) PanelHint("没有找到")
    val list = rememberLazyListState()
    Box {
        LazyColumn(state = list, contentPadding = PaddingValues(start = 10.dp, end = 14.dp, top = Dimens.sm, bottom = Dimens.lg)) {
            items(shown, key = { it }) { f ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).selectable(f == style.font, role = Role.RadioButton) { onStyle(style.copy(font = f)) }.heightIn(min = 40.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(f, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (f == style.font) Icon(Icons.Rounded.Check, "正在用", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        ListBar(list)
    }
}

@Composable
private fun PaperTab(look: NovelLook, night: Boolean, set: (NovelLook) -> Unit, onCustom: () -> Unit) {
    val custom = Papers.custom(look.customBack.argb(), look.customText.argb())
    @Composable fun row(title: String, papers: List<Paper>, selected: String, isNight: Boolean) {
        Text(title, Modifier.padding(horizontal = 20.dp, vertical = Dimens.sm), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
            val own = if (selected == Papers.CUSTOM) listOf(custom) else emptyList()
            (papers + own).forEach { p ->
                Swatch(p, p.id == selected, night == isNight, Modifier.weight(1f)) {
                    // 点哪一行就切到哪边，马上看得到
                    if (p.id == Papers.CUSTOM && p.id == selected && night == isNight) onCustom()
                    else set((if (isNight) look.copy(nightTheme = p.id) else look.copy(dayTheme = p.id)).copy(night = isNight, followApp = look.followApp && night == isNight))
                }
            }
            if (isNight) Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onCustom), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().height(52.dp).clip(MaterialTheme.shapes.medium).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text("自定义", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    row("白天", Papers.day, look.dayTheme.ifEmpty { Papers.day[0].id }, false)
    row("夜间", Papers.night, look.nightTheme.ifEmpty { Papers.night[0].id }, true)
    Spacer(Modifier.height(Dimens.sm))
    ToggleRow("跟着播放器的深浅切换", look.followApp) { set(look.copy(followApp = it, night = night)) }
}

@Composable
private fun Swatch(p: Paper, selected: Boolean, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Column(modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        val edge = when {
            selected && active -> BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary)
            selected -> BorderStroke(2.dp, MaterialTheme.colorScheme.outline)
            else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        }
        Box(Modifier.fillMaxWidth().height(52.dp).clip(shape).background(p.background).border(edge, shape), contentAlignment = Alignment.Center) {
            Text("文", color = p.ink, style = MaterialTheme.typography.titleLarge)
        }
        Text(
            p.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 自己调底色和字色；深的归夜间、浅的归白天 */
@Composable
private fun CustomPaper(look: NovelLook, set: (NovelLook) -> Unit, onDone: () -> Unit) {
    var ink by remember { mutableStateOf(false) }
    fun apply(back: Long, text: Long) {
        val dark = Papers.custom(back, text).dark
        set(
            look.copy(
                customBack = back.toInt(), customText = text.toInt(), night = dark, followApp = false,
                nightTheme = if (dark) Papers.CUSTOM else look.nightTheme.takeIf { it != Papers.CUSTOM }.orEmpty(),
                dayTheme = if (!dark) Papers.CUSTOM else look.dayTheme.takeIf { it != Papers.CUSTOM }.orEmpty(),
            ),
        )
    }
    val back = look.customBack.argb()
    val text = look.customText.argb()
    Row(Modifier.padding(horizontal = Dimens.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
        Choice("底色", !ink) { ink = false }
        Choice("字色", ink) { ink = true }
        Spacer(Modifier.weight(1f))
        TextButton(onDone) { Text("好了") }
    }
    // 灰色没有色相，滑块的位置要自己记着，不然调到灰就跳回红色
    val start = remember(ink) { Palette.hsl(if (ink) text else back) }
    var h by remember(ink) { mutableStateOf(start.first.toFloat()) }
    var s by remember(ink) { mutableStateOf(start.second.toFloat()) }
    var l by remember(ink) { mutableStateOf(start.third.toFloat()) }
    fun push() { Palette.fromHsl(h.toDouble(), s.toDouble(), l.toDouble()).let { if (ink) apply(back, it) else apply(it, text) } }
    ValueSlider("颜色", h * 360, 0f..360f, 2f, ::whole) { h = it / 360; push() }
    ValueSlider("浓淡", s * 100, 0f..100f, 1f, ::whole) { s = it / 100; push() }
    ValueSlider("明暗", l * 100, 0f..100f, 1f, ::whole) { l = it / 100; push() }
    val close = Papers.contrast(back, text) < 4.5
    Text(
        if (close) "字和底太接近，看久了会累" else "深的底色算夜间，浅的算白天", Modifier.padding(horizontal = 20.dp, vertical = Dimens.sm),
        style = MaterialTheme.typography.bodySmall, color = if (close) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TurnTab(look: NovelLook, pages: Int, set: (NovelLook) -> Unit, onPages: (Int) -> Unit) {
    ChoiceRow("显示", listOf(0, 1, 2), pages, { when (it) { 0 -> "看窗口宽窄"; 1 -> "一页"; else -> "两页" } }, onPages)
    ChoiceRow("动画", NovelTurn.entries - NovelTurn.CURL, look.turn.takeIf { it != NovelTurn.CURL } ?: NovelTurn.SLIDE, { when (it) { NovelTurn.COVER -> "覆盖"; NovelTurn.NONE -> "无"; else -> "滑动" } }) { set(look.copy(turn = it)) }
    ChoiceRow("点两侧", NovelTap.entries, look.tap, { if (it == NovelTap.SIDES) "左退右进" else "都往后翻" }) { set(look.copy(tap = it)) }
    val (hl, hr) = PageInfo.parse(look.header, PageInfo.HEADER)
    val (fl, fr) = PageInfo.parse(look.footer, PageInfo.FOOTER)
    InfoRow("页眉", hl, hr) { a, b -> set(look.copy(header = "${a.name},${b.name}")) }
    InfoRow("页脚", fl, fr) { a, b -> set(look.copy(footer = "${a.name},${b.name}")) }
    Text(
        "页眉和页脚在全屏时显示。\n滚轮、方向键、空格都能翻页，全部快捷键按 F1 看。", Modifier.padding(horizontal = 20.dp, vertical = Dimens.sm),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun InfoRow(label: String, left: PageInfo, right: PageInfo, set: (PageInfo, PageInfo) -> Unit) {
    // 电脑上只显示时间，不显示电量
    fun name(i: PageInfo) = if (i == PageInfo.CLOCK) "时间" else i.title
    @Composable fun pick(now: PageInfo, modifier: Modifier, onPick: (PageInfo) -> Unit) = Box(modifier) {
        var open by remember { mutableStateOf(false) }
        Choice(name(now), false, Modifier.fillMaxWidth()) { open = true }
        DropdownMenu(open, { open = false }) { PageInfo.entries.forEach { i -> DropdownMenuItem({ Text(name(i)) }, { open = false; onPick(i) }) } }
    }
    LabeledRow(label) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            pick(left, Modifier.weight(1f)) { set(it, right) }
            pick(right, Modifier.weight(1f)) { set(left, it) }
        }
    }
}

private fun whole(v: Float) = "${v.roundToInt()}"
private fun one(v: Float) = String.format(java.util.Locale.US, "%.1f", v)
private fun two(v: Float) = String.format(java.util.Locale.US, "%.2f", v)
