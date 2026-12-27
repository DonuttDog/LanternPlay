package app.remoteplayer.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.theme.Dimens

/** 加载中。稍等一下才转：局域网里一闪而过的圈比不显示还乱 */
@Composable
fun LoadingState(modifier: Modifier = Modifier.fillMaxSize()) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        val late by androidx.compose.runtime.produceState(false) { kotlinx.coroutines.delay(300); value = true }
        if (late) CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, strokeWidth = 3.dp)
    }
}

/** 空白 / 提示：图标 + 标题 + 说明 + 可选按钮 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String? = null,
    modifier: Modifier = Modifier.fillMaxSize(),
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.padding(Dimens.xxl),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(Dimens.iconLg), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, Modifier.padding(top = Dimens.lg), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (message != null) Text(
            message, Modifier.padding(top = Dimens.xs).widthIn(max = 320.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) QuietButton(onAction, Modifier.padding(top = Dimens.lg)) { Text(actionLabel) }
    }
}

/** 出错：统一图标与“重试”按钮 */
@Composable
fun ErrorState(message: String, modifier: Modifier = Modifier.fillMaxSize(), title: String = tr(MR.strings.something_went_wrong_3), onRetry: (() -> Unit)? = null) =
    EmptyState(Icons.Rounded.CloudOff, title, message, modifier, if (onRetry != null) tr(MR.strings.retry) else null, onRetry)

/** 细细一条进度，不能拖 */
@Composable
fun ThinProgress(value: Float, modifier: Modifier = Modifier) = androidx.compose.material3.LinearProgressIndicator(
    { value }, modifier.height(3.dp), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {},
)
