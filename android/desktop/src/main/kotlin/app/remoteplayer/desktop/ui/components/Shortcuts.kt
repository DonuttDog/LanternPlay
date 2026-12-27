package app.remoteplayer.desktop.ui.components

// 快捷键：读当前设置、录入新组合键、F1 的快捷键一览

import app.remoteplayer.desktop.win.shownHotkey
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
import app.remoteplayer.i18n.*
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent

/** 当前生效的快捷键：用户设过的优先，否则用默认值 */
fun AppState.hotkey(a: HotAction): String = store.data.value.hotkeys[a.id] ?: a.default

/** 按下组合键来设置。录制期间用 AWT 拦下按键，免得触发别的功能 */
@Composable
internal fun RecordDialog(a: HotAction, onDismiss: () -> Unit, onSet: (Combo) -> Unit) {
    var hint by remember { mutableStateOf(tr(MR.strings.press_a_key_combination_for_example)) }
    DisposableEffect(Unit) {
        val m = KeyboardFocusManager.getCurrentKeyboardFocusManager()
        val h = KeyEventDispatcher { e ->
            if (e.id == KeyEvent.KEY_PRESSED) when (e.keyCode) {
                KeyEvent.VK_ESCAPE -> onDismiss()
                KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_WINDOWS -> Unit
                else -> Combo.of(e)?.let { onSet(it); onDismiss() } ?: run { hint = tr(MR.strings.use_ctrl_or_alt_together_with_a_letter) }
            }
            true
        }
        m.addKeyEventDispatcher(h)
        onDispose { m.removeKeyEventDispatcher(h) }
    }
    AppDialog(onDismiss, title = { Text(a.title) }, text = { Text(hint) }, confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text(tr(MR.strings.cancel)) } })
}

/** 所有快捷键一览 */
@Composable
fun ShortcutsDialog(app: AppState, onDismiss: () -> Unit) {
    val groups = listOf(
        tr(MR.strings.videos) to listOf(
            tr(MR.strings.space_k) to tr(MR.strings.play_pause), "← →" to tr(MR.strings.back_forward_5_seconds_hold_for_2_speed), "Shift+← →" to tr(MR.strings.back_forward_30_seconds),
            tr(MR.strings.wheel) to tr(MR.strings.volume), "M" to tr(MR.strings.mute), tr(MR.strings.f_enter_double_click) to tr(MR.strings.full_screen), "T" to tr(MR.strings.mini_window_on_top), "N / P" to tr(MR.strings.next_previous),
            "Z / X" to tr(MR.strings.subtitles_0_1_seconds_earlier_later), "[ / ]" to tr(MR.strings.smaller_larger_subtitles), "Esc" to tr(MR.strings.exit_full_screen), "Backspace" to tr(MR.strings.back),
        ),
        tr(MR.strings.pictures) to listOf(
            "← →" to tr(MR.strings.previous_next_picture), tr(MR.strings.wheel_2) to tr(MR.strings.zoom_in_out), tr(MR.strings.double_click) to tr(MR.strings.zoom_in_reset), "0 / 1" to tr(MR.strings.fit_window_actual_size), "R / Shift+R" to tr(MR.strings.rotate_right_left),
            tr(MR.strings.space) to tr(MR.strings.slideshow), tr(MR.strings.f_enter) to tr(MR.strings.full_screen), "Home / End" to tr(MR.strings.first_last_picture),
        ),
        tr(MR.strings.books) to listOf(
            tr(MR.strings.space_wheel) to tr(MR.strings.next_page), tr(MR.strings.shift_space) to tr(MR.strings.previous_page), "Home / End" to tr(MR.strings.start_end_of_the_chapter), "[ / ]" to tr(MR.strings.previous_next_chapter), "+ / −" to tr(MR.strings.larger_smaller_text),
            "T" to tr(MR.strings.contents_and_bookmarks), "S" to tr(MR.strings.layout_and_themes), "B" to tr(MR.strings.add_remove_bookmark), "N" to tr(MR.strings.night_day), "Ctrl+F" to tr(MR.strings.search_in_this_book), tr(MR.strings.f_enter) to tr(MR.strings.full_screen), tr(MR.strings.right_click_a_paragraph) to tr(MR.strings.copy_replace_typos_make_a_chapter),
        ),
        tr(MR.strings.while_listening_or_browsing) to listOf(tr(MR.strings.space) to tr(MR.strings.play_pause), "Ctrl+← →" to tr(MR.strings.previous_next), "Ctrl+↑ ↓" to tr(MR.strings.volume), tr(MR.strings.t_on_the_now_playing_page) to tr(MR.strings.mini_window_on_top), tr(MR.strings.esc_in_the_mini_window) to tr(MR.strings.back_to_the_large_window)),
        tr(MR.strings.browsing) to listOf(tr(MR.strings.esc_mouse_back_button) to tr(MR.strings.back), "Ctrl+F" to tr(MR.strings.search_all_libraries_on_home), "F1" to tr(MR.strings.this_list)),
        tr(MR.strings.anywhere_change_them_in_settings) to HotAction.entries.mapNotNull { a -> app.hotkey(a).takeIf { it.isNotEmpty() }?.let { shownHotkey(it) to a.title } },
    )
    AppDialog(
        onDismiss, title = { Text(tr(MR.strings.keyboard_shortcuts)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                groups.filter { it.second.isNotEmpty() }.forEach { (t, l) ->
                    Text(t, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    l.forEach { (k, v) -> Row(Modifier.padding(vertical = 2.dp)) { Text(k, Modifier.width(170.dp)); Text(v, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                    Spacer(Modifier.height(Dimens.md))
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(tr(MR.strings.close)) } },
    )
}
