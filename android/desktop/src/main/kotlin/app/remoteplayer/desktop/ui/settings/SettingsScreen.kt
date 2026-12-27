package app.remoteplayer.desktop.ui.settings

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.net.AdminDevice
import app.remoteplayer.desktop.net.AdminLibrary
import app.remoteplayer.desktop.net.AdminState
import app.remoteplayer.i18n.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.File
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.SettingsPage
import app.remoteplayer.desktop.ui.components.ErrorState
import app.remoteplayer.desktop.ui.components.Loading
import app.remoteplayer.desktop.ui.components.SearchField
import app.remoteplayer.desktop.ui.components.TipButton
import app.remoteplayer.desktop.ui.theme.Dimens

/** 服务端的设置（媒体库、手机）：只有本机播放器能改，服务端也只接受本机请求 */
class AdminModel(val app: AppState) {
    var state by mutableStateOf<AdminState?>(null)
    var error by mutableStateOf<String?>(null)
    var reload by mutableIntStateOf(0)

    /** 执行一次修改，失败时提示，最后刷新 */
    fun act(block: suspend () -> Unit) {
        app.scope.launch {
            runCatching { block() }.onFailure { app.toast(it.message ?: tr(MR.strings.something_went_wrong)) }
            reload++
        }
    }

    fun updateLibrary(lib: AdminLibrary, body: JsonObject) = act { app.api.updateLibrary(lib.id, body) }
    fun updateDevice(d: AdminDevice, body: JsonObject) = act { app.api.updateDevice(d.id, body) }
}

/**
 * 设置：左边分类导航（可以搜索），右边是这一类的设置卡片。参照 Windows 11 的设置。
 * 媒体库点进去是它自己的详细设置（[lib]），按 Esc 或返回回到列表。
 */
@Composable
fun SettingsScreen(app: AppState, initial: SettingsPage, lib: String?) {
    var page by rememberSaveable { mutableStateOf(initial) }
    var query by rememberSaveable { mutableStateOf("") }
    val admin = remember { AdminModel(app) }
    LaunchedEffect(admin.reload) {
        runCatching { app.api.adminState() }.onSuccess { admin.state = it; admin.error = null }.onFailure { admin.error = it.message ?: tr(MR.strings.couldnt_read_the_settings) }
    }
    var adding by remember { mutableStateOf<File?>(null) }
    LaunchedEffect(app.folderToAdd) { app.folderToAdd?.let { adding = it; app.folderToAdd = null } }
    val privacy = rememberPrivacyToggle(app)
    val scope = rememberCoroutineScope()
    fun go(p: SettingsPage) {
        query = ""
        if (lib != null) app.nav.switchSettings(p) else page = p
    }
    fun add() { scope.launch { chooseFolder(null)?.let { adding = it } } }
    val shownPage = if (lib != null) SettingsPage.LIBRARIES else page

    Row(Modifier.fillMaxSize()) {
        // 左边：返回、搜索、分类
        Column(Modifier.width(264.dp).fillMaxHeight().padding(start = Dimens.sm, end = Dimens.md)) {
            Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                TipButton(Icons.AutoMirrored.Rounded.ArrowBack, tr(MR.strings.back_esc), onClick = app.nav::back)
                Text(tr(MR.strings.settings), Modifier.padding(start = Dimens.sm), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            SearchField(query, { query = it }, tr(MR.strings.search_settings), Modifier.fillMaxWidth().padding(start = Dimens.xs, bottom = Dimens.md))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Dimens.xs), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsPage.entries.forEach { p -> NavItem(p.icon, p.title, p == shownPage && query.isBlank()) { go(p) } }
            }
        }
        // 右边：内容
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = Dimens.lg, end = Dimens.xxl, bottom = Dimens.xxl)) {
                Column(Modifier.widthIn(max = 920.dp)) {
                    val s = admin.state
                    when {
                        query.isNotBlank() -> SearchResults(query) { go(it) }
                        shownPage.needsAdmin && s == null -> {
                            PageTitle(shownPage.title)
                            if (admin.error != null) ErrorState(admin.error!!) { admin.reload++ } else Loading()
                        }
                        else -> when (shownPage) {
                            SettingsPage.LIBRARIES -> if (lib != null) LibraryPage(app, admin, s!!, lib, privacy) else LibrariesPage(app, s!!, ::add)
                            SettingsPage.DEVICES -> DevicesPage(app, admin, s!!) { go(SettingsPage.LIBRARIES) }
                            SettingsPage.REMOTE -> RemotePage(app, admin, s!!)
                            SettingsPage.PRIVACY -> PrivacyPage(app, s, privacy) { go(it) }
                            SettingsPage.APPEARANCE -> AppearancePage(app)
                            SettingsPage.PLAYBACK -> PlaybackPage(app)
                            SettingsPage.HOTKEYS -> HotkeysPage(app)
                            SettingsPage.SYSTEM -> SystemPage(app)
                            SettingsPage.ABOUT -> AboutPage(app)
                        }
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = Dimens.sm))
        }
    }

    adding?.let { dir ->
        AddLibraryDialog(dir, onDismiss = { adding = null }) { name ->
            adding = null
            admin.act { app.api.addLibrary(name, dir.absolutePath, shareAll = false); app.toast(tr(MR.strings.added_scanning, name)) }
        }
    }
}

private val SettingsPage.needsAdmin get() = this == SettingsPage.LIBRARIES || this == SettingsPage.DEVICES || this == SettingsPage.REMOTE

/** 页面大标题；[parent] 不为空时显示成「媒体库 › 名称」，点前半截回去 */
@Composable
internal fun PageTitle(title: String, parent: String? = null, onParent: () -> Unit = {}, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
        if (parent != null) {
            TextButton(onParent) { Text(parent, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text("›", Modifier.padding(horizontal = Dimens.xs), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun Note(text: String) = Text(text, Modifier.padding(bottom = Dimens.md), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ---------- 搜索 ----------

private class Hit(val page: SettingsPage, val title: String, val words: String = "")

private val INDEX get() = listOf(
    Hit(SettingsPage.LIBRARIES, tr(MR.strings.add_library), tr(MR.strings.add_folder_new_library)),
    Hit(SettingsPage.LIBRARIES, tr(MR.strings.rename_library), tr(MR.strings.name_rename_title)),
    Hit(SettingsPage.LIBRARIES, tr(MR.strings.share_with_phones), tr(MR.strings.share_device_phone)),
    Hit(SettingsPage.LIBRARIES, tr(MR.strings.subfolders_only_visible_on_this_pc), tr(MR.strings.hide_subfolder_private_phone)),
    Hit(SettingsPage.LIBRARIES, tr(MR.strings.remove_library), tr(MR.strings.delete_remove)),
    Hit(SettingsPage.DEVICES, tr(MR.strings.pairing_code), tr(MR.strings.pair_connect_phone_code)),
    Hit(SettingsPage.DEVICES, tr(MR.strings.paired_phones), tr(MR.strings.device_remove_phone)),
    Hit(SettingsPage.DEVICES, tr(MR.strings.allow_phones_to_edit_lyrics), tr(MR.strings.lyrics_edit)),
    Hit(SettingsPage.REMOTE, tr(MR.strings.built_in_network_tailscale), tr(MR.strings.internet_remote_away_outside_tailscale)),
    Hit(SettingsPage.REMOTE, tr(MR.strings.libraries_and_phones_with_internet), tr(MR.strings.internet_remote)),
    Hit(SettingsPage.PRIVACY, tr(MR.strings.private_libraries_and_pin), tr(MR.strings.password_pin_lock_private_hide)),
    Hit(SettingsPage.PRIVACY, tr(MR.strings.lock_automatically), tr(MR.strings.lock_time_minimize_background)),
    Hit(SettingsPage.PRIVACY, tr(MR.strings.boss_key_pause_lock_and_hide_the_window), tr(MR.strings.shortcut_hotkey_hide_lock_panic)),
    Hit(SettingsPage.PRIVACY, tr(MR.strings.progress_and_recent_items_in_private), tr(MR.strings.progress_history_recent)),
    Hit(SettingsPage.PRIVACY, tr(MR.strings.screenshots_recordings_and_screen), tr(MR.strings.screenshot_recording_share_screen)),
    Hit(SettingsPage.PRIVACY, tr(MR.strings.record_recently_watched_and_listened), tr(MR.strings.dont_save_history_progress)),
    Hit(SettingsPage.PRIVACY, tr(MR.strings.clear_playback_history), tr(MR.strings.clear_delete_history_progress_recent)),
    Hit(SettingsPage.APPEARANCE, tr(MR.strings.dark_or_light), tr(MR.strings.dark_light_theme_follow_windows)),
    Hit(SettingsPage.APPEARANCE, tr(MR.strings.language), "language 语言 english 中文"), // 不翻：看不懂现在的语言时也要搜得到
    Hit(SettingsPage.APPEARANCE, tr(MR.strings.reduce_motion), tr(MR.strings.animation_transition_motion)),
    Hit(SettingsPage.PLAYBACK, tr(MR.strings.keep_playing_sound_after_leaving_a), tr(MR.strings.background_play_sound_audio)),
    Hit(SettingsPage.PLAYBACK, tr(MR.strings.desktop_lyrics), tr(MR.strings.lyrics_text_size_color_position_full)),
    Hit(SettingsPage.HOTKEYS, tr(MR.strings.global_shortcuts), tr(MR.strings.hotkey_key_media_keys_shortcut)),
    Hit(SettingsPage.HOTKEYS, tr(MR.strings.list_of_all_shortcuts), tr(MR.strings.f1_shortcut_keyboard)),
    Hit(SettingsPage.SYSTEM, tr(MR.strings.when_clicking_the_windows_x), tr(MR.strings.close_tray_background_exit_quit)),
    Hit(SettingsPage.SYSTEM, tr(MR.strings.desktop_shortcut), tr(MR.strings.icon_shortcut)),
    Hit(SettingsPage.SYSTEM, tr(MR.strings.open_with_menu), tr(MR.strings.open_with_file_association_right_click)),
    Hit(SettingsPage.ABOUT, tr(MR.strings.version_and_data_folder), tr(MR.strings.about_version_data_log)),
)

@Composable
private fun SearchResults(query: String, onOpen: (SettingsPage) -> Unit) {
    val q = query.trim().lowercase()
    // 先按设置项本身找；都没有时再按分类名找（例如搜「外观」）
    val hits = INDEX.filter { h -> listOf(h.title, h.words).any { it.lowercase().contains(q) } }
        .ifEmpty { INDEX.filter { it.page.title.lowercase().contains(q) } }
    PageTitle(tr(MR.strings.search_3, query.trim()))
    if (hits.isEmpty()) { Note(tr(MR.strings.no_matching_settings_try_other_words)); return }
    SettingsGroup(null) {
        hits.forEach { h -> SettingsCard(h.page.icon, h.title, h.page.title, onClick = { onOpen(h.page) }) }
    }
}

// ---------- 媒体库 ----------
