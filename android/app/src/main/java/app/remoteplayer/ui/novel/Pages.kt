package app.remoteplayer.ui.novel

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.BreakIterator
import android.os.BatteryManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.remoteplayer.i18n.*
import app.remoteplayer.novel.NovelReader
import app.remoteplayer.novel.PageInfo
import app.remoteplayer.novel.ReaderPage
import app.remoteplayer.novel.TextSpot
import app.remoteplayer.novel.percent
import app.remoteplayer.novel.ruleLike
import app.remoteplayer.ui.ThinSlider
import app.remoteplayer.ui.components.tag
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Notice
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

// ---- 页眉页脚 ----

/** 时间和电量；时间整分更新，电量和充电状态一变就更新 */
@Composable
internal fun clock(): String {
    val ctx = LocalContext.current
    val time by produceState("") {
        while (true) {
            value = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    val battery by produceState("") {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                value = batteryText(
                    i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), i.getIntExtra(BatteryManager.EXTRA_SCALE, 100),
                    i.getIntExtra(BatteryManager.EXTRA_STATUS, 0), i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                )
            }
        }
        // 这个广播注册时马上会收到一次现在的状态
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitDispose { ctx.unregisterReceiver(receiver) }
    }
    return if (battery.isEmpty()) time else "$time　$battery" // 不翻：只有一个空格
}

/** 「87%」「87% 充电中」「100% 已充满」；读不到电量时为空 */
internal fun batteryText(level: Int, scale: Int, status: Int, plugged: Boolean): String {
    if (level < 0 || scale <= 0) return ""
    val left = "${level * 100 / scale}%"
    return when {
        status == BatteryManager.BATTERY_STATUS_CHARGING -> tr(MR.strings.charging, left)
        status == BatteryManager.BATTERY_STATUS_FULL && plugged -> tr(MR.strings.full, left)
        else -> left
    }
}

@Composable
internal fun InfoLine(page: ReaderPage?, title: String, left: PageInfo, right: PageInfo, clock: String, color: Color) {
    fun text(i: PageInfo) = when (i) {
        PageInfo.NONE -> ""
        PageInfo.CHAPTER -> page?.chapterTitle?.ifEmpty { title }.orEmpty()
        PageInfo.TITLE -> title
        PageInfo.PAGE -> page?.let { "${it.index + 1} / ${it.count}" }.orEmpty()
        PageInfo.PROGRESS -> page?.let { percent(it.progress) }.orEmpty()
        PageInfo.CLOCK -> clock
    }
    Row(Modifier.fillMaxWidth().height(INFO_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        // 章名可能很长，让短的那边先占位置
        Text(text(left), Modifier.weight(1f).padding(end = Dimens.md), color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text(right), if (right == PageInfo.CHAPTER || right == PageInfo.TITLE) Modifier.weight(1f) else Modifier,
            color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
        )
    }
}

// ---- 整页的：目录、章节规则 ----

@Composable
internal fun PageTitle(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.xs, vertical = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back)) }
        Text(title, Modifier.weight(1f).padding(horizontal = Dimens.xs), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

@Composable
internal fun ColumnScope.TocPage(reader: NovelReader, onBack: () -> Unit, onRules: () -> Unit, onOpen: (TextSpot) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shown = remember(reader.chapters) { reader.chapters.withIndex().filter { !it.value.hidden } }
    PageTitle(reader.title, onBack)
    Segments(listOf(tr(MR.strings.contents_2, shown.size), tr(MR.strings.bookmarks, reader.bookmarks.size)), tab, Modifier.padding(horizontal = Dimens.lg)) { tab = it }
    if (tab == 0) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (reader.rule != null) tr(MR.strings.using_the_rule_you_chose) else if (reader.ownContents) NovelReader.OWN_CONTENTS else reader.autoRule?.let { tr(MR.strings.detected_2, it.title) } ?: tr(MR.strings.no_chapters_found),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            TextButton(onRules) { Text(if (shown.isEmpty()) tr(MR.strings.write_a_rule) else tr(MR.strings.wrong_chapters), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (shown.isEmpty()) Hint(tr(MR.strings.this_book_is_split_by_length_and_reads))
        else TocList(shown.map { TocEntry(it.value.title, it.value.progress) }, shown.indexOfFirst { it.index == reader.chapter }) { onOpen(TextSpot(shown[it].value.paragraph, 0)) }
    } else if (reader.bookmarks.isEmpty()) Hint(tr(MR.strings.no_bookmarks_yet_nwhile_reading_tap_the))
    else LazyColumn(contentPadding = PaddingValues(top = Dimens.sm, bottom = Dimens.xl)) {
        items(reader.bookmarks, key = { "${it.paragraph}:${it.offset}" }) { m ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(TextSpot(m.paragraph, m.offset)) }.padding(start = 20.dp, end = Dimens.sm, top = Dimens.sm, bottom = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(m.chapter, percent(m.progress)).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton({ reader.removeBookmark(m); AppMessages.show(Notice.undo(tr(MR.strings.bookmark_deleted)) { reader.restoreBookmark(m) }) }) { Icon(Icons.Rounded.Close, tr(MR.strings.delete_bookmark), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(
    text, Modifier.fillMaxWidth().padding(Dimens.xxl), style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
)

/** 先试后用：规则和去掉的章节都在点「使用」时才生效。[seed] 是照正文里一行标题生成的规则 */
@Composable
internal fun RulesPage(reader: NovelReader, seed: String?, onBack: () -> Unit, onDone: () -> Unit) {
    var regex by rememberSaveable(seed) { mutableStateOf(seed ?: reader.rule) }
    // 正在用的规则才接着之前的修正，换了规则从头来
    var hidden by remember(regex) {
        mutableStateOf(if (regex == reader.rule) reader.chapters.filter { it.hidden }.mapTo(HashSet<Int>()) { it.paragraph }.toSet() else emptySet())
    }
    val preview by produceState<app.remoteplayer.novel.RulePreview?>(null, regex) { value = null; value = reader.previewRule(regex) }
    val result = when (val p = preview) {
        null -> RuleResult.Running
        else -> p.error?.let { RuleResult.Bad(it) } ?: RuleResult.Hits(p.chapters.map { RuleHit(it.paragraph, it.title, it.paragraph in hidden) })
    }
    PageTitle(tr(MR.strings.chapter_rules), onBack) {
        Button({
            val before = if (regex == reader.rule) reader.chapters.filter { it.hidden }.map { it.paragraph }.toSet() else { reader.chooseRule(regex); emptySet() }
            (hidden - before).forEach(reader::removeChapter)
            (before - hidden).forEach(reader::addChapter)
            onDone()
        }, Modifier.padding(end = Dimens.sm), enabled = result is RuleResult.Hits) { Text(tr(MR.strings.use)) }
    }
    RulesContent(
        remember { reader.presetRules.map { RuleOption(it.title, it.rule) } }, regex, preview?.name, result,
        onRegex = { regex = it }, onHidden = { h, off -> hidden = if (off) hidden + h.paragraph else hidden - h.paragraph },
    )
}

// ---- 面板：更多、长按 ----

@Composable
internal fun MoreContent(reader: NovelReader, onReplace: () -> Unit, onRules: () -> Unit, onTurning: () -> Unit, onFraction: (Float) -> Unit) {
    var at by remember { mutableFloatStateOf(reader.page?.progress ?: 0f) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.md)) {
        Text(tr(MR.strings.jump_to_of_the_book, percent(at)), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
        Text(
            reader.chapterAt(at).ifEmpty { " " }, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        ThinSlider(at, { at = it }, Modifier.padding(horizontal = 20.dp).semantics { contentDescription = tr(MR.strings.position_in_the_book) }, onValueChangeFinished = { onFraction(at) })
        val n = reader.bookRules.size + reader.allRules.size
        MoreRow(Icons.Rounded.FindReplace, tr(MR.strings.text_replacement), if (n > 0) trn(MR.plurals.rules, n, n) else tr(MR.strings.fix_typos_unify_names_remove_ads), onReplace)
        MoreRow(Icons.AutoMirrored.Rounded.FormatListBulleted, tr(MR.strings.chapter_rules), tr(MR.strings.try_another_rule_if_chapters_are_wrong), onRules)
        if (reader.plain) MoreRow(
            Icons.AutoMirrored.Rounded.WrapText, tr(MR.strings.join_broken_lines), if (reader.joinAuto) tr(MR.strings.this_book_was_found_to_break_every_line) else tr(MR.strings.turn_on_when_sentences_are_split_over),
            reader.join, reader::chooseJoin,
        )
        MoreRow(Icons.Rounded.TouchApp, tr(MR.strings.page_turning_keys_header_and_footer), null, onTurning)
    }
}

@Composable
private fun MoreRow(icon: ImageVector, title: String, summary: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.padding(start = Dimens.lg)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MoreRow(icon: ImageVector, title: String, summary: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().tag("novel-join").toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = Dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = Dimens.lg)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }
}

/** 长按一段：先选中按到的那个词，拖两头可以改范围 */
@Composable
internal fun PassageContent(
    reader: NovelReader, spot: TextSpot, onReplace: (String) -> Unit, onSearch: (String) -> Unit, onRule: (String) -> Unit, onListen: () -> Unit, onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    // 替换针对原文，这里也显示原文
    var field by remember(spot) {
        val text = reader.textOf(spot.paragraph)
        mutableStateOf(TextFieldValue(text, wordAt(text, spot.offset)))
    }
    val picked = field.text.substring(field.selection.min, field.selection.max)
    val chapter = reader.chapters.firstOrNull { it.paragraph == spot.paragraph && !it.hidden }
    // 太长的一段不会是标题
    val short = field.text.trim().length <= 60
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = Dimens.lg)) {
        BasicTextField(
            field, { field = it }, Modifier.fillMaxWidth().heightIn(max = 160.dp).semantics { contentDescription = tr(MR.strings.the_paragraph_you_pressed) }, readOnly = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        )
        Text(
            if (picked.isEmpty()) tr(MR.strings.double_tap_a_word_above_to_select_it) else tr(MR.strings.selected_text, picked), Modifier.padding(top = Dimens.sm, bottom = Dimens.xs),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            if (picked.isNotEmpty()) {
                Choice(tr(MR.strings.replace), true) { onReplace(picked) }
                Choice(tr(MR.strings.search_2), false) { onSearch(picked) }
            }
            Choice(tr(MR.strings.read_aloud_from_here), false, onClick = onListen)
            Choice(tr(MR.strings.copy), false) {
                ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("text", picked.ifEmpty { field.text }))
                AppMessages.show(tr(MR.strings.copied))
                onDone()
            }
            if (chapter != null) Choice(tr(MR.strings.not_a_chapter), false) { reader.removeChapter(spot.paragraph); onDone() }
            else if (short) Choice(tr(MR.strings.make_this_a_chapter), false) { reader.addChapter(spot.paragraph); onDone() }
            if (short) Choice(tr(MR.strings.make_a_chapter_rule_from_it), false) { onRule(ruleLike(field.text)) }
        }
    }
}

/** 按到的那个词；系统自带中文分词 */
private fun wordAt(text: String, offset: Int): TextRange {
    if (text.isEmpty()) return TextRange.Zero
    val at = offset.coerceIn(0, text.length - 1)
    val words = BreakIterator.getWordInstance(java.util.Locale.CHINA).apply { setText(text) }
    val end = words.following(at).let { if (it == BreakIterator.DONE) text.length else it }
    val start = words.previous().let { if (it == BreakIterator.DONE) 0 else it }
    return TextRange(start, end)
}

/** 系统现在的亮度，0 到 1；读不到就当一半 */
internal fun systemBrightness(ctx: Context): Float =
    runCatching { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f).coerceIn(0.01f, 1f)
