package app.remoteplayer.desktop.ui.components

// 快捷键：读当前设置、录入新组合键、F1 的快捷键一览

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.win.Combo
import app.remoteplayer.desktop.win.HotAction
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent

/** 当前生效的快捷键：用户设过的优先，否则用默认值 */
fun AppState.hotkey(a: HotAction): String = store.data.value.hotkeys[a.id] ?: a.default

/** 按下组合键来设置。录制期间用 AWT 拦下按键，免得触发别的功能 */
@Composable
internal fun RecordDialog(a: HotAction, onDismiss: () -> Unit, onSet: (Combo) -> Unit) {
    var hint by remember { mutableStateOf("请按下组合键，例如 Ctrl+Alt+L") }
    DisposableEffect(Unit) {
        val m = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        val h = KeyEventDispatcher { e ->
            if (e.id == KeyEvent.KEY_PRESSED) when (e.keyCode) {
                KeyEvent.VK_ESCAPE -> onDismiss()
                KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_WINDOWS -> Unit
                else -> Combo.of(e)?.let { onSet(it); onDismiss() } ?: run { hint = "要带 Ctrl 或 Alt，再加字母、数字、方向键或 F1–F12" }
            }
            true
        }
        m.addKeyEventDispatcher(h)
        onDispose { m.removeKeyEventDispatcher(h) }
    }
    AppDialog(onDismiss, title = { Text(a.title) }, text = { Text(hint) }, confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("取消") } })
}

/** 所有快捷键一览 */
@Composable
fun ShortcutsDialog(app: AppState, onDismiss: () -> Unit) {
    val groups = listOf(
        "视频" to listOf(
            "空格 / K" to "播放、暂停", "← →" to "后退、快进 5 秒（按住 → 为 2 倍速）", "Shift+← →" to "后退、快进 30 秒",
            "↑ ↓ / 滚轮" to "音量", "M" to "静音", "F / 回车 / 双击" to "全屏", "T" to "小窗置顶", "N / P" to "下一个、上一个",
            "Z / X" to "字幕提前、延后 0.1 秒", "[ / ]" to "字幕变小、变大", "Esc" to "退出全屏", "Backspace" to "返回",
        ),
        "图片" to listOf(
            "← →" to "上一张、下一张", "滚轮 / ↑ ↓" to "放大、缩小", "双击" to "放大 / 还原", "0 / 1" to "适应窗口、实际大小", "R / Shift+R" to "向右、向左旋转",
            "空格" to "幻灯片", "F / 回车" to "全屏", "Home / End" to "第一张、最后一张",
        ),
        "小说" to listOf(
            "→ ↓ / 空格 / 滚轮" to "下一页", "← ↑ / Shift+空格" to "上一页", "Home / End" to "本章开头、末尾", "[ / ]" to "上一章、下一章", "+ / −" to "字号变大、变小",
            "T" to "目录和书签", "S" to "排版和主题", "B" to "加书签、去掉书签", "N" to "夜间、白天", "Ctrl+F" to "在书里搜索", "F / 回车" to "全屏", "右键一段文字" to "复制、替换错字、设为章节",
        ),
        "听歌或浏览时" to listOf("空格" to "播放、暂停", "Ctrl+← →" to "上一个、下一个", "Ctrl+↑ ↓" to "音量", "T（正在播放页）" to "小窗置顶", "Esc（小窗里）" to "回到大窗口"),
        "浏览" to listOf("Esc / 鼠标后退键" to "返回", "Ctrl+F" to "搜索（首页搜所有媒体库）", "F1" to "这个列表"),
        "任何地方（可以在设置 → 快捷键里改）" to HotAction.entries.mapNotNull { a -> app.hotkey(a).takeIf { it.isNotEmpty() }?.let { it to a.title } },
    )
    AppDialog(
        onDismiss, title = { Text("快捷键") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                groups.filter { it.second.isNotEmpty() }.forEach { (t, l) ->
                    Text(t, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    l.forEach { (k, v) -> Row(Modifier.padding(vertical = 2.dp)) { Text(k, Modifier.width(170.dp)); Text(v, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                    Spacer(Modifier.height(Dimens.md))
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("关闭") } },
    )
}
