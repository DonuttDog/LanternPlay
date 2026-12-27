package app.remoteplayer.desktop.ui.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.autoFocus
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.novel.NovelReader
import app.remoteplayer.novel.ReplacePreview
import app.remoteplayer.novel.RulePreview
import app.remoteplayer.novel.SearchHit
import app.remoteplayer.novel.TextEncoding
import app.remoteplayer.novel.TextRule
import app.remoteplayer.novel.TextRules
import app.remoteplayer.novel.TextSpot
import app.remoteplayer.novel.percent
import app.remoteplayer.novel.ruleLike
import app.remoteplayer.ui.ThinSlider
import app.remoteplayer.util.Notice
import java.awt.FileDialog
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.text.BreakIterator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take

// 右边面板里和这本书有关的几页：目录、搜索、编码、文本替换、章节规则、更多、右键的一段

@Composable
internal fun TocPanel(app: AppState, reader: NovelReader, onRules: () -> Unit, onOpen: (TextSpot) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val shown = remember(reader.chapters) { reader.chapters.withIndex().filter { !it.value.hidden } }
    Segments(listOf("目录 ${shown.size}", "书签 ${reader.bookmarks.size}"), tab, Modifier.padding(horizontal = Dimens.lg)) { tab = it }
    if (tab == 0) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (reader.rule != null) "按自己选的规则" else if (reader.ownContents) NovelReader.OWN_CONTENTS else reader.autoRule?.let { "自动识别：${it.title}" } ?: "没有认出章节",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            QuietText(onRules) { Text(if (shown.isEmpty()) "写规则" else "章节认错了？") }
        }
        if (shown.isEmpty()) { PanelHint("这本书按长度分页，照样能看。\n想要目录，可以选一条规则或自己写。"); return }
        val now = shown.indexOfFirst { it.index == reader.chapter }
        val list = rememberLazyListState((now - 6).coerceAtLeast(0))
        Box {
            LazyColumn(state = list, contentPadding = PaddingValues(start = 10.dp, end = 14.dp, bottom = Dimens.lg)) {
                itemsIndexed(shown) { i, (_, c) ->
                    val on = i == now
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable { onOpen(TextSpot(c.paragraph, 0)) }.heightIn(min = 38.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            c.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(percent(c.progress), Modifier.padding(start = Dimens.md), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            ListBar(list)
        }
    } else if (reader.bookmarks.isEmpty()) PanelHint("还没有书签。\n看书时按 B，或点右上角的书签图标。")
    else LazyColumn(contentPadding = PaddingValues(top = Dimens.sm, bottom = Dimens.lg)) {
        items(reader.bookmarks, key = { "${it.paragraph}:${it.offset}" }) { m ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(TextSpot(m.paragraph, m.offset)) }.padding(start = 20.dp, end = Dimens.sm, top = Dimens.sm, bottom = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(m.chapter, percent(m.progress)).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton({ reader.removeBookmark(m); app.toast(Notice.undo("已删掉书签") { reader.restoreBookmark(m) }) }) { Icon(Icons.Rounded.Close, "删掉书签", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

private const val MAX_HITS = 500

@Composable
internal fun SearchPanel(reader: NovelReader, initial: String, onQuery: (String) -> Unit, onOpen: (SearchHit) -> Unit) {
    var query by remember { mutableStateOf(initial) }
    val hits = remember { mutableStateListOf<SearchHit>() }
    var running by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        onQuery(query)
        hits.clear()
        running = query.isNotBlank()
        if (query.isBlank()) return@LaunchedEffect
        delay(300)
        reader.search(query.trim()).take(MAX_HITS).collect { hits += it }
        running = false
    }
    OutlinedTextField(
        query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.lg).focusRequester(autoFocus()),
        placeholder = { Text("在这本书里找") }, singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "清空") } },
    )
    if (query.isNotBlank()) Text(
        when {
            running -> "已找到 ${hits.size} 处，还在找…"
            hits.isEmpty() -> "没有找到"
            hits.size >= MAX_HITS -> "只列出前 $MAX_HITS 处"
            else -> "找到 ${hits.size} 处"
        },
        Modifier.padding(horizontal = 20.dp, vertical = Dimens.sm), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val accent = MaterialTheme.colorScheme.primary
    val list = rememberLazyListState()
    Box {
        LazyColumn(state = list) {
            items(hits) { h ->
                Column(Modifier.fillMaxWidth().clickable { onOpen(h) }.padding(horizontal = 20.dp, vertical = Dimens.sm)) {
                    if (h.chapter.isNotEmpty()) Text(h.chapter, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        buildAnnotatedString {
                            append(h.before)
                            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(h.match) }
                            append(h.after)
                        },
                        style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        ListBar(list)
    }
}

/** 每种编码都拿当前位置的文字解一遍，挑读得通的那个 */
@Composable
internal fun EncodingPanel(reader: NovelReader) {
    if (!reader.encodingAuto) QuietText({ reader.chooseEncoding(null) }, Modifier.padding(horizontal = Dimens.sm)) { Text("改回自动识别") }
    LazyColumn(contentPadding = PaddingValues(start = Dimens.lg, end = Dimens.lg, bottom = Dimens.md), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
        items(TextEncoding.entries, key = { it.name }) { e ->
            val on = e == reader.encoding
            val sample by produceState("", e) { value = reader.previewEncoding(e) }
            val ink = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .selectable(on, role = Role.RadioButton) { reader.chooseEncoding(e) }.padding(horizontal = Dimens.lg, vertical = Dimens.sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = ink)
                    if (on) {
                        if (reader.encodingAuto) Text("自动识别", Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelMedium, color = ink)
                        Icon(Icons.Rounded.Check, "正在用", Modifier.size(18.dp), tint = ink)
                    }
                }
                Text(
                    sample, Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.bodyMedium, maxLines = if (on) 2 else 1, overflow = TextOverflow.Ellipsis,
                    color = if (on) ink else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 选一个文件；取消时返回 null */
private fun chooseFile(title: String, save: String? = null): File? =
    FileDialog(null as java.awt.Frame?, title, if (save != null) FileDialog.SAVE else FileDialog.LOAD).apply { file = save; isVisible = true }.files.firstOrNull()

/** 文本替换：修错字、统一译名、删掉网站广告。[seed] 是在正文里右键带过来的文字 */
@Composable
internal fun ReplacePanel(app: AppState, reader: NovelReader, seed: String) {
    var all by remember { mutableStateOf(false) }
    val list = if (all) reader.allRules else reader.bookRules
    fun save(new: List<TextRule>) = if (all) reader.saveRules(reader.bookRules, new) else reader.saveRules(new, reader.allRules)
    var from by remember(seed) { mutableStateOf(seed) }
    var to by remember(seed) { mutableStateOf("") }
    var regex by remember { mutableStateOf(false) }
    var editing by remember(all) { mutableStateOf<TextRule?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    /** null：还没试完 */
    val found by produceState<ReplacePreview?>(null, from, to, regex) {
        value = null
        if (from.isNotEmpty()) { delay(300); value = reader.previewReplace(TextRule(from, to, regex)) }
    }
    val ready = from.isNotEmpty() && from != to && (!regex || found != null && found?.error == null)
    fun clear() { from = ""; to = ""; editing = null }
    fun add() {
        if (!ready) return
        val new = TextRule(from, to, regex)
        // 改一条时留在原来的位置
        save(TextRules.merge(list.mapNotNull { if (it == editing) new else if (it.from == from && it.regex == regex) null else it }, listOf(new)))
        clear()
    }
    fun import() {
        val f = chooseFile("导入文本替换") ?: return
        try {
            val bytes = f.readBytes()
            val got = TextRules.parse(TextEncoding.detect(bytes).decode(bytes, 0, bytes.size))
            save(TextRules.merge(list, got))
            app.toast("导入了 ${got.size} 条")
        } catch (e: Exception) { app.toast(e.message ?: "读不了这个文件") }
    }
    fun export() {
        val f = chooseFile("导出文本替换", "文本替换.json") ?: return
        runCatching { f.writeText(TextRules.export(list)) }.onSuccess { app.toast("导出了 ${list.size} 条") }.onFailure { app.toast("导出失败：${it.message}") }
    }
    Segments(listOf("这本书", "全部书"), if (all) 1 else 0, Modifier.padding(horizontal = Dimens.lg)) { all = it == 1 }
    LazyColumn(contentPadding = PaddingValues(start = Dimens.lg, end = Dimens.lg, top = Dimens.md, bottom = Dimens.lg), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
        item(key = "add") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    OutlinedTextField(from, { from = it }, Modifier.weight(1f), label = { Text(if (regex) "正则" else "原文") }, singleLine = true, isError = found?.error != null, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, "换成", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(to, { to = it }, Modifier.weight(1f), label = { Text("换成") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() })
                }
                Row(Modifier.padding(top = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.clip(MaterialTheme.shapes.small).toggleable(regex, role = Role.Checkbox) { regex = it }.heightIn(min = 40.dp).padding(end = Dimens.md), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(regex, null, Modifier.padding(end = Dimens.sm))
                        Text("正则", style = MaterialTheme.typography.bodyMedium)
                    }
                    val p = found
                    val error = p?.error
                    Text(
                        when {
                            from.isEmpty() -> "只改显示，不动原文件"
                            p == null -> "正在找…"
                            error != null -> error
                            p.count == 0 -> "这本书里没有"
                            else -> "这本书里有 ${p.count} 处" + if (to.isEmpty()) "，会删掉" else ""
                        },
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button({ add() }, enabled = ready) { Text(if (editing != null) "改好了" else "添加") }
                }
                // 用书里的一句话看看换完通不通顺
                found?.samples?.firstOrNull()?.let {
                    Text(
                        "…${it.before}…\n…${it.after}…", Modifier.padding(vertical = Dimens.xs), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        items(list, key = { "${it.regex}:${it.from}" }) { r ->
            val times by produceState<Int?>(null, r) { value = reader.previewReplace(r).takeIf { it.error == null }?.count }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (r == editing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(onClickLabel = "修改") { editing = r; from = r.from; to = r.to; regex = r.regex }.padding(start = Dimens.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = Dimens.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.from, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, fontFamily = if (r.regex) FontFamily.Monospace else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, "换成", Modifier.padding(horizontal = Dimens.sm).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            r.to.ifEmpty { "删掉" }, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (r.to.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        listOfNotNull("已关掉".takeIf { !r.enabled }, "正则".takeIf { r.regex }, times?.let { "这本书里 $it 处" }).joinToString(" · ").ifEmpty { " " },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!r.enabled) TextButton({ save(list.map { if (it == r) r.copy(enabled = true) else it }) }) { Text("打开") }
                IconButton({ app.toast(Notice.undo("已删掉这条替换", reader.removeRule(r, all))); if (editing == r) clear() }) { Icon(Icons.Rounded.Close, "删掉这条替换", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        item(key = "file") {
            Row {
                TextButton(::import) { Text("导入") }
                if (list.isNotEmpty()) {
                    QuietText(::export) { Text("导出") }
                    QuietText({ confirmClear = true }) { Text("清空") }
                }
            }
        }
    }
    if (confirmClear) Confirm("清空${if (all) "全部书" else "这本书"}的替换？", "${list.size} 条都会删掉，可以先导出留一份。", "清空", { confirmClear = false }) { save(emptyList()) }
}

/**
 * 章节规则：选一条或自己写，下面马上列出找到的标题，误选的单独去掉。先试后用：点「使用」才生效。
 * [seed] 是照正文里一行标题生成的规则。
 */
@Composable
internal fun RulesPanel(reader: NovelReader, seed: String?, onDone: () -> Unit) {
    /** null 表示自动 */
    var regex by remember(seed) { mutableStateOf(seed ?: reader.rule) }
    // 正在用的规则才接着之前的修正，换了规则从头来
    val removed = if (regex == reader.rule) reader.chapters.filter { it.hidden }.map { it.paragraph }.toSet() else emptySet()
    var hidden by remember(regex) { mutableStateOf(removed) }
    val preview by produceState<RulePreview?>(null, regex) { value = null; value = reader.previewRule(regex) }
    val preset = reader.presetRules.firstOrNull { it.rule == regex }
    var custom by remember(seed) { mutableStateOf(regex != null && preset == null) }
    // 打字时等停下来再算，长书算一遍要一会儿
    var draft by remember(custom, seed) { mutableStateOf(regex.orEmpty()) }
    LaunchedEffect(draft, custom) { if (custom && draft != regex) { delay(400); regex = draft } }
    val error = preview?.error
    // 选了「自己写」还没填时，手上的结果是之前那条规则的，不能当成新规则的给人看
    val blank = custom && draft.isBlank()
    val hits = preview?.takeIf { error == null && !blank }?.chapters
    val pending = preview == null || custom && draft != regex

    Flow(Modifier.fillMaxWidth().heightIn(max = 132.dp).verticalScroll(rememberScrollState()).padding(horizontal = Dimens.lg)) {
        Choice("自动", !custom && regex == null) { custom = false; regex = null }
        Choice("自己写", custom) { if (!custom) { custom = true; regex = regex.orEmpty() } }
        reader.presetRules.forEach { o -> Choice(o.name, !custom && preset == o) { custom = false; regex = o.rule } }
    }
    if (custom) OutlinedTextField(
        draft, { draft = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.sm), label = { Text("正则表达式") }, isError = error != null, maxLines = 4,
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        supportingText = { Text(error ?: "一行一行地匹配；在正文里右键点标题，可以照它的样子生成规则") },
    ) else Text(
        if (regex == null) preview?.name?.let { "自动选了「$it」" } ?: "没有认出章节，可以换一条规则试试" else regex.orEmpty(),
        Modifier.padding(horizontal = 20.dp, vertical = Dimens.sm), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = Dimens.lg, bottom = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                blank -> "先写一条规则"
                pending -> "正在找…"
                hits == null -> "规则有误"
                hits.isEmpty() -> "一个也没找到"
                else -> "找到 ${hits.size} 个" + hits.count { it.paragraph in hidden }.let { if (it > 0) "，去掉了 $it 个" else "" }
            },
            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
        )
        Button({
            if (regex != reader.rule) reader.chooseRule(regex)
            (hidden - removed).forEach(reader::removeChapter)
            (removed - hidden).forEach(reader::addChapter)
            onDone()
        }, enabled = hits != null && !pending) { Text("使用") }
    }
    val list = rememberLazyListState()
    Box {
        LazyColumn(state = list, contentPadding = PaddingValues(end = 10.dp, bottom = Dimens.lg)) {
            items(hits.orEmpty(), key = { it.paragraph }) { h ->
                val off = h.paragraph in hidden
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 20.dp, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        h.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (off) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface, textDecoration = if (off) TextDecoration.LineThrough else null,
                    )
                    if (off) TextButton({ hidden = hidden - h.paragraph }) { Text("放回") }
                    else IconButton({ hidden = hidden + h.paragraph }) { Icon(Icons.Rounded.Close, "这不是章节", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        ListBar(list)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Flow(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Dimens.sm), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) { content() }

@Composable
internal fun MorePanel(reader: NovelReader, onEncoding: () -> Unit, onReplace: () -> Unit, onRules: () -> Unit, onFraction: (Float) -> Unit) {
    var at by remember { mutableFloatStateOf(reader.page?.progress ?: 0f) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.md)) {
        Text("跳到全书的 ${percent(at)}", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleSmall)
        Text(
            reader.chapterAt(at).ifEmpty { " " }, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        ThinSlider(at, { at = it }, Modifier.padding(horizontal = 20.dp).semantics { contentDescription = "全书进度" }, onValueChangeFinished = { onFraction(at) })
        if (reader.plain) MoreRow(Icons.Rounded.Translate, "编码", reader.encoding.label + if (reader.encodingAuto) "，自动识别的" else "", onEncoding)
        val n = reader.bookRules.size + reader.allRules.size
        MoreRow(Icons.Rounded.FindReplace, "文本替换", if (n > 0) "$n 条" else "修错字、统一译名、删广告", onReplace)
        MoreRow(Icons.AutoMirrored.Rounded.FormatListBulleted, "章节规则", "认错章节时换一条，或自己写正则", onRules)
        if (reader.plain) ToggleRow("接上折断的行", reader.join, if (reader.joinAuto) "认出这本书每行都硬换行" else "一句话被拆成好几行时打开", reader::chooseJoin)
    }
}

@Composable
private fun MoreRow(icon: ImageVector, title: String, summary: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.padding(start = Dimens.lg)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 右键点的那一段：先选中点到的词，用鼠标可以改范围 */
@Composable
internal fun PassagePanel(app: AppState, reader: NovelReader, spot: TextSpot, onReplace: (String) -> Unit, onSearch: (String) -> Unit, onRule: (String) -> Unit, onDone: () -> Unit) {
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
            field, { field = it }, Modifier.fillMaxWidth().heightIn(max = 320.dp).focusRequester(autoFocus()).semantics { contentDescription = "点的这一段" }, readOnly = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        )
        Text(
            if (picked.isEmpty()) "用鼠标在上面选字，可以替换、搜索" else "选中：$picked", Modifier.padding(top = Dimens.md, bottom = Dimens.sm),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        // 按钮不抢焦点：上面的文字框一失去焦点就会丢掉选中的字，正要点的按钮也跟着消失
        val keep = Modifier.focusProperties { canFocus = false }
        Flow {
            if (picked.isNotEmpty()) {
                Choice("替换", true, keep) { onReplace(picked) }
                Choice("搜索", false, keep) { onSearch(picked) }
            }
            Choice(if (picked.isEmpty()) "复制这一段" else "复制", false, keep) {
                runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(picked.ifEmpty { field.text }), null) }
                    .onSuccess { app.toast("已复制") }.onFailure { app.toast("复制失败，请再试一次") }
                onDone()
            }
            if (chapter != null) Choice("这不是章节", false) { reader.removeChapter(spot.paragraph); onDone() }
            else if (short) Choice("设为章节", false) { reader.addChapter(spot.paragraph); onDone() }
            if (short) Choice("照它生成章节规则", false) { onRule(ruleLike(field.text)) }
        }
    }
}

/** 点到的那个词。Java 自带的分词不认识中文的词，一整串汉字算一个：太长时不替用户选 */
internal fun wordAt(text: String, offset: Int): TextRange {
    if (text.isEmpty()) return TextRange.Zero
    val at = offset.coerceIn(0, text.length - 1)
    val words = BreakIterator.getWordInstance(java.util.Locale.CHINA).apply { setText(text) }
    val end = words.following(at).let { if (it == BreakIterator.DONE) text.length else it }
    val start = words.previous().let { if (it == BreakIterator.DONE) 0 else it }
    val word = text.substring(start, end)
    return if (word.isBlank() || word.any { Character.isIdeographic(it.code) } && word.length > 4) TextRange(at) else TextRange(start, end)
}
