package app.remoteplayer.ui.settings

import app.remoteplayer.ui.components.SettingsGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.remoteplayer.App
import app.remoteplayer.music.lyricbar.ColorMath
import app.remoteplayer.music.lyricbar.DeskPreset
import app.remoteplayer.music.lyricbar.DeskStyle
import app.remoteplayer.lyrics.OutlinedTextView
import app.remoteplayer.music.lyricbar.Presets
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SliderRow
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.theme.Dimens

/** 预览背景：左亮右暗，同时看到两种背景上的效果 */
private val previewBg = Brush.horizontalGradient(listOf(Color(0xFFF4F1EA), Color(0xFF9DB4C8), Color(0xFF3A3F55), Color(0xFF0D0F16)))

@Composable
internal fun DesktopLyricsSettings(onBack: () -> Unit) {
    val st = App.get().settings
    val style by remember { st.deskStyleFlow() }.collectAsState(st.deskStyle())
    val preset by st.deskPreset.state.collectAsState()
    val locked by st.desktopLyricsLocked.state.collectAsState()
    val inApp by st.desktopLyricsInApp.state.collectAsState()
    // 手动改了任何一项就变成「自定义」
    fun custom(block: () -> Unit) { block(); st.deskPreset.set(Presets.CUSTOM) }

    SettingsPageScaffold("桌面歌词", onBack) {
        // ---- 实时预览 ----
        Box(
            Modifier.padding(Dimens.lg).fillMaxWidth().clip(MaterialTheme.shapes.large).background(previewBg).padding(vertical = Dimens.lg),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.md)
                    .clip(MaterialTheme.shapes.large)
                    .background(Color.Black.copy(alpha = style.bgAlpha / 100f))
                    .padding(vertical = Dimens.sm),
            ) {
                LyricPreview(style, "这是一句桌面歌词 Lyrics", 1f, Modifier.fillMaxWidth())
                LyricPreview(style, if (style.twoLines) "这是下一句歌词" else "歌名 · 示例", if (style.twoLines) 0.8f else 0.6f, Modifier.fillMaxWidth(), dim = true)
            }
        }
        if (ColorMath.mayBeHardToRead(style)) {
            Row(Modifier.padding(horizontal = Dimens.lg), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WarningAmber, null, Modifier.size(Dimens.iconMd), tint = MaterialTheme.colorScheme.tertiary)
                Text(
                    "在某些背景上可能看不清", Modifier.padding(start = Dimens.sm).weight(1f),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary,
                )
                TextButton(onClick = { custom { st.deskStroke.set(ColorMath.autoStroke(style.fill)); if (style.strokeDp == 0) st.deskStrokeDp.set(2) } }) { Text("改用自动轮廓") }
            }
        }

        // ---- 预设 ----
        SettingsGroup("预设") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Dimens.lg, vertical = Dimens.sm),
                horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
            ) {
                Presets.all.forEach { p -> PresetCard(p, selected = preset == p.id, base = style) { st.applyDeskPreset(p) } }
            }
        }

        // ---- 颜色 ----
        SettingsGroup("颜色") {
            SwatchRow("文字", Presets.fills, selected = style.fill) { c -> custom { st.deskFill.set(c) } }
            SwatchRow(
                "轮廓", Presets.strokes, selected = if (style.strokeDp == 0) null else style.stroke,
                extra = listOf(
                    "自动" to { custom { st.deskStroke.set(ColorMath.autoStroke(style.fill)); if (style.strokeDp == 0) st.deskStrokeDp.set(2) } },
                    "无" to { custom { st.deskStrokeDp.set(0) } },
                ),
            ) { c -> custom { st.deskStroke.set(c); if (style.strokeDp == 0) st.deskStrokeDp.set(2) } }
            SliderRow("轮廓粗细", if (style.strokeDp == 0) "无" else "${style.strokeDp} dp", style.strokeDp.toFloat(), 0f..4f, steps = 3, indent = false) {
                custom { st.deskStrokeDp.set(it.toInt()) }
            }
        }

        // ---- 透明度与大小 ----
        SettingsGroup("透明度与大小") {
            SliderRow(
                "文字不透明度", "${style.textAlpha}%" + if (locked && style.textAlpha > 80) "（锁定时最高 80%）" else "",
                style.textAlpha.toFloat(), 30f..100f, steps = 13, indent = false,
            ) { st.deskTextAlpha.set(it.toInt()) }
            SliderRow("底板不透明度", if (style.bgAlpha == 0) "无底板" else "${style.bgAlpha}%", style.bgAlpha.toFloat(), 0f..70f, steps = 13, indent = false) {
                custom { st.deskBgAlpha.set(it.toInt()) }
            }
            SliderRow("字号", "${style.sizeSp} sp", style.sizeSp.toFloat(), 12f..40f, steps = 13, indent = false) { st.desktopLyricsSp.set(it.toInt()) }
        }

        // ---- 显示 ----
        SettingsGroup("显示") {
            SwitchRow(Icons.Rounded.ViewAgenda, "两行显示", "第二行显示下一句歌词（关闭时显示歌名）", style.twoLines) { st.deskTwoLines.set(it) }
            SwitchRow(Icons.Rounded.FormatAlignCenter, "居中对齐", "关闭后靠左对齐", !style.alignStart) { st.deskAlignStart.set(!it) }
            SwitchRow(Icons.Rounded.Lock, "锁定位置", "锁定后触摸会穿透到下面的应用；解锁请回到这里", locked) { st.desktopLyricsLocked.set(it) }
            SwitchRow(Icons.Rounded.Visibility, "在留灯里也显示", null, inApp) { st.desktopLyricsInApp.set(it) }
            SettingRow(Icons.Rounded.Restore, "恢复默认样式", "经典白 · 20 sp · 不透明 · 单行居中") {
                st.applyDeskPreset(Presets.CLASSIC)
                st.deskTextAlpha.set(100); st.desktopLyricsSp.set(20); st.deskTwoLines.set(false); st.deskAlignStart.set(false)
            }
        }
    }
}

/** 用与悬浮窗完全相同的 [OutlinedTextView] 画预览，所见即所得 */
@Composable
private fun LyricPreview(style: DeskStyle, text: String, scale: Float, modifier: Modifier, dim: Boolean = false) {
    AndroidView(
        factory = { OutlinedTextView(it).apply { setMaxLines(1) } },
        modifier = modifier,
        update = { v ->
            v.text = text
            v.applyStyle(style, scale)
            v.setBold(!dim || style.twoLines)
            v.alpha = style.textAlpha / 100f * if (dim) 0.8f else 1f
        },
    )
}

@Composable
private fun PresetCard(p: DeskPreset, selected: Boolean, base: DeskStyle, onClick: () -> Unit) {
    val s = base.copy(fill = p.fill, stroke = p.stroke, strokeDp = p.strokeDp, bgAlpha = p.bgAlpha, sizeSp = 16, textAlpha = 100, alignStart = false)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.width(112.dp).height(56.dp).clip(MaterialTheme.shapes.medium).background(previewBg)
                .border(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.medium)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.clip(MaterialTheme.shapes.small).background(Color.Black.copy(alpha = p.bgAlpha / 100f)).padding(horizontal = 6.dp)) {
                LyricPreview(s, "歌词 Aa", 1f, Modifier)
            }
        }
        Text(
            p.title, Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else null,
        )
    }
}

@Composable
private fun SwatchRow(label: String, colors: List<Int>, selected: Int?, extra: List<Pair<String, () -> Unit>> = emptyList(), onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(44.dp), style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
            extra.forEach { (t, f) ->
                Box(
                    Modifier.height(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = f).padding(horizontal = Dimens.md),
                    contentAlignment = Alignment.Center,
                ) { Text(t, style = MaterialTheme.typography.labelLarge) }
            }
            colors.forEach { c ->
                val col = Color(c)
                val on = c == selected
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(col)
                        .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable { onPick(c) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = Color(ColorMath.autoStroke(c)))
                }
            }
        }
    }
}
