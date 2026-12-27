package app.remoteplayer.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NoEncryption
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.remoteplayer.App
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.PrivateCacheKeep
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.MissingLibrariesDialog
import app.remoteplayer.ui.components.OptionDialog
import app.remoteplayer.ui.components.missingLibraries
import app.remoteplayer.ui.components.SetPinDialog
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SettingsGroup
import app.remoteplayer.ui.components.ShieldScreen
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.components.UnlockDialog
import app.remoteplayer.ui.components.biometricAvailable
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Format

private val lockDelays = listOf(0, 60, 300, 1800)
private fun delayTitle(s: Int) = when (s) { 0 -> tr(MR.strings.as_soon_as_you_leave_the_app); 60 -> tr(MR.strings.n1_minute_after_leaving); 300 -> tr(MR.strings.n5_minutes_after_leaving); else -> tr(MR.strings.n30_minutes_after_leaving) }

/** 隐私：私密媒体库的密码与锁定、播放记录开关、一键清除 */
@Composable
internal fun PrivacySettings(onBack: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val p = app.privacy
    val st = app.settings
    val priv = privateNow()
    val hasPin = priv.hasPin
    val unlocked = priv.unlocked
    val none = priv.count == 0
    // 这里会列出私密库的名字：解锁后同样先清掉已经移除的
    val missing = if (unlocked) missingLibraries() else emptyList()
    val bio by p.biometric.collectAsState()
    val delay by p.lockDelaySec.collectAsState()
    // 开了「藏起私密库」且锁着：私密库那几节整个不显示，看起来像没用这个功能（长按首页标题解锁后才出现）
    val concealed = priv.concealed
    val noMusic by st.noMusicHistory.state.collectAsState()
    val noVideo by st.noVideoHistory.state.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    /** 需要先解锁才能做的操作 */
    var afterUnlock by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(f: () -> Unit) { if (!hasPin || unlocked) f() else afterUnlock = f }

    SettingsPageScaffold(tr(MR.strings.privacy), onBack) {
      if (!concealed) {
        SettingsGroup(tr(MR.strings.private_libraries_2)) {
            Text(
                tr(MR.strings.press_and_hold_a_library_on_home_to),
                Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.xs),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!hasPin) {
                SettingRow(Icons.Rounded.Password, tr(MR.strings.set_a_pin), tr(MR.strings.then_you_can_make_libraries_private)) { dialog = "pin" }
            } else {
                val names = priv.eachLibrary { id -> Root.of(id).title.takeIf { id !in missing } }.filterNotNull()
                if (unlocked && !none) ShieldScreen() // 下面列着私密库的名字
                SettingRow(
                    if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    if (none) tr(MR.strings.no_private_libraries_yet) else if (unlocked && names.isNotEmpty()) tr(MR.strings.private_libraries_3, names.joined()) else if (unlocked) tr(MR.strings.private_libraries_2) else tr(MR.strings.private_libraries_names_show_once, priv.count),
                    if (unlocked) tr(MR.strings.unlocked_tap_to_lock_now) else tr(MR.strings.locked_tap_to_unlock),
                ) { if (unlocked) { p.lock(); AppMessages.show(tr(MR.strings.locked)) } else afterUnlock = {} }
                if (missing.isNotEmpty()) SettingRow(Icons.AutoMirrored.Rounded.HelpOutline, trn(MR.plurals.missing_libraries, missing.size, missing.size), tr(MR.strings.not_on_the_pcs_list_tap_to_check)) { dialog = "missing" }
                SettingRow(Icons.Rounded.LockClock, tr(MR.strings.lock_automatically), delayTitle(delay)) { dialog = "delay" }
                SwitchRow(
                    Icons.Rounded.VisibilityOff, tr(MR.strings.hide_private_libraries),
                    tr(MR.strings.home_never_mentions_private_libraries), priv.hideEntry,
                ) { if (it) dialog = "hide" else p.setHideEntry(false) }
                if (biometricAvailable(ctx)) SwitchRow(Icons.Rounded.Fingerprint, tr(MR.strings.unlock_with_fingerprint), tr(MR.strings.you_can_still_enter_the_pin_if_it), bio) { p.setBiometric(it) }
                SettingRow(Icons.Rounded.Password, tr(MR.strings.change_pin), if (bio && biometricAvailable(ctx)) tr(MR.strings.forgot_the_old_one_you_can_also_reset) else null) { dialog = "pin" }
                SettingRow(Icons.Rounded.NoEncryption, tr(MR.strings.turn_off_private_libraries), tr(MR.strings.makes_all_libraries_normal_and_deletes), titleColor = MaterialTheme.colorScheme.error) { dialog = "off" }
            }
        }

        if (hasPin) {
            SettingsGroup(tr(MR.strings.allowed_in_private_libraries)) {
                Text(
                    tr(MR.strings.progress_and_recent_items_are_only_used),
                    Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.xs),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 放开限制要先解锁；收紧随时可以
                fun set(what: PrivateAllow, on: Boolean) { if (on) guarded { app.privateActions.setAllowed(what, true) } else app.privateActions.setAllowed(what, false) }
                SwitchRow(Icons.Rounded.Lyrics, tr(MR.strings.floating_lyrics), tr(MR.strings.also_shows_floating_lyrics_for_songs_in), priv.allows(PrivateAllow.DESKTOP_LYRICS)) { set(PrivateAllow.DESKTOP_LYRICS, it) }
                SwitchRow(Icons.Rounded.Subtitles, tr(MR.strings.status_bar_lyrics), tr(MR.strings.lyrics_and_titles_appear_in_the_status), priv.allows(PrivateAllow.STATUS_LYRICS)) { set(PrivateAllow.STATUS_LYRICS, it) }
                SwitchRow(Icons.Rounded.Notifications, tr(MR.strings.titles_in_notifications_on_the_lock), tr(MR.strings.includes_covers_and_lyrics_as_media), priv.allows(PrivateAllow.MEDIA_INFO)) { set(PrivateAllow.MEDIA_INFO, it) }
                SwitchRow(Icons.Rounded.Screenshot, tr(MR.strings.screenshots_and_screen_recording), tr(MR.strings.the_screen_also_shows_in_recent_apps), priv.allows(PrivateAllow.CAPTURE)) { set(PrivateAllow.CAPTURE, it) }
                SwitchRow(Icons.Rounded.PictureInPicture, tr(MR.strings.picture_in_picture), tr(MR.strings.videos_in_private_libraries_can_also), priv.allows(PrivateAllow.PIP)) { set(PrivateAllow.PIP, it) }
                SwitchRow(
                    Icons.Rounded.Bookmark, tr(MR.strings.remember_progress),
                    tr(MR.strings.videos_continue_from_where_you_stopped),
                    priv.allows(PrivateAllow.PROGRESS),
                ) { on ->
                    if (on) set(PrivateAllow.PROGRESS, true) else dialog = "progressOff"
                }
                SwitchRow(
                    Icons.Rounded.History, tr(MR.strings.list_of_recently_played_items),
                    tr(MR.strings.only_shown_on_the_unlocked_private_page),
                    priv.allows(PrivateAllow.HISTORY),
                ) { set(PrivateAllow.HISTORY, it) }
                SwitchRow(
                    Icons.Rounded.Image, tr(MR.strings.thumbnails_and_covers_on_the_private), tr(MR.strings.pictures_from_videos_and_comics_only),
                    priv.allows(PrivateAllow.RECENT_THUMBS),
                ) { set(PrivateAllow.RECENT_THUMBS, it) }
            }
        }

        if (hasPin) {
            SettingsGroup(tr(MR.strings.picture_cache_for_private_libraries)) {
                val keep by p.cacheKeep.collectAsState()
                var bytes by remember { mutableStateOf<Long?>(null) }
                LaunchedEffect(keep, dialog) { bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.cacheBytes(privateOnly = true) } }
                Text(
                    tr(MR.strings.thumbnails_and_pictures_youve_viewed_in),
                    Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.xs),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingRow(Icons.Rounded.LockClock, tr(MR.strings.how_long_to_keep_it), tr(MR.strings.text_4, keep.title, keep.summary)) { dialog = "cacheKeep" }
                SettingRow(
                    Icons.Rounded.DeleteSweep, tr(MR.strings.delete_the_private_picture_cache_now), bytes?.let { if (it > 0) tr(MR.strings.using, Format.size(it)) else tr(MR.strings.nothing_cached) },
                    titleColor = MaterialTheme.colorScheme.error,
                ) { dialog = "clearPrivateCache" }
            }
        }

      }

        SettingsGroup(tr(MR.strings.history)) {
            SwitchRow(Icons.Rounded.MusicNote, tr(MR.strings.record_recently_listened), tr(MR.strings.when_off_no_library_is_recorded_and), !noMusic) { st.noMusicHistory.set(!it) }
            SwitchRow(Icons.Rounded.OndemandVideo, tr(MR.strings.record_recently_watched_and_progress), tr(MR.strings.when_off_your_place_isnt_recorded_or), !noVideo) { st.noVideoHistory.set(!it) }
        }

        SettingsGroup(tr(MR.strings.clear_history_2)) {
            SettingRow(Icons.Rounded.MusicNote, tr(MR.strings.clear_recently_listened), null) { dialog = "clearMusic" }
            SettingRow(Icons.Rounded.History, tr(MR.strings.clear_recently_watched_and_video), if (concealed || none) tr(MR.strings.also_clears_your_place_in_every_video) else tr(MR.strings.also_clears_playback_progress_of_videos)) { dialog = "clearVideo" }
            SettingRow(Icons.Rounded.Search, tr(MR.strings.clear_search_history), null) { dialog = "clearSearch" }
            SettingRow(Icons.Rounded.DeleteSweep, tr(MR.strings.clear_everything), tr(MR.strings.you_can_also_press_and_hold_the_app), titleColor = MaterialTheme.colorScheme.error) { dialog = "clearAll" }
            Text(
                tr(MR.strings.playback_progress_on_the_pc_is_shared),
                Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    afterUnlock?.let { f -> UnlockDialog(onUnlocked = { afterUnlock = null; f() }, onDismiss = { afterUnlock = null }) }
    when (dialog) {
        "missing" -> if (missing.isNotEmpty()) MissingLibrariesDialog(missing) { dialog = null }
        "pin" -> SetPinDialog(onDone = { dialog = null; AppMessages.show(tr(MR.strings.pin_saved)) }, onDismiss = { dialog = null })
        "cacheKeep" -> OptionDialog(tr(MR.strings.how_long_to_keep_the_private_picture), PrivateCacheKeep.entries, app.privacy.cacheKeep.collectAsState().value, { tr(MR.strings.text_4, it.title, it.summary) }, { p.setCacheKeep(it) }, { dialog = null })
        "clearPrivateCache" -> ConfirmDialog(tr(MR.strings.delete_the_private_picture_cache), tr(MR.strings.thumbnails_and_pictures_youve_viewed), tr(MR.strings.delete), destructive = true,
            onConfirm = {
                dialog = null
                Thread { app.clearPrivateCache() }.start()
                AppMessages.show(tr(MR.strings.private_picture_cache_deleted))
            }, onDismiss = { dialog = null })
        "delay" -> OptionDialog(tr(MR.strings.lock_automatically), lockDelays, delay, ::delayTitle, { p.setLockDelay(it) }, { dialog = null })
        "hide" -> ConfirmDialog(
            tr(MR.strings.hide_private_libraries_2),
            tr(MR.strings.home_no_longer_shows_private_libraries) + "\n\n" +
                tr(MR.strings.to_open_them_press_and_hold_app_at_the) + "\n\n" +
                tr(MR.strings.please_remember_this_its_also_in_the),
            tr(MR.strings.hide),
            onConfirm = { p.setHideEntry(true); dialog = null; AppMessages.show(tr(MR.strings.hidden_once_locked_home_and_the)) }, onDismiss = { dialog = null },
        )
        "off" -> ConfirmDialog(
            tr(MR.strings.turn_off_private_libraries_2), tr(MR.strings.all_private_libraries_become_normal_and), tr(MR.strings.turn_off), destructive = true,
            onConfirm = { dialog = null; guarded { app.privateActions.turnOff(); AppMessages.show(tr(MR.strings.private_libraries_turned_off)) } }, onDismiss = { dialog = null },
        )
        "progressOff" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(tr(MR.strings.stop_remembering_progress)) },
            text = { Text(tr(MR.strings.clear_whats_already_remembered_in)) },
            confirmButton = { TextButton({ app.privateActions.setAllowed(PrivateAllow.PROGRESS, false); dialog = null; AppMessages.show(tr(MR.strings.nothing_new_will_be_remembered_whats)) }) { Text(tr(MR.strings.just_stop_remembering)) } },
            dismissButton = {
                TextButton({
                    app.privateActions.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true)
                    dialog = null; AppMessages.show(tr(MR.strings.nothing_new_will_be_remembered_and_what))
                }) { Text(tr(MR.strings.clear_it_too), color = MaterialTheme.colorScheme.error) }
            },
        )
        "clearMusic" -> ConfirmDialog(tr(MR.strings.clear_recently_listened_2), tr(MR.strings.your_place_in_long_audio_is_cleared_too), tr(MR.strings.clear), destructive = true,
            onConfirm = { app.store.records.clearRecents(music = true); dialog = null; AppMessages.show(tr(MR.strings.cleared)) }, onDismiss = { dialog = null })
        "clearVideo" -> ConfirmDialog(tr(MR.strings.clear_recently_watched_and_video_2), sentences(tr(MR.strings.this_clears_what_this_phone_remembers), tr(MR.strings.private_libraries_arent_affected).takeIf { !concealed && !none }), tr(MR.strings.clear), destructive = true,
            onConfirm = { app.store.records.clearRecents(music = false); app.store.records.clearPositions(); dialog = null; AppMessages.show(tr(MR.strings.cleared)) }, onDismiss = { dialog = null })
        "clearSearch" -> ConfirmDialog(tr(MR.strings.clear_search_history_2), null, tr(MR.strings.clear), destructive = true,
            onConfirm = { st.searchHistory.set(""); dialog = null; AppMessages.show(tr(MR.strings.cleared)) }, onDismiss = { dialog = null })
        "clearAll" -> ConfirmDialog(tr(MR.strings.clear_everything_2), clearAllText(), tr(MR.strings.clear_everything), destructive = true,
            onConfirm = { clearAllHistory(); dialog = null; AppMessages.show(tr(MR.strings.all_playback_history_cleared)) }, onDismiss = { dialog = null })
    }
}

/** 「全部清除」会清掉什么（设置页和桌面快捷方式共用）。藏起了私密库又锁着时，这里也不提它 */
fun clearAllText(inSettings: Boolean = true): String {
    val private = App.get().privacy.now.let { it.count > 0 && !it.concealed }
    return listOfNotNull(
        tr(MR.strings.recent_continue_your_place_in_videos),
        if (!private) null
        else if (inSettings) tr(MR.strings.private_libraries_are_cleared_too_what)
        else tr(MR.strings.private_libraries_are_cleared_too_what_2),
        tr(MR.strings.favorites_bookmarks_downloads_and_files),
    ).joinToString("\n\n")
}

/** 一键清除（设置页和桌面快捷方式共用） */
fun clearAllHistory() {
    val app = App.get()
    app.store.records.clearAllHistory()
    Thread { app.clearPrivateCache() }.start() // 一键清除时私密库的图片缓存也一起删
    app.settings.searchHistory.set("")
}
