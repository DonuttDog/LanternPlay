package app.remoteplayer.ui.settings

import app.remoteplayer.i18n.*
import app.remoteplayer.ui.components.SettingsGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import app.remoteplayer.App
import app.remoteplayer.storage.RemoteQuality
import app.remoteplayer.net.Route
import app.remoteplayer.data.Tailnet
import app.remoteplayer.Routes.SettingsPage
import app.remoteplayer.ui.components.NavRow
import app.remoteplayer.ui.components.OptionDialog
import app.remoteplayer.playback.StreamCache
import app.remoteplayer.util.Format
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.theme.Dimens
import kotlinx.coroutines.launch

/** 设置 → 远程访问：当前连接方式、电脑的外网状态、自定义地址、省流画质。 */
@Composable
internal fun RemoteSettings(onBack: () -> Unit, open: (String) -> Unit) {
    val app = App.get()
    val st = app.settings
    val conn = app.api.connection
    val link by conn.link.collectAsState()
    val err by conn.lastError.collectAsState()
    val remote by conn.remote.collectAsState()
    val hosts by st.remoteHosts.state.collectAsState()
    val custom by st.customHosts.state.collectAsState()
    val fp by st.certFingerprint.state.collectAsState()
    val quality by st.remoteQuality.state.collectAsState()
    val small by st.remoteSmallImages.state.collectAsState()
    val tnOn by st.tailnet.state.collectAsState()
    val tn by app.tailnet.status.collectAsState()
    var qualityDialog by remember { mutableStateOf(false) }
    val cacheMb by st.streamCacheMb.state.collectAsState()
    var cacheDialog by remember { mutableStateOf(false) }
    var cacheUsed by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(cacheMb) { cacheUsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.streamCache?.bytes() } }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(custom) }

    val recheck: () -> Unit = {
        scope.launch {
            checking = true
            conn.invalidate()
            conn.probe()
            checking = false
        }
    }
    LaunchedEffect(Unit) { conn.refreshRemoteInfo() }

    SettingsPageScaffold(tr(MR.strings.remote_access), onBack) {
        SettingsGroup(tr(MR.strings.current_connection)) {
            SettingRow(
                when (link?.route) { Route.LAN -> Icons.Rounded.Lan; Route.TAILNET -> Icons.Rounded.Hub; else -> Icons.Rounded.Public },
                when {
                    checking -> tr(MR.strings.checking)
                    link != null -> link!!.route.title
                    else -> tr(MR.strings.not_connected)
                },
                if (link?.route == Route.TAILNET) tr(MR.strings.through_app_s_built_in_tailscale) else link?.base?.substringAfter("://") ?: (err ?: tr(MR.strings.tap_check_again)),
            )
            val v6 = remember(link, err) { conn.phoneHasIpv6() }
            if (link?.route != Route.LAN) SettingRow(
                Icons.Rounded.Public, tr(MR.strings.this_phones_network),
                when (v6) { true -> tr(MR.strings.has_public_ipv6_so_it_can_reach_the_pcs); false -> tr(MR.strings.no_ipv6_the_built_in_network_works_best); null -> tr(MR.strings.unknown) },
            )
            SettingRow(Icons.Rounded.Refresh, tr(MR.strings.check_again), tr(MR.strings.tries_the_local_network_the_built_in)) { recheck() }
        }

        SettingsGroup(tr(MR.strings.built_in_network_recommended)) {
            NavRow(
                Icons.Rounded.Hub, tr(MR.strings.built_in_network_tailscale),
                if (tnOn) Tailnet.stateText(tn) else tr(MR.strings.reach_your_pc_from_anywhere_with_no),
            ) { open(SettingsPage.TAILNET) }
        }

        SettingsGroup(tr(MR.strings.internet_access_on_the_pc)) {
            val r = remote
            SettingRow(
                Icons.Rounded.Public,
                when {
                    r == null -> tr(MR.strings.unknown_shows_once_connected_to_the_pc)
                    r.allowPublic -> tr(MR.strings.on)
                    else -> tr(MR.strings.off_3)
                },
                when {
                    r == null -> tr(MR.strings.read_automatically_once_you_connect_to)
                    !r.device.remote -> tr(MR.strings.this_phone_isnt_allowed_to_connect_from)
                    r.allowPublic -> tr(MR.strings.away_from_home_you_can_reach_the_pc)
                    else -> tr(MR.strings.tick_allow_internet_access_in_the_tray)
                },
            )
            val list = hosts.lines().filter { it.isNotBlank() }
            SettingRow(
                Icons.Rounded.Shield, tr(MR.strings.encryption_and_identity_check),
                if (fp.isEmpty()) tr(MR.strings.no_certificate_fingerprint_from_the_pc)
                else tr(MR.strings.internet_connections_always_use_https, fp.take(8).uppercase()) +
                    if (list.isNotEmpty()) "\n" + trn(MR.plurals.public_addresses_known, list.size, list.size) else "",
            )
        }

        SettingsGroup(tr(MR.strings.your_own_addresses)) {
            Column(Modifier.padding(horizontal = Dimens.lg)) {
                Text(
                    tr(MR.strings.usually_not_needed_because_the_built_in),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    draft, { draft = it }, Modifier.fillMaxWidth().padding(top = Dimens.sm),
                    placeholder = { Text(tr(MR.strings.for_example_100_101_102_103_or_home)) }, minLines = 1, maxLines = 4,
                )
                Row(Modifier.fillMaxWidth().padding(top = Dimens.xs), horizontalArrangement = Arrangement.End) {
                    if (draft != custom) TextButton({ draft = custom }) { Text(tr(MR.strings.undo)) }
                    Button({ st.customHosts.set(draft.trim()); recheck() }, enabled = draft != custom) { Text(tr(MR.strings.save_and_check)) }
                }
            }
        }

        SettingsGroup(tr(MR.strings.quality_away_from_home)) {
            SettingRow(Icons.Rounded.DataSaverOn, tr(MR.strings.video_quality_away_from_home), tr(MR.strings.always_original_quality_at_home, quality.title, quality.summary)) { qualityDialog = true }
            SwitchRow(
                Icons.Rounded.Image, tr(MR.strings.show_smaller_pictures_first_away_from),
                tr(MR.strings.the_pc_shrinks_pictures_to_just_fill), small,
            ) { st.remoteSmallImages.set(it) }
            SettingRow(
                Icons.Rounded.Storage, tr(MR.strings.playback_cache_away_from_home),
                if (cacheMb <= 0) tr(MR.strings.off_dragging_back_or_watching_again)
                else sentences(
                    cacheUsed?.let { tr(MR.strings.up_to_used, cacheLabel(cacheMb), Format.size(it)) } ?: tr(MR.strings.up_to, cacheLabel(cacheMb)),
                    tr(MR.strings.what_youve_watched_is_kept_on_this),
                ),
            ) { cacheDialog = true }
        }
    }
    if (cacheDialog) OptionDialog(
        tr(MR.strings.playback_cache_away_from_home), StreamCache.CHOICES, cacheMb,
        { if (it <= 0) tr(MR.strings.off_no_caching_and_delete_whats_cached) else cacheLabel(it) }, { app.setStreamCacheMb(it) }, { cacheDialog = false },
    )
    if (qualityDialog) OptionDialog(tr(MR.strings.video_quality_away_from_home), RemoteQuality.entries, quality, { tr(MR.strings.text_4, it.title, it.summary) }, { st.remoteQuality.set(it) }, { qualityDialog = false })
}

private fun cacheLabel(mb: Int) = if (mb >= 1024) "${mb / 1024} GB" else "$mb MB"
