package app.remoteplayer.ui.novel

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.novel.NovelSpeech
import app.remoteplayer.novel.ReaderPage
import app.remoteplayer.novel.Sentence
import app.remoteplayer.novel.SpeechNow
import app.remoteplayer.novel.SpeechSleep
import app.remoteplayer.novel.TextSpot
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Pill
import app.remoteplayer.util.Format
import app.remoteplayer.ui.components.tag
import kotlinx.coroutines.delay

/** 听书面板：播放、换段、语速、声音、定时。[now] 为 null 时没在听这本书（刚停下，面板正在收起） */
@Composable
internal fun SpeechContent(speech: NovelSpeech, now: SpeechNow?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val style by App.get().settings.novelSpeech.state.collectAsState()
    val sleep by speech.sleep.collectAsState()
    val voices by speech.voices.collectAsState()
    // 听完了、在通知栏里停了：面板跟着收起
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(now == null) { if (now != null) seen = true else if (seen) onClose() }
    DisposableEffect(speech) { speech.watch(true); onDispose { speech.watch(false) } }
    PanelTitle("听书", "停止") { speech.stop() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Dimens.md)) {
        Text(
            now?.problem ?: now?.sentence?.text.orEmpty().ifEmpty { "正在准备…" }, Modifier.padding(horizontal = 20.dp).tag("speech-text"), style = MaterialTheme.typography.bodyMedium,
            color = if (now?.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 2, maxLines = if (now?.problem != null) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.fillMaxWidth().padding(vertical = Dimens.sm), Arrangement.spacedBy(Dimens.xl, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            IconButton({ speech.step(-1) }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "上一段", Modifier.size(34.dp)) }
            FilledIconButton(speech::toggle, Modifier.size(64.dp).tag("speech-toggle"), shape = Pill) {
                if (now?.waiting == true) CircularProgressIndicator(Modifier.size(Dimens.icon).semantics { contentDescription = "正在准备，点一下暂停" }, color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                else Icon(if (now?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now?.playing == true) "暂停" else "播放", Modifier.size(36.dp))
            }
            IconButton({ speech.step(1) }, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "下一段", Modifier.size(34.dp)) }
        }
        ValueSlider("语速", style.speed, 0.5f..3f, 0.1f, { "%.1f×".format(it) }, speech::setSpeed)
        LabeledRow("定时") {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Choice(if (sleep.endAt != null) remaining(sleep) else "不定时", !sleep.chapter) { speech.cancelSleep() }
                Choice("听完这章", sleep.chapter) { speech.sleepAfterChapter() }
                listOf(15, 30, 45, 60, 90).forEach { m -> Choice("$m 分钟", false) { speech.sleepAfter(m) } }
            }
        }
        if (voices.size > 1) LabeledRow("声音") {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Choice("跟随系统", voices.none { it.id == style.voice }) { speech.setVoice("") }
                voices.forEach { v -> Choice(v.label, v.id == style.voice) { speech.setVoice(v.id) } }
            }
        }
        TextButton({
            // 各家手机都有这一页，只是没有公开的常量
            runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { AppMessages.show("请在系统设置里搜「文字转语音」") }
        }, Modifier.padding(horizontal = Dimens.sm)) { Text("系统的语音引擎设置", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun remaining(sleep: SpeechSleep): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleep) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    return "取消 " + Format.time(((sleep.endAt ?: now) - now).coerceAtLeast(0))
}

private val ReaderPage.end: TextSpot get() = lines.last().let { TextSpot(it.start.paragraph, it.offsets.last()) }

/** 这一页上看得到 [s] 的至少一部分 */
internal fun ReaderPage.shows(s: Sentence): Boolean = s.start < end && s.end > start

/** [s] 有多少在这一页结束之前；1 表示整句都念完也不用翻页 */
internal fun ReaderPage.shareOf(s: Sentence): Float =
    if (s.end <= end || s.until <= s.from) 1f else ((end.offset - s.from).toFloat() / (s.until - s.from)).coerceIn(0f, 1f)
