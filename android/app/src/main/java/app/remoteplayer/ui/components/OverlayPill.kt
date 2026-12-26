package app.remoteplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.Overlay
import app.remoteplayer.ui.theme.Pill

/** 视频画面上的胶囊浮层（倍速锁定、续播提示、轻提示） */
@Composable
fun OverlayPill(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, scrim: Color = Overlay.scrimMedium, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.clip(Pill).background(scrim)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Dimens.lg, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
        content = content,
    )
}

/** 视频画面上的卡片浮层（手势反馈、出错提示） */
@Composable
fun OverlayCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.large).background(Overlay.scrimMedium).padding(horizontal = Dimens.xl, vertical = Dimens.lg),
        horizontalAlignment = Alignment.CenterHorizontally, content = content,
    )
}

/** 浮层上的文字按钮：高对比强调色 */
@Composable
fun OverlayTextButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text, color = Overlay.accent, style = MaterialTheme.typography.labelLarge) }
}
