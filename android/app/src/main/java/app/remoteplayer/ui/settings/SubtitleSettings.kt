package app.remoteplayer.ui.settings

import app.remoteplayer.i18n.*
import app.remoteplayer.ui.components.SettingsGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import app.remoteplayer.App
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SliderRow
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.storage.SubtitleStyle
import app.remoteplayer.ui.video.applySubtitleStyle

/** 设置 → 视频播放 → 字幕样式：上方是实时预览（亮、暗画面各半），下方选字号、颜色、背景、位置。 */
@OptIn(UnstableApi::class)
@Composable
internal fun SubtitleSettings(onBack: () -> Unit) {
    val st = App.get().settings
    val size by st.subSize.state.collectAsState()
    val color by st.subColor.state.collectAsState()
    val back by st.subBack.state.collectAsState()
    val bottom by st.subBottomPct.state.collectAsState()
    val embedded by st.subEmbedded.state.collectAsState()
    SettingsPageScaffold(tr(MR.strings.subtitle_style), onBack) {
        // 缩小的 16:9 画面：字号按画面高度比例显示，和播放时一致
        Box(
            Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.sm)
                .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 420.dp).fillMaxWidth().aspectRatio(16f / 9f)
                .clip(MaterialTheme.shapes.large)
                .background(Brush.horizontalGradient(listOf(Color(0xFFF1EFE8), Color(0xFF9DB4C8), Color(0xFF2C3346), Color(0xFF0B0D14)))),
        ) {
            AndroidView(
                factory = { c -> SubtitleView(c).apply { setCues(listOf(Cue.Builder().setText(tr(MR.strings.this_is_a_sample_subtitle)).build())) } },
                update = { applySubtitleStyle(it, size, color, back, bottom, embedded = false) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        SettingsGroup(tr(MR.strings.text_size)) {
            Chips(SubtitleStyle.sizeTitles, size) { st.subSize.set(it) }
        }
        SettingsGroup(tr(MR.strings.color)) {
            Chips(SubtitleStyle.Color.entries.map { it.title }, color.ordinal) { st.subColor.set(SubtitleStyle.Color.entries[it]) }
        }
        SettingsGroup(tr(MR.strings.background)) {
            Chips(SubtitleStyle.Back.entries.map { it.title }, back.ordinal) { st.subBack.set(SubtitleStyle.Back.entries[it]) }
        }
        SettingsGroup(tr(MR.strings.position)) {
            SliderRow(tr(MR.strings.distance_from_the_bottom), "$bottom%", bottom.toFloat(), SubtitleStyle.bottomRange, indent = false) { st.subBottomPct.set(it.toInt()) }
            SwitchRow(
                Icons.Rounded.FormatPaint, tr(MR.strings.use_the_subtitles_own_style),
                tr(MR.strings.colors_and_sizes_built_into_ass), embedded,
            ) { st.subEmbedded.set(it) }
            SettingRow(Icons.Rounded.RestartAlt, tr(MR.strings.restore_defaults), tr(MR.strings.standard_white_black_outline_8)) {
                st.subSize.set(2); st.subColor.set(SubtitleStyle.Color.WHITE); st.subBack.set(SubtitleStyle.Back.OUTLINE)
                st.subBottomPct.set(8); st.subEmbedded.set(false)
            }
        }
    }
}

@Composable
private fun Chips(titles: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.lg),
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        titles.forEachIndexed { i, t -> FilterChip(i == selected, { onSelect(i) }, label = { Text(t) }) }
    }
}
