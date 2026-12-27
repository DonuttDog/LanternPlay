package app.remoteplayer.desktop.ui.settings

import app.remoteplayer.desktop.win.shownHotkey
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NoEncryption
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.net.AdminState
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.storage.LOCK_DELAYS
import app.remoteplayer.desktop.storage.lockDelayTitle
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.SettingsPage
import app.remoteplayer.desktop.ui.components.AppDialog
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.RecordDialog
import app.remoteplayer.desktop.ui.components.SetPinDialog
import app.remoteplayer.desktop.ui.components.UnlockDialog
import app.remoteplayer.desktop.ui.components.hotkey
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.iconOf
import app.remoteplayer.desktop.win.HotAction
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format

/** 把库设为私密 / 取消私密。设为私密要先有密码，再确认一次（可以顺便清掉已有的记录） */
class PrivacyToggle internal constructor(private val app: AppState, private val ask: (id: String, name: String, path: String) -> Unit) {
    fun toggle(id: String, name: String, path: String, on: Boolean) {
        if (on) ask(id, name, path)
        else app.requireUnlock { app.privateActions.setNormal(id); app.toast(tr(MR.strings.is_no_longer_private, name)) }
    }
}

@Composable
fun rememberPrivacyToggle(app: AppState): PrivacyToggle {
    var pending by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var needPin by remember { mutableStateOf(false) }
    val t = remember { PrivacyToggle(app) { id, name, path -> pending = Triple(id, name, path); needPin = !app.privacy.hasPin } }
    pending?.let { (id, name, path) ->
        // 先设密码：设好了接着问要不要设为私密，取消了就算了
        if (needPin) SetPinDialog(app, { needPin = false; if (!app.privacy.hasPin) pending = null }) {}
        else MakePrivateDialog(name, { pending = null }) { clear ->
            app.privateActions.setPrivate(id, path, clear)
            app.requireUnlock {} // 刚设置过密码时已经是解锁状态
            app.toast(tr(MR.strings.made_private_you_can_lock_it_at_any))
        }
    }
    return t
}

@Composable
private fun MakePrivateDialog(name: String, onDismiss: () -> Unit, onOk: (clear: Boolean) -> Unit) {
    var clear by remember { mutableStateOf(false) }
    AppDialog(
    onDismiss, title = { Text(tr(MR.strings.make_private_3, name)) },
    text = { Column {
        Text(
            tr(MR.strings.once_its_private_n_while_locked_home),
        )
        // 清掉就找不回来了：要自己勾，不跟「确定」放在一起
        Row(
            Modifier.fillMaxWidth().padding(top = Dimens.md).clip(MaterialTheme.shapes.small).toggleable(clear, role = Role.Checkbox) { clear = it }.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(clear, null, Modifier.padding(end = Dimens.sm))
            Column {
                Text(tr(MR.strings.also_clear_this_librarys_existing), style = MaterialTheme.typography.bodyMedium)
                Text(tr(MR.strings.recent_items_and_progress_this_cant_be), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } },
    confirmButton = { TextButton({ onDismiss(); onOk(clear) }) { Text(tr(MR.strings.make_private_2)) } },
    dismissButton = { QuietText(onDismiss) { Text(tr(MR.strings.cancel)) } },
    )
}

/** 设置 → 隐私与私密库：和手机上的「隐私」页对应 */
@Composable
fun PrivacyPage(app: AppState, s: AdminState?, toggle: PrivacyToggle, go: (SettingsPage) -> Unit) {
    val priv by app.privacy.state.collectAsState()
    val unlocked = priv.unlocked
    val lockDelay by app.privacy.lockDelaySec.collectAsState()
    val data by app.store.data.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    var recording by remember { mutableStateOf(false) }
    val hasPin = priv.hasPin
    // 开了「藏起私密库」且锁着：私密库那几组整个不显示，看起来像没用这个功能（长按首页标题解锁后才出现）
    val concealed = priv.concealed
    /** 放开限制、看私密库名字之类要先解锁；收紧随时可以 */
    fun guarded(f: () -> Unit) { if (!hasPin || unlocked) f() else app.requireUnlock(f) }

    PageTitle(tr(MR.strings.privacy_and_private_libraries))
    Note(tr(MR.strings.private_libraries_on_this_pc_need_a_pin))

    if (!concealed) SettingsGroup(tr(MR.strings.private_libraries_2)) {
        if (!hasPin) {
            SettingsCard(Icons.Rounded.Lock, tr(MR.strings.no_pin_set_yet), tr(MR.strings.once_you_set_a_pin_you_can_make)) {
                Button({ dialog = "pin" }) { Text(tr(MR.strings.set_a_pin)) }
            }
        } else {
            val names = s?.libraries?.filter { priv.isPrivateLibrary(it.id) }?.map { it.name }.orEmpty()
            SettingsCard(
                if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                when {
                    priv.count == 0 -> tr(MR.strings.no_private_libraries_yet)
                    unlocked && names.isNotEmpty() -> tr(MR.strings.private_libraries_3, names.joined())
                    else -> trn(MR.plurals.private_libraries_names_show_once, priv.count, priv.count)
                },
                if (unlocked) tr(MR.strings.unlocked) else tr(MR.strings.locked),
            ) {
                if (unlocked) QuietButton(app::lockPrivate) { Text(tr(MR.strings.lock_now)) } else Button({ app.requireUnlock {} }) { Text(tr(MR.strings.unlock)) }
            }
            SettingsCard(Icons.Rounded.LockClock, tr(MR.strings.lock_automatically), tr(MR.strings.if_music_from_a_private_library_is)) {
                ChoiceButton(LOCK_DELAYS, lockDelay.takeIf { it in LOCK_DELAYS } ?: 60, ::lockDelayTitle) { sec ->
                    // 改得更久（或从不）算放宽，要先解锁
                    val looser = sec < 0 || (lockDelay >= 0 && sec > lockDelay)
                    if (looser) guarded { app.privacy.setLockDelay(sec) } else app.privacy.setLockDelay(sec)
                }
            }
            val k = app.hotkey(HotAction.PANIC)
            SettingsCard(
                Icons.Rounded.Keyboard, tr(MR.strings.boss_key),
                if (k.isEmpty()) tr(MR.strings.not_set_yet_once_set_pressing_it_in_any) else tr(MR.strings.press_in_any_program_to_pause_playback, shownHotkey(k)),
            ) {
                QuietButton({ recording = true }) { Text(shownHotkey(k).ifEmpty { tr(MR.strings.settings) }) }
                if (k.isNotEmpty()) QuietText({ app.store.update { it.copy(hotkeys = it.hotkeys + (HotAction.PANIC.id to "")) } }) { Text(tr(MR.strings.clear)) }
            }
            SwitchCard(
                Icons.Rounded.VisibilityOff, tr(MR.strings.hide_private_libraries),
                tr(MR.strings.while_locked_home_and_the_settings),
                priv.hideEntry,
            ) { on -> if (on) dialog = "hide" else app.privacy.setHideEntry(false) }
            SettingsCard(Icons.Rounded.Password, tr(MR.strings.change_pin), null, onClick = { dialog = "change" })
            SettingsCard(Icons.Rounded.NoEncryption, tr(MR.strings.turn_off_private_libraries), tr(MR.strings.makes_all_private_libraries_normal_and), danger = true, onClick = { dialog = "off" })
        }
    }

    if (s != null && s.libraries.isNotEmpty() && (unlocked || !hasPin)) SettingsGroup(tr(MR.strings.which_libraries_are_private)) {
        s.libraries.forEach { lib ->
            SwitchCard(iconOf(lib), lib.name, Format.counts(lib, books = true).ifEmpty { null }, priv.isPrivateLibrary(lib.id)) { on -> toggle.toggle(lib.id, lib.name, lib.path, on) }
        }
    } else if (hasPin && !unlocked && priv.count > 0 && !concealed) SettingsGroup(tr(MR.strings.which_libraries_are_private)) {
        SettingsCard(Icons.Rounded.Lock, tr(MR.strings.unlock_to_change_this), null) { Button({ app.requireUnlock {} }) { Text(tr(MR.strings.unlock)) } }
    }

    if (hasPin && !concealed) SettingsGroup(tr(MR.strings.allowed_in_private_libraries), tr(MR.strings.everything_except_remember_progress_is)) {
        fun set(a: PrivateAllow, on: Boolean) { if (on) guarded { app.privateActions.setAllowed(a, true) } else app.privateActions.setAllowed(a, false) }
        SwitchCard(
            Icons.Rounded.Bookmark, tr(MR.strings.remember_progress),
            tr(MR.strings.continue_videos_comics_and_books_where),
            priv.allows(PrivateAllow.PROGRESS),
        ) { on -> if (on) set(PrivateAllow.PROGRESS, true) else dialog = "progressOff" }
        SwitchCard(
            Icons.Rounded.History, tr(MR.strings.list_of_recently_played_items),
            tr(MR.strings.shown_on_the_unlocked_private_page),
            priv.allows(PrivateAllow.HISTORY),
        ) { set(PrivateAllow.HISTORY, it) }
        SwitchCard(Icons.Rounded.Image, tr(MR.strings.thumbnails_and_covers_on_the_private_2), tr(MR.strings.only_file_names_are_shown_when_off), priv.allows(PrivateAllow.RECENT_THUMBS)) { set(PrivateAllow.RECENT_THUMBS, it) }
        SwitchCard(Icons.Rounded.Lyrics, tr(MR.strings.desktop_lyrics), tr(MR.strings.also_shows_desktop_lyrics_for_songs_in), priv.allows(PrivateAllow.DESKTOP_LYRICS)) { set(PrivateAllow.DESKTOP_LYRICS, it) }
        SwitchCard(Icons.Rounded.Notifications, tr(MR.strings.titles_on_the_tray_icon), tr(MR.strings.when_off_the_tray_tooltip_and_menu_show), priv.allows(PrivateAllow.MEDIA_INFO)) { set(PrivateAllow.MEDIA_INFO, it) }
        SwitchCard(
            Icons.Rounded.Screenshot, tr(MR.strings.screenshots_recordings_and_screen),
            tr(MR.strings.when_off_a_player_window_showing),
            priv.allows(PrivateAllow.CAPTURE),
        ) { set(PrivateAllow.CAPTURE, it) }
    }

    SettingsGroup(tr(MR.strings.history), tr(MR.strings.applies_to_all_libraries)) {
        SwitchCard(Icons.Rounded.OndemandVideo, tr(MR.strings.record_recently_watched_and_progress), tr(MR.strings.when_off_videos_always_start_from_the), !data.noVideoHistory) { on -> app.store.update { it.copy(noVideoHistory = !on) } }
        SwitchCard(Icons.Rounded.MusicNote, tr(MR.strings.record_recently_listened), tr(MR.strings.when_off_your_place_in_long_audio_isnt), !data.noMusicHistory) { on -> app.store.update { it.copy(noMusicHistory = !on) } }
    }
    SettingsGroup(tr(MR.strings.clear_history_2), tr(MR.strings.progress_syncs_with_phones_clearing)) {
        SettingsCard(Icons.Rounded.History, tr(MR.strings.clear_recently_watched), null, onClick = { dialog = "clearVideo" })
        SettingsCard(Icons.Rounded.MusicNote, tr(MR.strings.clear_recently_listened), null, onClick = { dialog = "clearMusic" })
        SettingsCard(Icons.Rounded.Bookmark, tr(MR.strings.clear_video_progress_and_watched_marks), tr(MR.strings.progress_already_synced_with_phones), onClick = { dialog = "clearPos" })
        SettingsCard(Icons.AutoMirrored.Rounded.MenuBook, tr(MR.strings.clear_your_place_in_books_and_pictures), tr(MR.strings.these_are_also_removed_from_continue_on), onClick = { dialog = "clearRead" })
        SettingsCard(Icons.Rounded.DeleteSweep, tr(MR.strings.clear_everything), tr(MR.strings.recent_items_progress_reading_positions), danger = true, onClick = { dialog = "clearAll" })
    }

    if (recording) RecordDialog(HotAction.PANIC, { recording = false }) { c -> app.store.update { it.copy(hotkeys = it.hotkeys + (HotAction.PANIC.id to c.toString())) } }
    when (dialog) {
        "progressOff" -> AppDialog(
            { dialog = null }, title = { Text(tr(MR.strings.stop_remembering_progress)) },
            text = { Text(tr(MR.strings.clear_whats_already_remembered_in)) },
            confirmButton = {
                Row {
                    TextButton({ dialog = null; app.privateActions.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true); app.toast(tr(MR.strings.nothing_new_will_be_remembered_and_what)) }) { Text(tr(MR.strings.clear_it_too), color = MaterialTheme.colorScheme.error) }
                    TextButton({ dialog = null; app.privateActions.setAllowed(PrivateAllow.PROGRESS, false); app.toast(tr(MR.strings.nothing_new_will_be_remembered_whats)) }) { Text(tr(MR.strings.just_stop_remembering)) }
                }
            },
            dismissButton = { QuietText({ dialog = null }) { Text(tr(MR.strings.cancel)) } },
        )
        "pin" -> SetPinDialog(app, { dialog = null }) { app.toast(tr(MR.strings.pin_set_you_can_now_make_libraries)) }
        "hide" -> Confirm(
            tr(MR.strings.hide_private_libraries_2),
            tr(MR.strings.while_locked_home_no_longer_shows) + "\n\n" +
                tr(MR.strings.to_open_them_press_and_hold_app_at_the_2) + "\n\n" + tr(MR.strings.please_remember_this_its_also_in_the),
            tr(MR.strings.hide), { dialog = null },
        ) { app.privacy.setHideEntry(true); app.toast(tr(MR.strings.hidden_once_locked_home_and_the)) }
        "change" -> UnlockDialog(app, tr(MR.strings.enter_your_current_pin), { if (dialog == "change") dialog = null }) { dialog = "newPin" }
        "newPin" -> SetPinDialog(app, { dialog = null }) { app.toast(tr(MR.strings.pin_changed)) }
        "off" -> UnlockDialog(app, tr(MR.strings.enter_your_pin_to_turn_off_private), { if (dialog == "off") dialog = null }) { dialog = "offConfirm" }
        "offConfirm" -> Confirm(tr(MR.strings.turn_off_private_libraries_2), tr(MR.strings.all_private_libraries_become_normal_and_2), tr(MR.strings.turn_off), { dialog = null }) {
            app.privateActions.turnOff(); app.toast(tr(MR.strings.private_libraries_turned_off))
        }
        "clearVideo" -> Confirm(tr(MR.strings.clear_recently_watched_2), tr(MR.strings.only_the_list_is_cleared_progress_isnt), tr(MR.strings.clear), { dialog = null }) { app.store.records.clearRecents(music = false); app.toast(tr(MR.strings.cleared)) }
        "clearMusic" -> Confirm(tr(MR.strings.clear_recently_listened_2), tr(MR.strings.your_place_in_long_audio_is_cleared_too), tr(MR.strings.clear), { dialog = null }) { app.store.records.clearRecents(music = true); app.toast(tr(MR.strings.cleared)) }
        "clearPos" -> Confirm(tr(MR.strings.clear_video_progress_on_this_pc), tr(MR.strings.watched_marks_are_removed_too_progress), tr(MR.strings.clear), { dialog = null }) { app.store.records.clearPositions(); app.toast(tr(MR.strings.cleared)) }
        "clearRead" -> Confirm(tr(MR.strings.clear_your_place_in_books_and_pictures_2), tr(MR.strings.they_will_open_from_the_beginning), tr(MR.strings.clear), { dialog = null }) { app.store.records.clearReading(); app.toast(tr(MR.strings.cleared)) }
        "clearAll" -> Confirm(tr(MR.strings.clear_everything_2), tr(MR.strings.recent_items_video_progress_your_place) +
            // 藏起了私密库又锁着时，这里也不提它
            (if (priv.count > 0 && !concealed) "\n\n" + tr(MR.strings.private_libraries_are_cleared_too_what_3) else "") +
            "\n\n" + tr(MR.strings.bookmarks_favorites_settings_libraries), tr(MR.strings.clear_everything), { dialog = null }) {
            app.store.records.clearAllHistory(); app.toast(tr(MR.strings.all_playback_history_cleared))
        }
    }
}
