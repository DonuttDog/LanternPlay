package app.remoteplayer.ui.novel

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.novel.NovelRuleFiles
import app.remoteplayer.novel.ReplacePreview
import app.remoteplayer.novel.TextEncoding
import app.remoteplayer.novel.TextRule
import app.remoteplayer.novel.TextRules
import app.remoteplayer.novel.percent
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.FastScrollbar
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Notice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 和一本书有关的面板内容：编码、文本替换、章节规则。只管显示，读写交给外面传进来的函数

/** 每种编码都拿当前位置的文字解一遍，挑读得通的那个 */
@Composable
fun EncodingContent(current: TextEncoding, auto: Boolean, preview: suspend (TextEncoding) -> String, onPick: (TextEncoding?) -> Unit) {
    PanelTitle("换编码", if (auto) null else "改回自动") { onPick(null) }
    LazyColumn(contentPadding = PaddingValues(start = Dimens.lg, end = Dimens.lg, bottom = Dimens.md), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
        itemsIndexed(TextEncoding.entries, key = { _, e -> e.name }) { _, e ->
            val on = e == current
            val sample by produceState("", e) { value = preview(e) }
            val ink = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .selectable(on, role = Role.RadioButton) { onPick(e) }.padding(horizontal = Dimens.lg, vertical = Dimens.md),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = ink)
                    if (on) {
                        if (auto) Text("自动识别", Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelMedium, color = ink)
                        Icon(Icons.Rounded.Check, "正在用", Modifier.size(Dimens.iconMd), tint = ink)
                    }
                }
                Text(
                    sample, Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.bodyMedium, minLines = if (on) 2 else 1, maxLines = if (on) 2 else 1,
                    overflow = TextOverflow.Ellipsis, color = if (on) ink else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 文本替换：修错字、统一译名、删掉网站广告。[seed] 是在正文里长按带过来的文字 */
@Composable
fun ReplaceContent(
    book: List<TextRule>, everywhere: List<TextRule>, seed: String,
    preview: suspend (TextRule) -> ReplacePreview, onSave: (book: List<TextRule>, all: List<TextRule>) -> Unit,
    onRemove: (rule: TextRule, everywhere: Boolean) -> () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var all by rememberSaveable { mutableStateOf(false) }
    val list = if (all) everywhere else book
    fun save(new: List<TextRule>) = if (all) onSave(book, new) else onSave(new, everywhere)
    var from by rememberSaveable(seed) { mutableStateOf(seed) }
    var to by rememberSaveable(seed) { mutableStateOf("") }
    var regex by rememberSaveable { mutableStateOf(false) }
    var editing by remember(all) { mutableStateOf<TextRule?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    /** null：还没试完 */
    val found by produceState<ReplacePreview?>(null, from, to, regex) {
        value = null
        if (from.isNotEmpty()) { delay(300); value = preview(TextRule(from, to, regex)) }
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
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val got = NovelRuleFiles.read(ctx, uri)
                save(TextRules.merge(list, got))
                AppMessages.show("导入了 ${got.size} 条")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppMessages.show(e.message ?: "读不了这个文件")
            }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                NovelRuleFiles.write(ctx, uri, list)
                AppMessages.show("导出了 ${list.size} 条")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppMessages.show("导出失败：${e.message}")
            }
        }
    }
    PanelTitle("文本替换")
    Segments(listOf("这本书", "全部书"), if (all) 1 else 0, Modifier.padding(horizontal = Dimens.lg)) { all = it == 1 }
    LazyColumn(contentPadding = PaddingValues(start = Dimens.lg, end = Dimens.lg, top = Dimens.md, bottom = Dimens.lg), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
        item(key = "add") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    OutlinedTextField(from, { from = it }, Modifier.weight(1f), label = { Text(if (regex) "正则" else "原文") }, singleLine = true, isError = found?.error != null, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, "换成", Modifier.size(Dimens.iconMd), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        to, { to = it }, Modifier.weight(1f), label = { Text("换成") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() },
                    )
                }
                Row(Modifier.padding(top = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.clip(MaterialTheme.shapes.small).toggleable(regex, role = Role.Checkbox) { regex = it }.heightIn(min = 48.dp).padding(end = Dimens.md), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(regex, null, Modifier.padding(end = Dimens.sm))
                        Text("正则", style = MaterialTheme.typography.bodyMedium)
                    }
                    val p = found
                    Text(
                        when {
                            from.isEmpty() -> "只改显示，不动原文件"
                            p == null -> "正在找…"
                            p.error != null -> p.error.orEmpty()
                            p.count == 0 -> "这本书里没有"
                            else -> "这本书里有 ${p.count} 处" + if (to.isEmpty()) "，会删掉" else ""
                        },
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        color = if (p?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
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
            val times by produceState<Int?>(null, r) { value = preview(r).takeIf { it.error == null }?.count }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background(if (r == editing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .clickable(onClickLabel = "修改") { editing = r; from = r.from; to = r.to; regex = r.regex }.padding(start = Dimens.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = Dimens.md)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val font = if (r.regex) FontFamily.Monospace else null
                        Text(r.from, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, fontFamily = font, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, "换成", Modifier.padding(horizontal = Dimens.md).size(Dimens.iconMd), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            r.to.ifEmpty { "删掉" }, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (r.to.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        listOfNotNull("已关掉".takeIf { !r.enabled }, "正则".takeIf { r.regex }, times?.let { "这本书里 $it 处" }).joinToString(" · ").ifEmpty { " " },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!r.enabled) TextButton({ save(list.map { if (it == r) r.copy(enabled = true) else it }) }) { Text("打开") }
                IconButton({ AppMessages.show(Notice.undo("已删掉这条替换", onRemove(r, all))); if (editing == r) clear() }) {
                    Icon(Icons.Rounded.Close, "删掉这条替换", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "file") {
            Row {
                TextButton({ importer.launch(arrayOf("text/*", "application/json", "application/octet-stream")) }) { Text("导入") }
                if (list.isNotEmpty()) {
                    TextButton({ exporter.launch("文本替换.json") }) { Text("导出") }
                    TextButton({ confirmClear = true }) { Text("清空") }
                }
            }
        }
    }
    if (confirmClear) ConfirmDialog(
        "清空${if (all) "全部书" else "这本书"}的替换？", "${list.size} 条都会删掉，可以先导出留一份。", "清空",
        onConfirm = { save(emptyList()); confirmClear = false }, onDismiss = { confirmClear = false }, destructive = true,
    )
}

/** 界面上的一条预设规则 */
data class RuleOption(val name: String, val regex: String)

/** 找到的一条标题 */
data class RuleHit(val paragraph: Int, val title: String, val hidden: Boolean)

sealed interface RuleResult {
    data object Running : RuleResult
    data class Hits(val list: List<RuleHit>) : RuleResult
    data class Bad(val reason: String) : RuleResult
}

/**
 * 章节规则：选一条或自己写，下面马上列出找到的标题，误选的单独去掉。
 * [regex] 为 null 表示自动。
 */
@Composable
fun RulesContent(
    options: List<RuleOption>, regex: String?, autoName: String?, result: RuleResult,
    onRegex: (String?) -> Unit, onHidden: (RuleHit, Boolean) -> Unit,
) {
    val preset = options.firstOrNull { it.regex == regex }
    var custom by rememberSaveable { mutableStateOf(regex != null && preset == null) }
    // 打字时等停下来再算，长书算一遍要一会儿
    var draft by remember(custom) { mutableStateOf(regex.orEmpty()) }
    LaunchedEffect(draft, custom) { if (custom && draft != regex) { delay(400); onRegex(draft) } }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.lg, vertical = Dimens.sm),
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        Choice("自动", !custom && regex == null) { custom = false; onRegex(null) }
        Choice("自己写", custom) { if (!custom) { custom = true; onRegex(regex.orEmpty()) } }
        options.forEach { o -> Choice(o.name, !custom && preset == o) { custom = false; onRegex(o.regex) } }
    }
    if (custom) OutlinedTextField(
        draft, { draft = it }, Modifier.fillMaxWidth().padding(horizontal = Dimens.lg),
        label = { Text("正则表达式") }, isError = result is RuleResult.Bad, maxLines = 4,
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
        supportingText = { Text((result as? RuleResult.Bad)?.reason ?: "一行一行地匹配；在正文里长按标题，可以照它的样子生成规则") },
    ) else Text(
        if (regex == null) autoName?.let { "自动选了「$it」" } ?: "没有认出章节，可以换一条规则试试" else regex,
        Modifier.padding(horizontal = 20.dp, vertical = Dimens.xs), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    // 选了「自己写」还没填时，手上的结果是之前那条规则的，不能当成新规则的给人看
    val blank = custom && draft.isBlank()
    val hits = (result as? RuleResult.Hits)?.list?.takeUnless { blank }
    Text(
        when {
            blank -> "先写一条规则"
            result is RuleResult.Running || custom && draft != regex -> "正在找…"
            hits == null -> "规则有误"
            hits.isEmpty() -> "一个也没找到"
            else -> "找到 ${hits.size} 个" + hits.count { it.hidden }.let { if (it > 0) "，去掉了 $it 个" else "" }
        },
        Modifier.padding(start = 20.dp, top = Dimens.md, bottom = Dimens.xs), style = MaterialTheme.typography.titleMedium,
    )
    LazyColumn(contentPadding = PaddingValues(bottom = Dimens.xl)) {
        itemsIndexed(hits.orEmpty(), key = { _, h -> h.paragraph }) { _, h ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 20.dp, end = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    h.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (h.hidden) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (h.hidden) TextDecoration.LineThrough else null,
                )
                if (h.hidden) TextButton({ onHidden(h, false) }) { Text("放回") }
                else IconButton({ onHidden(h, true) }) { Icon(Icons.Rounded.Close, "这不是章节", Modifier.size(Dimens.iconMd), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** 目录里的一章 */
data class TocEntry(val title: String, val fraction: Float)

@Composable
fun TocList(entries: List<TocEntry>, current: Int, onOpen: (Int) -> Unit) {
    val list = androidx.compose.foundation.lazy.rememberLazyListState((current - 4).coerceAtLeast(0))
    Box {
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = Dimens.xl)) {
            itemsIndexed(entries) { i, e ->
                val on = i == current
                val ink = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(i) }.heightIn(min = 52.dp).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        e.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = ink,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(if (on) "看到这里" else percent(e.fraction), Modifier.padding(start = Dimens.md), style = MaterialTheme.typography.labelMedium, color = if (on) ink else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // 上千章的书靠它快速拖
        FastScrollbar(list) { i, _ -> entries.getOrNull(i)?.title.orEmpty() }
    }
}
