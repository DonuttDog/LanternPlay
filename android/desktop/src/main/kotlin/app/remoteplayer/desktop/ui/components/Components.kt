package app.remoteplayer.desktop.ui.components

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.LocalTiming
import app.remoteplayer.desktop.ui.theme.Motion
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.ThinSlider
import kotlin.math.roundToInt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 带文字提示的图标按钮：鼠标停一下就显示 [label] */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    /** 按钮的菜单打开时传 false，免得提示盖住菜单 */
    tip: Boolean = true,
    iconSize: androidx.compose.ui.unit.Dp = 24.dp,
    onClick: () -> Unit,
) = Tip(label, tip) {
    IconButton(onClick, modifier, enabled = enabled) {
        if (tint == androidx.compose.ui.graphics.Color.Unspecified) Icon(icon, label, Modifier.size(iconSize)) else Icon(icon, label, Modifier.size(iconSize), tint = tint)
    }
}

/**
 * 提示放在按钮外侧（窗口上半部的放下面，下半部的放上面），绝不盖住按钮本身：
 * 提示是独立的系统窗口，盖住了就会把点击也挡掉，表现为「按钮点了没反应」。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object TipPlacement : androidx.compose.foundation.TooltipPlacement {
    @Composable
    override fun positionProvider(cursorPosition: androidx.compose.ui.geometry.Offset) = object : androidx.compose.ui.window.PopupPositionProvider {
        override fun calculatePosition(
            anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
            layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize,
        ): androidx.compose.ui.unit.IntOffset {
            val gap = 6
            val below = anchorBounds.center.y < windowSize.height / 2 && windowSize.height > 300
            val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
            return androidx.compose.ui.unit.IntOffset(x, if (below) anchorBounds.bottom + gap else anchorBounds.top - popupContentSize.height - gap)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Tip(label: String, show: Boolean = true, content: @Composable () -> Unit) = if (!show) androidx.compose.foundation.layout.Box { content() } // 不能用空的提示代替：空弹层会铺满整个窗口，挡住所有点击
else androidx.compose.foundation.TooltipArea(
    tooltip = {
        Text(
            label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = Dimens.sm, vertical = Dimens.xs),
        )
    },
    delayMillis = 500, tooltipPlacement = TipPlacement, content = content,
)

/** 进度滑块：拖动时只移动滑块，松手才跳转 */
@Composable
fun SeekSlider(posMs: Long, durMs: Long, modifier: Modifier = Modifier, onDrag: (Long?) -> Unit = {}, onSeek: (Long) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = durMs.coerceAtLeast(1)
    ThinSlider(
        drag ?: if (durMs <= 0) 0f else (posMs.toFloat() / dur).coerceIn(0f, 1f), // 还没加载时不知道总长
        { drag = it; onDrag((it * dur).toLong()) }, modifier, enabled = durMs > 0,
        onValueChangeFinished = { drag?.let { onSeek((it * dur).toLong()) }; drag = null; onDrag(null) },
    )
}

/** 正在显示的对话框，最后一个在最上面。由主窗口的 [DialogLayer] 画出来 */
val dialogs = androidx.compose.runtime.mutableStateListOf<DialogEntry>()

class DialogEntry(val dismiss: () -> Unit, val content: @Composable () -> Unit)

/**
 * 对话框。直接画在主窗口里，不用 Material 的 AlertDialog 或 Popup：本程序的弹层是独立的系统窗口（视频画面上必须这样），
 * 放对话框会算错尺寸、和主窗口抢焦点，按钮点了没反应。视频画面是原生控件、永远盖在最上面，所以有对话框时先把它藏起来。
 */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: (@Composable () -> Unit)? = null,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val dismiss by androidx.compose.runtime.rememberUpdatedState(onDismissRequest)
    val t by androidx.compose.runtime.rememberUpdatedState(title)
    val body by androidx.compose.runtime.rememberUpdatedState(text)
    val ok by androidx.compose.runtime.rememberUpdatedState(confirmButton)
    val no by androidx.compose.runtime.rememberUpdatedState(dismissButton)
    androidx.compose.runtime.DisposableEffect(Unit) {
        val e = DialogEntry({ dismiss() }) {
            Column(Modifier.padding(Dimens.xl)) {
                androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.titleLarge) { t() }
                body?.let { Box(Modifier.padding(top = Dimens.md).weight(1f, fill = false)) { it() } }
                Row(Modifier.align(Alignment.End).padding(top = Dimens.lg)) { no?.invoke(); ok() }
            }
        }
        dialogs += e
        onDispose { dialogs -= e }
    }
}

/** 画在主窗口内容最上面；点空白处或按 Esc 关闭 */
@Composable
fun DialogLayer() {
    val e = dialogs.lastOrNull() ?: return
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val self = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    androidx.compose.runtime.key(e) {
        // 弹出：底色淡入，对话框从略小放大到原大（求好看，但很短）
        val t = LocalTiming.current
        val a = remember { androidx.compose.animation.core.Animatable(if (t.quick == 0) 1f else 0f) }
        androidx.compose.runtime.LaunchedEffect(Unit) { a.animateTo(1f, androidx.compose.animation.core.tween(t.quick + 100, easing = Motion.decelerate)) }
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = a.value }.background(androidx.compose.ui.graphics.Color(0x99000000)).clickable(none, null) { e.dismiss() },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Surface(
                Modifier.padding(Dimens.lg).widthIn(min = 320.dp, max = 560.dp)
                    .graphicsLayer { val s = 0.94f + 0.06f * a.value; scaleX = s; scaleY = s }
                    .clickable(self, null) {},
                shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) { e.content() }
        }
    }
}

/** 对话框打开时让输入框直接得到焦点：Modifier.focusRequester(autoFocus()) */
@Composable
fun autoFocus(): androidx.compose.ui.focus.FocusRequester {
    val r = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(50); runCatching { r.requestFocus() } }
    return r
}

/** 简单的确认对话框 */
@Composable
fun Confirm(title: String, text: String?, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) = AppDialog(
    onDismissRequest = onDismiss, title = { Text(title) }, text = text?.let { { Text(it) } },
    confirmButton = { androidx.compose.material3.TextButton({ onDismiss(); onOk() }) { Text(ok) } },
    dismissButton = { QuietText(onDismiss) { Text(tr(MR.strings.cancel)) } },
)

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            TipButton(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back_esc), onClick = onBack)
        } else Spacer(Modifier.width(Dimens.sm))
        Column(Modifier.weight(1f).padding(start = Dimens.sm)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        actions()
    }
}

/** 加载中。稍等一下才转：读本机一闪而过的圈比不显示还乱 */
@Composable
fun Loading() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val late by androidx.compose.runtime.produceState(false) { kotlinx.coroutines.delay(300); value = true }
    if (late) CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, strokeWidth = 3.dp)
}

/** 空白和出错：灰色的细图标、一句话，需要时再加说明和按钮 */
@Composable
fun EmptyState(title: String, icon: ImageVector = Icons.Rounded.FolderOpen, message: String? = null, buttons: (@Composable RowScope.() -> Unit)? = null) = Column(
    Modifier.fillMaxSize().padding(Dimens.xxl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
) {
    Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(title, Modifier.padding(top = Dimens.lg), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
    if (message != null) Text(
        message, Modifier.padding(top = Dimens.xs).widthIn(max = 420.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
    if (buttons != null) Row(Modifier.padding(top = Dimens.lg), horizontalArrangement = Arrangement.spacedBy(Dimens.md), content = buttons)
}

@Composable
fun ErrorState(message: String, title: String = tr(MR.strings.something_went_wrong_3), onRetry: () -> Unit) =
    EmptyState(title, Icons.Rounded.CloudOff, message) { QuietButton(onRetry) { Text(tr(MR.strings.retry)) } }

/** 次要的按钮：灰底。橙色只留给主要的那一个 */
@Composable
fun QuietButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) = FilledTonalButton(
    onClick, modifier, enabled = enabled, content = content,
    colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
)

/** 更次要的：只有灰字 */
@Composable
fun QuietText(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    TextButton(onClick, modifier, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant), content = content)

/** 按钮里的图标和字 */
@Composable
fun IconLabel(icon: ImageVector, text: String) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(text) }

/** 菜单里的一项。[on] 为真时前面打勾；同一个菜单里没打勾的也空出勾的位置，文字对齐 */
@Composable
fun PickItem(text: String, on: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    { Text(text) }, onClick,
    leadingIcon = { if (on) Icon(Icons.Rounded.Check, tr(MR.strings.selected_2), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) else Spacer(Modifier.size(20.dp)) },
)

/** 搜索框：灰底没有描边 */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) = TextField(
    value, onChange, modifier, singleLine = true, shape = CircleShape,
    placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    leadingIcon = { Icon(Icons.Rounded.Search, null) },
    trailingIcon = { if (value.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, tr(MR.strings.clear_2)) } },
    colors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        focusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ),
)

/** 音量：灰色的细滑块，不和播放进度抢眼。[value] 是 0~130 */
@Composable
fun VolumeSlider(value: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) = ThinSlider(
    value / 130f, { onChange((it * 130).roundToInt()) }, modifier.semantics { contentDescription = tr(MR.strings.volume) }, color = MaterialTheme.colorScheme.onSurfaceVariant,
)
