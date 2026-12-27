package app.remoteplayer.desktop.ui.settings
import app.remoteplayer.desktop.win.shownHotkey
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Shortcut
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subject
import androidx.compose.material3.FilterChip
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.RecordDialog
import app.remoteplayer.desktop.ui.theme.ThemeChoice
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.ThinSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.storage.DeskLyricsPrefs
import app.remoteplayer.desktop.win.HotAction
import app.remoteplayer.desktop.win.Shell
import app.remoteplayer.music.lyricbar.Presets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

// 设置 → 外观、播放、快捷键、系统、关于（只和这台电脑上的播放器有关的设置）

@Composable
internal fun AppearancePage(app: AppState) {
    val data by app.store.data.collectAsState()
    PageTitle(tr(MR.strings.appearance))
    SettingsGroup(null) {
        SettingsCard(Icons.Rounded.DarkMode, tr(MR.strings.dark_or_light), tr(MR.strings.same_as_windows_follows_the_app_mode_in)) {
            ThemeChoice.entries.forEach { c -> FilterChip(data.themeMode == c.name, { app.store.update { it.copy(themeMode = c.name) } }, label = { Text(c.title) }) }
        }
        SettingsCard(Icons.Rounded.Language, tr(MR.strings.language), tr(MR.strings.language_covers)) {
            Lang.choices.forEach { c -> FilterChip(data.language == c, { app.setLanguage(c) }, label = { Text(Lang.title(c)) }) }
        }
        SwitchCard(Icons.Rounded.Animation, tr(MR.strings.reduce_motion), tr(MR.strings.pages_and_dialogs_switch_directly), data.reduceMotion) { on -> app.store.update { it.copy(reduceMotion = on) } }
    }
}

// ---------- 播放与歌词 ----------

@Composable
internal fun PlaybackPage(app: AppState) {
    val data by app.store.data.collectAsState()
    val d = data.desk
    fun desk(f: (DeskLyricsPrefs) -> DeskLyricsPrefs) = app.store.update { it.copy(desk = f(it.desk)) }
    PageTitle(tr(MR.strings.playback_and_lyrics))
    SettingsGroup(tr(MR.strings.playback)) {
        SwitchCard(Icons.Rounded.Headphones, tr(MR.strings.keep_playing_sound_after_leaving_a), tr(MR.strings.when_off_videos_pause_if_you_leave_the), data.videoBackground) { on ->
            app.store.update { it.copy(videoBackground = on) }
        }
    }
    SettingsGroup(tr(MR.strings.desktop_lyrics), tr(MR.strings.shows_lyrics_on_top_of_the_desktop)) {
        SwitchCard(Icons.Rounded.Lyrics, tr(MR.strings.show_desktop_lyrics), tr(MR.strings.while_locked_clicks_pass_straight), d.enabled) { on -> desk { it.copy(enabled = on, locked = true) } }
        SettingsCard(Icons.Rounded.OpenWith, tr(MR.strings.position), tr(MR.strings.unlock_then_drag_the_lyrics_where_you), enabled = d.enabled) {
            QuietButton({ desk { it.copy(locked = !it.locked) } }, enabled = d.enabled) { Text(if (d.locked) tr(MR.strings.move_lyrics) else tr(MR.strings.done_3)) }
        }
        SwitchCard(Icons.Rounded.Fullscreen, tr(MR.strings.hide_while_another_program_is_full), tr(MR.strings.hides_during_full_screen_games_and), d.hideOnFullscreen) { on -> desk { it.copy(hideOnFullscreen = on) } }
        SwitchCard(Icons.Rounded.Pause, tr(MR.strings.hide_while_paused), null, d.hideWhenPaused) { on -> desk { it.copy(hideWhenPaused = on) } }
        SwitchCard(Icons.Rounded.Subject, tr(MR.strings.show_the_next_line), null, d.twoLines) { on -> desk { it.copy(twoLines = on) } }
        SettingsCard(Icons.Rounded.FormatSize, tr(MR.strings.text_size), "${d.sizeSp}") {
            ThinSlider(d.sizeSp.toFloat(), { v -> desk { it.copy(sizeSp = v.roundToInt()) } }, Modifier.width(260.dp), valueRange = 16f..64f)
        }
        SettingsCard(Icons.Rounded.SpaceBar, tr(MR.strings.width), "${d.width}") {
            ThinSlider(d.width.toFloat(), { v -> desk { it.copy(width = (v / 20).roundToInt() * 20) } }, Modifier.width(260.dp), valueRange = 400f..1800f)
        }
        SettingsCard(Icons.Rounded.Palette, tr(MR.strings.colors_2), null) {
            ChoiceButton(Presets.all, Presets.all.firstOrNull { it.id == d.presetId } ?: Presets.all.first(), { it.title }) { p -> desk { it.copy(presetId = p.id) } }
        }
    }
}

// ---------- 快捷键 ----------

@Composable
internal fun HotkeysPage(app: AppState) {
    val data by app.store.data.collectAsState()
    var recording by remember { mutableStateOf<HotAction?>(null) }
    val failed by app.hotkeyFailures.collectAsState()
    PageTitle(tr(MR.strings.keyboard_shortcuts)) { QuietButton({ app.showShortcuts = true }) { Text(tr(MR.strings.see_all_shortcuts_f1)) } }
    SettingsGroup(
        tr(MR.strings.global_shortcuts),
        tr(MR.strings.these_also_work_in_games_and_other),
    ) {
        HotAction.entries.forEach { a ->
            val k = data.hotkeys[a.id] ?: a.default
            SettingsCard(
                null, a.title,
                when {
                    a in failed && k.isNotEmpty() -> tr(MR.strings.another_program_is_using_this)
                    a == HotAction.PANIC -> tr(MR.strings.boss_key_in_any_program_pauses_playback)
                    else -> null
                },
            ) {
                QuietButton({ recording = a }) { Text(shownHotkey(k).ifEmpty { tr(MR.strings.not_set) }) }
                if (k.isNotEmpty()) QuietText({ app.store.update { it.copy(hotkeys = it.hotkeys + (a.id to "")) } }) { Text(tr(MR.strings.clear)) }
            }
        }
    }
    recording?.let { a -> RecordDialog(a, { recording = null }) { c -> app.store.update { it.copy(hotkeys = it.hotkeys + (a.id to c.toString())) } } }
}

// ---------- 窗口与系统 ----------

@Composable
internal fun SystemPage(app: AppState) {
    val data by app.store.data.collectAsState()
    val scope = rememberCoroutineScope()
    var openWith by remember { mutableStateOf(Shell.openWithRegistered()) }
    PageTitle(tr(MR.strings.window_and_system))
    SettingsGroup(tr(MR.strings.window)) {
        SettingsCard(Icons.Rounded.Close, tr(MR.strings.when_clicking_the_windows_x), tr(MR.strings.in_the_background_music_keeps_playing)) {
            listOf(tr(MR.strings.ask_every_time), tr(MR.strings.keep_in_background), tr(MR.strings.exit_player)).forEachIndexed { i, t -> FilterChip(data.closeAction == i, { app.store.update { it.copy(closeAction = i) } }, label = { Text(t) }) }
        }
    }
    SettingsGroup("Windows") {
        if (Shell.playerExe == null) SettingsCard(Icons.Rounded.DesktopWindows, tr(MR.strings.desktop_shortcut_and_open_with), tr(MR.strings.not_available_in_development_builds))
        else {
            SettingsCard(Icons.Rounded.Shortcut, tr(MR.strings.desktop_shortcut), tr(MR.strings.opening_the_player_also_starts_the)) {
                QuietButton({ scope.launch { app.toast(if (withContext(Dispatchers.IO) { Shell.createShortcut() }) tr(MR.strings.added_to_the_desktop) else tr(MR.strings.couldnt_create_it)) } }) { Text(tr(MR.strings.create)) }
            }
            SwitchCard(Icons.Rounded.OpenWith, tr(MR.strings.add_to_open_with), tr(MR.strings.open_videos_music_pictures_and_books), openWith) { on ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { if (on) Shell.registerOpenWith() else Shell.unregisterOpenWith() }
                    openWith = Shell.openWithRegistered()
                    if (openWith) app.store.update { it.copy(openWith = Shell.OPEN_WITH_VERSION) }
                    if (!ok) app.toast(tr(MR.strings.couldnt_change_the_setting))
                }
            }
        }
    }
}

// ---------- 关于 ----------

@Composable
internal fun AboutPage(app: AppState) {
    var server by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { server = runCatching { app.api.info().version }.getOrNull() }
    val version = System.getProperty("rp.version") ?: System.getProperty("jpackage.app-version") ?: tr(MR.strings.development_build)
    PageTitle(tr(MR.strings.about))
    SettingsGroup(null) {
        val staged = remember { Shell.stagedVersion() }
        SettingsCard(
            Icons.Rounded.Info, tr(MR.strings.app_player),
            tr(MR.strings.version, version) + (staged?.let { "\n" + tr(MR.strings.new_version_is_ready_once_you_close_the, it) } ?: ""),
        )
        SettingsCard(Icons.Rounded.Dns, tr(MR.strings.app_service), server?.let { tr(MR.strings.version_in_the_tray_at_the_bottom_right, it) } ?: tr(MR.strings.not_connected_2))
        val dir = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "RemotePlayer")
        SettingsCard(Icons.Rounded.Storage, tr(MR.strings.player_data), tr(MR.strings.playback_progress_recent_items_and, dir.path)) {
            QuietButton({ runCatching { java.awt.Desktop.getDesktop().open(dir) }.onFailure { app.toast(tr(MR.strings.cant_open_this_folder)) } }) { Text(tr(MR.strings.open)) }
        }
        SettingsCard(Icons.Rounded.Keyboard, tr(MR.strings.all_shortcuts), tr(MR.strings.press_f1_at_any_time), onClick = { app.showShortcuts = true })
    }
}
