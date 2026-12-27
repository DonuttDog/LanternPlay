package app.remoteplayer.ui.novel

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.ThinSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.remoteplayer.novel.NovelFonts
import app.remoteplayer.novel.NovelLook
import app.remoteplayer.novel.NovelStyle
import app.remoteplayer.novel.NovelTap
import app.remoteplayer.novel.NovelTurn
import app.remoteplayer.novel.PageInfo
import app.remoteplayer.novel.Paper
import app.remoteplayer.novel.Papers
import app.remoteplayer.novel.argb
import app.remoteplayer.ui.Palette
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.theme.Dimens
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 排版、主题、翻页三页；改了立即生效，正文就在上面看得到 */
@Composable
fun ColumnScope.StyleContent(
    style: NovelStyle, look: NovelLook, night: Boolean, startTab: Int,
    onStyle: (NovelStyle) -> Unit, onLook: (NovelLook) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    var custom by rememberSaveable { mutableStateOf(false) }
    Segments(listOf(tr(MR.strings.layout), tr(MR.strings.theme), tr(MR.strings.page_turning)), tab, Modifier.padding(horizontal = Dimens.lg)) { tab = it; custom = false }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = Dimens.sm, bottom = Dimens.md)) {
        when {
            tab == 0 -> TypeTab(style, onStyle)
            tab == 1 && custom -> CustomPaper(look, onLook) { custom = false }
            tab == 1 -> PaperTab(look, night, onLook) { custom = true }
            else -> TurnTab(look, onLook)
        }
    }
}

@Composable
private fun TypeTab(s: NovelStyle, set: (NovelStyle) -> Unit) {
    var more by rememberSaveable { mutableStateOf(false) }
    LabeledRow(tr(MR.strings.text_size)) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable fun step(label: String, name: String, by: Int) = Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) { set(s.copy(fontSp = (s.fontSp + by).coerceIn(12f, 40f))) }.semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = if (by < 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge) }
            step("A−", tr(MR.strings.smaller_text), -1)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("${s.fontSp.roundToInt()}", style = MaterialTheme.typography.titleMedium) }
            step("A+", tr(MR.strings.larger_text), 1)
        }
    }
    FontRow(s, set)
    ValueSlider(tr(MR.strings.line_spacing), s.lineSpacing, 1f..2.5f, 0.05f, ::two) { set(s.copy(lineSpacing = it)) }
    ValueSlider(tr(MR.strings.paragraphs), s.paragraphSpacing, 0f..2f, 0.1f, ::one) { set(s.copy(paragraphSpacing = it)) }
    ValueSlider(tr(MR.strings.side_margins), s.marginHorizontalDp.toFloat(), 0f..64f, 2f, ::whole) { set(s.copy(marginHorizontalDp = it.roundToInt())) }
    Row(
        Modifier.fillMaxWidth().clickable { more = !more }.heightIn(min = 48.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (more) tr(MR.strings.collapse) else tr(MR.strings.letter_spacing_top_and_bottom_margins), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(if (more) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (more) {
        ValueSlider(tr(MR.strings.letter_spacing), s.letterSpacing, 0f..0.3f, 0.01f, ::two) { set(s.copy(letterSpacing = it)) }
        ValueSlider(tr(MR.strings.top_bottom), s.marginVerticalDp.toFloat(), 0f..64f, 2f, ::whole) { set(s.copy(marginVerticalDp = it.roundToInt())) }
        ValueSlider(tr(MR.strings.headings), s.titleScale, 1f..2f, 0.1f, ::one) { set(s.copy(titleScale = it)) }
        ChoiceRow(tr(MR.strings.indent), listOf(0, 1, 2), s.indent, { if (it == 0) tr(MR.strings.none_2) else trn(MR.plurals.characters, it, it) }) { set(s.copy(indent = it)) }
        ToggleRow(tr(MR.strings.justify), s.justify) { set(s.copy(justify = it)) }
        ToggleRow(tr(MR.strings.bold_text), s.bold) { set(s.copy(bold = it)) }
        // 字体是用户自己导入的，恢复时留着
        TextButton({ set(NovelStyle(font = s.font)) }, Modifier.padding(horizontal = Dimens.sm)) { Text(tr(MR.strings.restore_default_layout)) }
    }
}

@Composable
private fun FontRow(s: NovelStyle, set: (NovelStyle) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var fonts by remember { mutableStateOf(NovelFonts.list(ctx)) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val name = NovelFonts.import(ctx, uri)
                fonts = NovelFonts.list(ctx)
                set(s.copy(font = name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppMessages.show(tr(MR.strings.couldnt_import, e.message))
            }
        }
    }
    LabeledRow(tr(MR.strings.font)) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            Choice(tr(MR.strings.serif), s.font == NovelStyle.SERIF, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif)) { set(s.copy(font = NovelStyle.SERIF)) }
            Choice(tr(MR.strings.sans_serif), s.font == NovelStyle.SANS) { set(s.copy(font = NovelStyle.SANS)) }
            fonts.forEach { f ->
                Box {
                    // 正在用的再点一下，可以删掉
                    Choice(f.substringBeforeLast('.'), s.font == f) { if (s.font == f) menuFor = f else set(s.copy(font = f)) }
                    DropdownMenu(menuFor == f, { menuFor = null }) {
                        DropdownMenuItem({ Text(tr(MR.strings.delete_this_font)) }, {
                            menuFor = null
                            set(s.copy(font = NovelStyle.SERIF))
                            NovelFonts.delete(ctx, f)
                            fonts = NovelFonts.list(ctx)
                        })
                    }
                }
            }
            Choice(tr(MR.strings.import_font), false) { picker.launch(arrayOf("*/*")) }
        }
    }
}

@Composable
private fun PaperTab(look: NovelLook, night: Boolean, set: (NovelLook) -> Unit, onCustom: () -> Unit) {
    val custom = Papers.custom(look.customBack.argb(), look.customText.argb())
    val day = look.dayTheme.ifEmpty { Papers.day[0].id }
    val dark = look.nightTheme.ifEmpty { Papers.night[0].id }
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
            if (isNight) Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onCustom),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.fillMaxWidth().height(60.dp).clip(MaterialTheme.shapes.medium).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(tr(MR.strings.custom), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    row(tr(MR.strings.day), Papers.day, day, false)
    row(tr(MR.strings.night), Papers.night, dark, true)
    Spacer(Modifier.height(Dimens.sm))
    ToggleRow(tr(MR.strings.follow_the_apps_light_or_dark_theme), look.followApp) { set(look.copy(followApp = it, night = night)) }
    LabeledRow(tr(MR.strings.brightness_2)) {
        val auto = look.brightness < 0
        ThinSlider(
            if (auto) 0.5f else look.brightness, { set(look.copy(brightness = it.coerceIn(0.01f, 1f))) },
            Modifier.weight(1f).semantics { contentDescription = tr(MR.strings.brightness_2) }, valueRange = 0.01f..1f,
        )
        Choice(tr(MR.strings.auto), auto, Modifier.padding(start = Dimens.md)) { set(look.copy(brightness = if (auto) 0.5f else -1f)) }
    }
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
        Box(Modifier.fillMaxWidth().height(60.dp).clip(shape).background(p.background).border(edge, shape), contentAlignment = Alignment.Center) {
            Text(tr(MR.strings.aa), color = p.ink, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Serif)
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
    var ink by rememberSaveable { mutableStateOf(false) }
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
        Choice(tr(MR.strings.background_2), !ink) { ink = false }
        Choice(tr(MR.strings.text_5), ink) { ink = true }
        Spacer(Modifier.weight(1f))
        TextButton(onDone) { Text(tr(MR.strings.done_2)) }
    }
    // 灰色没有色相，滑块的位置要自己记着，不然调到灰就跳回红色
    val start = remember(ink) { Palette.hsl(if (ink) text else back) }
    var h by remember(ink) { mutableStateOf(start.first.toFloat()) }
    var s by remember(ink) { mutableStateOf(start.second.toFloat()) }
    var l by remember(ink) { mutableStateOf(start.third.toFloat()) }
    fun push() { Palette.fromHsl(h.toDouble(), s.toDouble(), l.toDouble()).let { if (ink) apply(back, it) else apply(it, text) } }
    ValueSlider(tr(MR.strings.hue), h * 360, 0f..360f, 2f, ::whole) { h = it / 360; push() }
    ValueSlider(tr(MR.strings.saturation), s * 100, 0f..100f, 1f, ::whole) { s = it / 100; push() }
    ValueSlider(tr(MR.strings.lightness), l * 100, 0f..100f, 1f, ::whole) { l = it / 100; push() }
    Text(
        if (Papers.contrast(back, text) < 4.5) tr(MR.strings.the_text_and_background_are_too_similar) else tr(MR.strings.dark_backgrounds_are_used_at_night),
        Modifier.padding(horizontal = 20.dp, vertical = Dimens.sm), style = MaterialTheme.typography.bodySmall,
        color = if (Papers.contrast(back, text) < 4.5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TurnTab(look: NovelLook, set: (NovelLook) -> Unit) {
    ChoiceRow(tr(MR.strings.animation), NovelTurn.entries, look.turn, { when (it) { NovelTurn.CURL -> tr(MR.strings.page_curl); NovelTurn.SLIDE -> tr(MR.strings.slide); NovelTurn.COVER -> tr(MR.strings.cover); NovelTurn.NONE -> tr(MR.strings.none) } }) { set(look.copy(turn = it)) }
    ChoiceRow(tr(MR.strings.tapping_sides), NovelTap.entries, look.tap, { if (it == NovelTap.SIDES) tr(MR.strings.left_back_right_forward) else tr(MR.strings.both_forward) }) { set(look.copy(tap = it)) }
    ToggleRow(tr(MR.strings.turn_pages_with_the_volume_keys), look.volumeKeys) { set(look.copy(volumeKeys = it)) }
    ToggleRow(tr(MR.strings.slide_along_the_left_edge_to_change), look.edgeBrightness) { set(look.copy(edgeBrightness = it)) }
    ToggleRow(tr(MR.strings.keep_the_screen_on_while_reading), look.keepAwake) { set(look.copy(keepAwake = it)) }
    val (hl, hr) = PageInfo.parse(look.header, PageInfo.HEADER)
    val (fl, fr) = PageInfo.parse(look.footer, PageInfo.FOOTER)
    InfoRow(tr(MR.strings.header), hl, hr) { a, b -> set(look.copy(header = "${a.name},${b.name}")) }
    InfoRow(tr(MR.strings.footer), fl, fr) { a, b -> set(look.copy(footer = "${a.name},${b.name}")) }
}

@Composable
private fun InfoRow(label: String, left: PageInfo, right: PageInfo, set: (PageInfo, PageInfo) -> Unit) {
    @Composable fun pick(name: String, now: PageInfo, modifier: Modifier, onPick: (PageInfo) -> Unit) = Box(modifier) {
        var open by remember { mutableStateOf(false) }
        Choice(now.title, false, Modifier.fillMaxWidth()) { open = true }
        DropdownMenu(open, { open = false }) { PageInfo.entries.forEach { i -> DropdownMenuItem({ Text(i.title) }, { open = false; onPick(i) }) } }
    }
    LabeledRow(label, above = true) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            pick(tr(MR.strings.left_2), left, Modifier.weight(1f)) { set(it, right) }
            pick(tr(MR.strings.right), right, Modifier.weight(1f)) { set(left, it) }
        }
    }
}

@Composable
private fun ToggleRow(title: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { set(!on) }.heightIn(min = 52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(on, null)
    }
}

private fun whole(v: Float) = "${v.roundToInt()}"
private fun one(v: Float) = String.format(java.util.Locale.US, "%.1f", v)
private fun two(v: Float) = String.format(java.util.Locale.US, "%.2f", v)
