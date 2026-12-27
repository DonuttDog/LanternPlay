package app.remoteplayer.ui.settings

import android.content.Intent
import android.net.Uri
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.components.SettingsGroup
import app.remoteplayer.ui.components.privateNow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import app.remoteplayer.util.Format
import app.remoteplayer.ui.components.SwitchRow
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import app.remoteplayer.App
import app.remoteplayer.util.BuildConfigInfo
import app.remoteplayer.Routes
import app.remoteplayer.Routes.SettingsPage
import app.remoteplayer.storage.ThemeMode
import app.remoteplayer.util.AppMessages
import app.remoteplayer.ui.components.AppTopBar
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.NavRow
import androidx.compose.material.icons.rounded.Public
import app.remoteplayer.ui.components.OptionDialog
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.update.Updater
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.DownloadForOffline

/** 设置的各个页面：主页只放常用项和分类入口，细项进子菜单 */
@Composable
fun SettingsScreen(nav: NavHostController, page: String, onUnpaired: () -> Unit, onConnect: () -> Unit = {}) {
    val back = { nav.popBackStack(); Unit }
    val open = { p: String -> if (p == Routes.DOWNLOADS) nav.navigate(Routes.DOWNLOADS) else nav.navigate(Routes.settings(p)) }
    when (page) {
        SettingsPage.VIDEO -> VideoSettings(back, open)
        SettingsPage.LYRICS -> LyricSettings(back, open)
        SettingsPage.DESKTOP -> DesktopLyricsSettings(back)
        SettingsPage.SUBTITLE -> SubtitleSettings(back)
        SettingsPage.REMOTE -> RemoteSettings(back, open)
        SettingsPage.TAILNET -> TailnetSettings(back)
        SettingsPage.PRIVACY -> PrivacySettings(back)
        else -> MainSettings(back, open, onUnpaired, onConnect)
    }
}

/** 子页面通用骨架：顶栏 + 居中限宽的滚动列 */
@Composable
internal fun SettingsPageScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(topBar = { AppTopBar(title, onBack = onBack) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = Dimens.maxContentWidth).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Dimens.xl),
                content = content,
            )
        }
    }
}

@Composable
private fun MainSettings(onBack: () -> Unit, open: (String) -> Unit, onUnpaired: () -> Unit, onConnect: () -> Unit) {
    val app = App.get()
    val st = app.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val url by st.serverUrl.state.collectAsState()
    val name by st.serverName.state.collectAsState()
    val theme by st.themeMode.state.collectAsState()
    val language by st.language.state.collectAsState()
    val desk by st.desktopLyrics.state.collectAsState()
    val bar by st.statusBarLyrics.state.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }

    SettingsPageScaffold(tr(MR.strings.settings), onBack) {
        SettingsGroup(tr(MR.strings.pc)) {
            if (st.isPaired) {
                val link by app.api.connection.link.collectAsState()
                SettingRow(Icons.Rounded.Computer, name.ifEmpty { tr(MR.strings.unnamed) }, url.substringAfter("://")) { dialog = "address" }
                NavRow(
                    Icons.Rounded.Public, tr(MR.strings.remote_access),
                    link?.let { tr(MR.strings.now, it.route.title) } ?: tr(MR.strings.reach_your_pc_when_youre_away_from_home),
                ) { open(SettingsPage.REMOTE) }
                SettingRow(Icons.AutoMirrored.Rounded.Logout, tr(MR.strings.disconnect_and_pair_again), titleColor = MaterialTheme.colorScheme.error) { dialog = "unpair" }
            } else {
                NavRow(Icons.Rounded.Computer, tr(MR.strings.connect_to_a_pc), tr(MR.strings.play_folders_shared_by_a_pc_running_app), onConnect)
            }
        }

        if (app.settings.isPaired) {
            SettingsGroup(tr(MR.strings.downloads)) {
                val dls by app.downloads.items.collectAsState()
                // 锁着时私密库的下载不算进来
                val priv = privateNow()
                val done = dls.values.filter { it.complete && !priv.hidden(it.root, it.path) }
                NavRow(
                    Icons.Rounded.DownloadForOffline, tr(MR.strings.downloaded_to_this_phone),
                    if (done.isEmpty()) tr(MR.strings.save_videos_songs_and_comics_to_your) else trn(MR.plurals.files, done.size, done.size, Format.size(done.sumOf { it.stored.takeIf { s -> s > 0 } ?: it.size })),
                ) { open(Routes.DOWNLOADS) }
            }
        }

        SettingsGroup(tr(MR.strings.privacy)) {
            val priv = privateNow()
            NavRow(
                Icons.Rounded.Lock, tr(MR.strings.privacy_and_history),
                if (priv.hasPin && priv.count > 0 && !priv.concealed) trn(MR.plurals.private_libraries_clear_history, priv.count, priv.count) else tr(MR.strings.private_libraries_playback_history),
            ) { open(SettingsPage.PRIVACY) }
        }

        SettingsGroup(tr(MR.strings.appearance)) {
            val reduce by st.reduceMotion.state.collectAsState()
            SettingRow(Icons.Rounded.DarkMode, tr(MR.strings.dark_or_light), theme.title) { dialog = "theme" }
            SettingRow(Icons.Rounded.Language, tr(MR.strings.language), Lang.title(language)) { dialog = "language" }
            SwitchRow(Icons.Rounded.Animation, tr(MR.strings.reduce_motion), tr(MR.strings.switch_pages_and_songs_without), reduce) { st.reduceMotion.set(it) }
        }

        SettingsGroup(tr(MR.strings.playback)) {
            NavRow(Icons.Rounded.OndemandVideo, tr(MR.strings.video_playback), tr(MR.strings.resume_subtitles_speed_and_skipping)) { open(SettingsPage.VIDEO) }
            NavRow(
                Icons.Rounded.Lyrics, tr(MR.strings.lyrics),
                listOfNotNull(tr(MR.strings.floating_lyrics).takeIf { desk }, tr(MR.strings.status_bar_lyrics).takeIf { bar }).joined().ifEmpty { tr(MR.strings.text_size_editing_floating_lyrics) },
            ) { open(SettingsPage.LYRICS) }
        }

        SettingsGroup(tr(MR.strings.storage)) {
            LaunchedEffect(Unit) { cacheBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.cacheBytes() } }
            SettingRow(
                Icons.Rounded.CleaningServices, tr(MR.strings.clear_cache),
                cacheBytes?.let { tr(MR.strings.used, Format.size(it)) } ?: tr(MR.strings.calculating),
            ) { dialog = "cache" }
        }

        SettingsGroup(tr(MR.strings.about)) {
            SettingRow(Icons.Rounded.SystemUpdate, tr(MR.strings.check_for_updates), tr(MR.strings.current_version, BuildConfigInfo.versionName(app))) {
                scope.launch { Updater.check(ctx, silent = false) }
            }
            SettingRow(Icons.Rounded.Code, tr(MR.strings.source_code), tr(MR.strings.gpl_3_0_on_github)) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/DonuttDog/LanternPlay"))) }
            }
            SettingRow(Icons.Rounded.Description, tr(MR.strings.open_source_components), tr(MR.strings.libraries_used_and_their_licenses)) { dialog = "licenses" }
                    }
    }

    when (dialog) {
        "language" -> OptionDialog(tr(MR.strings.language), Lang.choices, language, Lang::title, {
            app.language.choose(it)
            // Android 13 起由系统重开这一页
            if (android.os.Build.VERSION.SDK_INT < 33) (ctx as? android.app.Activity)?.recreate()
        }, { dialog = null })
        "theme" -> OptionDialog(tr(MR.strings.theme), ThemeMode.entries, theme, { it.title }, { st.themeMode.set(it) }, { dialog = null })
        "cache" -> ConfirmDialog(
            tr(MR.strings.clear_cache_2), tr(MR.strings.thumbnails_viewed_pictures_and_the_away), tr(MR.strings.clear),
            onConfirm = {
                dialog = null
                scope.launch {
                    cacheBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.clearCaches(); app.cacheBytes() }
                    android.widget.Toast.makeText(ctx, tr(MR.strings.cache_cleared), android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { dialog = null },
        )
        "unpair" -> ConfirmDialog(
            tr(MR.strings.disconnect), tr(MR.strings.youll_need_to_enter_the_pairing_code), tr(MR.strings.disconnect_2), destructive = true,
            onConfirm = { st.clearPairing(); dialog = null; onUnpaired() }, onDismiss = { dialog = null },
        )
        "address" -> {
            var text by remember { mutableStateOf(url.removePrefix("http://")) }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(tr(MR.strings.pc_address)) },
                text = {
                    Column {
                        Text(tr(MR.strings.the_app_looks_for_the_pc_by_itself_when))
                        androidx.compose.material3.OutlinedTextField(
                            text, { text = it; error = null }, Modifier.padding(top = Dimens.md), singleLine = true,
                            isError = error != null, supportingText = error?.let { { Text(it) } },
                        )
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                        scope.launch {
                            busy = true
                            error = app.api.connection.changeAddress(text)
                            busy = false
                            if (error == null) { dialog = null; AppMessages.show(tr(MR.strings.connected_to_the_pc)) }
                        }
                    }) { Text(if (busy) tr(MR.strings.connecting) else tr(MR.strings.connect)) }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text(tr(MR.strings.cancel)) } },
            )
        }
        "licenses" -> LicensesDialog { dialog = null }
    }
}
