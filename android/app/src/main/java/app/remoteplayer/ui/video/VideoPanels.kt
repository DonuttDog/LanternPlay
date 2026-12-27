package app.remoteplayer.ui.video

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import app.remoteplayer.i18n.*
import app.remoteplayer.playback.PlaybackUi
import app.remoteplayer.playback.TrackOpt
import app.remoteplayer.storage.SubtitleStyle
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.util.SpeedGesture
import dev.icerock.moko.resources.StringResource

/** 画面上打开的是哪块面板；同一时间只开一块，开着时控制栏让位 */
internal enum class VideoPanel(private val titleText: StringResource) {
    SPEED(MR.strings.speed), TRACKS(MR.strings.audio_and_subtitles), MORE(MR.strings.more);

    val title get() = tr(titleText)
}

internal val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

/** 面板的壳：竖屏贴着底边，横屏贴着右边；点画面或右上角的叉收起 */
@Composable
internal fun PanelShell(title: String, narrow: Boolean, onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val r = MaterialTheme.shapes.extraLarge.topStart
    val shape = if (narrow) RoundedCornerShape(r, r, RoundedCornerShape(0.dp).bottomEnd, RoundedCornerShape(0.dp).bottomStart)
    else RoundedCornerShape(r, RoundedCornerShape(0.dp).topEnd, RoundedCornerShape(0.dp).bottomEnd, r)
    val sides = if (narrow) WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal else WindowInsetsSides.Vertical + WindowInsetsSides.End
    Column(
        modifier.then(if (narrow) Modifier.fillMaxWidth().heightIn(max = 520.dp) else Modifier.width(360.dp).fillMaxHeight())
            .clip(shape).background(Overlay.panel)
            .pointerInput(Unit) { detectTapGestures {} } // 点在面板的空白处不算点画面
            .windowInsetsPadding(WindowInsets.safeDrawing.only(sides)),
    ) {
        Row(Modifier.padding(start = Dimens.xl, end = Dimens.sm, top = Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = Overlay.content, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, tr(MR.strings.collapse), tint = Overlay.contentDim) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = Dimens.xl, end = Dimens.xl, bottom = Dimens.xl), content = content)
    }
}

@Composable
private fun SectionLabel(text: String, note: String? = null) = Row(Modifier.padding(top = Dimens.lg, bottom = Dimens.sm)) {
    Text(text, color = Overlay.contentDim, style = MaterialTheme.typography.bodyMedium)
    if (note != null) Text(note, Modifier.weight(1f), color = Overlay.content, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
}

/** 一格选项；选中的用灯的颜色 */
@Composable
private fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).clip(MaterialTheme.shapes.medium).background(if (on) Overlay.accent else Overlay.chip).clickable(onClick = onClick)
            .padding(horizontal = Dimens.md, vertical = Dimens.sm),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (on) Overlay.onAccent else Overlay.content, style = MaterialTheme.typography.bodyMedium, maxLines = 2, textAlign = TextAlign.Center) }
}

@Composable
internal fun SpeedChoices(speed: Float, onPick: (Float) -> Unit) {
    // 两行四列，每格一样宽，不随数字长短变
    speeds.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(top = Dimens.sm), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            row.forEach { sp -> Choice(SpeedGesture.label(sp), sp == speed, Modifier.weight(1f)) { onPick(sp) } }
        }
    }
    Text(tr(MR.strings.you_can_also_press_and_hold_the_picture), Modifier.padding(top = Dimens.lg), color = Overlay.contentDim, style = MaterialTheme.typography.bodySmall)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tracks(tracks: List<TrackOpt>, onPick: (TrackOpt) -> Unit) = FlowRow(
    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.sm), verticalArrangement = Arrangement.spacedBy(Dimens.sm),
) { tracks.forEach { t -> Choice(t.label, t.selected) { onPick(t) } } }

/** 音轨、字幕、字幕延迟和字号 */
@Composable
internal fun TrackSettings(
    ui: PlaybackUi,
    size: Int,
    /** 外挂字幕才能调延迟（内封字幕暂不支持） */
    canDelay: Boolean,
    onToggle: () -> Unit,
    onOffset: (Long) -> Unit,
    onSize: (Int) -> Unit,
    onTrack: (Int, TrackOpt) -> Unit,
) {
    if (ui.audioTracks.size > 1) {
        SectionLabel(tr(MR.strings.audio))
        Tracks(ui.audioTracks) { onTrack(C.TRACK_TYPE_AUDIO, it) }
        Spacer(Modifier.padding(top = Dimens.sm))
    }
    if (!canDelay && ui.textTracks.isEmpty()) return
    PanelSwitch(tr(MR.strings.show_subtitles), ui.subtitlesOn, onToggle)
    if (!ui.subtitlesOn) return
    if (ui.textTracks.size > 1) Tracks(ui.textTracks) { onTrack(C.TRACK_TYPE_TEXT, it) }
    if (canDelay) {
        val o = ui.subOffsetMs
        val sec = "%.1f".format(kotlin.math.abs(o) / 1000.0)
        SectionLabel(tr(MR.strings.subtitle_timing), when { o == 0L -> tr(MR.strings.not_adjusted); o > 0 -> tr(MR.strings.s_later_2, sec); else -> tr(MR.strings.s_earlier, sec) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            listOf(-500L to tr(MR.strings.n0_5_s_nearlier), -100L to tr(MR.strings.n0_1_s_nearlier), 100L to tr(MR.strings.n0_1_s_nlater), 500L to tr(MR.strings.n0_5_s_nlater)).forEach { (d, t) ->
                Choice(t, false, Modifier.weight(1f)) { onOffset(o + d) }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(MR.strings.if_subtitles_appear_before_the_voice), Modifier.weight(1f), color = Overlay.contentDim, style = MaterialTheme.typography.bodySmall)
            if (o != 0L) Text(
                tr(MR.strings.reset), color = Overlay.accent, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { onOffset(0) }.padding(Dimens.sm),
            )
        }
    } else SectionLabel(tr(MR.strings.built_in_subtitles_cant_be_shifted))
    SectionLabel(tr(MR.strings.size_2))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SubtitleStyle.sizeTitles.forEachIndexed { i, t -> Choice(t, i == size, Modifier.weight(1f)) { onSize(i) } }
    }
}

@Composable
internal fun PanelSwitch(title: String, on: Boolean, onToggle: () -> Unit, icon: ImageVector? = null, note: String? = null) =
    PanelRow(title, icon, note, onToggle) { Switch(on, { onToggle() }) }

/** 面板里的一行：图标、名字、右边是现在的值或开关 */
@Composable
internal fun PanelRow(title: String, icon: ImageVector? = null, note: String? = null, onClick: () -> Unit, end: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = Dimens.lg).size(Dimens.icon), tint = Overlay.content)
        Column(Modifier.weight(1f).padding(vertical = Dimens.xs)) {
            Text(title, color = Overlay.content, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, color = Overlay.contentDim, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(Dimens.md))
        end()
    }
}

@Composable
internal fun PanelValue(text: String, on: Boolean = false) =
    Text(text, color = if (on) Overlay.accent else Overlay.contentDim, style = MaterialTheme.typography.bodyMedium)
