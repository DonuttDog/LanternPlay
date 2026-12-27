package app.remoteplayer.ui.settings

import androidx.compose.foundation.layout.width
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.components.SettingsGroup
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.remoteplayer.App
import app.remoteplayer.net.Route
import app.remoteplayer.data.Tailnet
import app.remoteplayer.data.TailnetPeer
import app.remoteplayer.data.TailnetStatus
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.SectionHeader
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.theme.Dimens
import kotlinx.coroutines.delay

/** 设置 → 远程访问 → 内置组网：开关、登录、状态、设备列表和教程。 */
@Composable
internal fun TailnetSettings(onBack: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val tn = app.tailnet
    val enabled by app.settings.tailnet.state.collectAsState()
    val s by tn.status.collectAsState()
    val link by app.api.connection.link.collectAsState()
    var help by rememberSaveable { mutableStateOf(!enabled) }
    var confirmLogout by remember { mutableStateOf(false) }
    var autoOpen by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { tn.watch(true); onDispose { tn.watch(false) } }
    // 页面开着时勤快刷新，登录完回到 App 能马上看到结果
    LaunchedEffect(enabled) { while (enabled) { tn.refresh(); delay(1500) } }
    fun browse(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    // 刚打开开关、拿到登录链接时直接打开浏览器
    LaunchedEffect(s.authUrl, autoOpen) { if (autoOpen && s.state == "login" && s.authUrl.isNotEmpty()) { autoOpen = false; browse(s.authUrl) } }
    LaunchedEffect(s.running) { if (s.running && link == null) app.api.connection.invalidate() }

    SettingsPageScaffold(tr(MR.strings.built_in_network), onBack) {
        Text(
            Tailnet.SUMMARY,
            Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsGroup(null) {
            SwitchRow(Icons.Rounded.Hub, tr(MR.strings.built_in_network_tailscale), if (enabled) Tailnet.stateText(s) else tr(MR.strings.off), enabled) { on ->
                app.settings.tailnet.set(on)
                if (on) { autoOpen = true; tn.start() } else tn.stop()
            }
        }

        if (enabled) when (s.state) {
            "login" -> Column(Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                if (s.authUrl.isNotEmpty()) {
                    Button({ browse(s.authUrl) }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.OpenInBrowser, null); Text("  " + tr(MR.strings.sign_in_in_the_browser))
                    }
                    Text(tr(MR.strings.sign_in_with_the_same_account_as_on_the), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Button({ autoOpen = true; tn.login() }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Login, null); Text("  " + tr(MR.strings.get_sign_in_link)) }
                }
            }
            "approve" -> SettingRow(null, tr(MR.strings.waiting_for_approval), tr(MR.strings.your_network_requires_device_approval)) {
                browse("https://login.tailscale.com/admin/machines")
            }
            "error" -> SettingRow(null, tr(MR.strings.something_went_wrong_2), "${s.error}\n" + tr(MR.strings.tap_to_retry)) { tn.stop(); tn.start() }
            "running" -> RunningSection(s, link?.route == Route.TAILNET, { browse("https://login.tailscale.com/admin/machines") }) { confirmLogout = true }
        }

        SettingsGroup(tr(MR.strings.how_to_use_it), if (help) tr(MR.strings.collapse) else tr(MR.strings.show), { help = !help }) {
            AnimatedVisibility(help) { Steps() }
        }
        SettingsGroup(tr(MR.strings.questions_and_answers)) {
            Tailnet.FAQ.forEach { (q, a) -> Faq(q, a) }
        }
    }
    if (confirmLogout) ConfirmDialog(
        tr(MR.strings.sign_out_of_the_built_in_network),
        tr(MR.strings.this_phone_will_be_removed_from_your),
        tr(MR.strings.sign_out), { confirmLogout = false; tn.logout() }, { confirmLogout = false }, destructive = true,
    )
}

@Composable
private fun RunningSection(s: TailnetStatus, usingNow: Boolean, openAdmin: () -> Unit, logout: () -> Unit) {
    val pcs = s.peers.filter { it.pc }
    val app = App.get()
    val known = app.settings.tailnetHosts.state.collectAsState().value.lines().filter { it.isNotBlank() }
    val myPc = pcs.firstOrNull { p -> p.ips.any { it in known } } ?: pcs.firstOrNull()
    SettingRow(
        Icons.Rounded.Computer,
        when {
            myPc == null -> tr(MR.strings.no_pc_in_your_network_yet)
            usingNow -> tr(MR.strings.connected_to_the_pc_through_the_built)
            else -> tr(MR.strings.the_pc_is_in_your_network)
        },
        when {
            myPc == null -> tr(MR.strings.in_the_pc_player_turn_on_the_built_in, s.user.ifEmpty { tr(MR.strings.the_current_account) })
            else -> myPc.name + " · " + (if (myPc.online) tr(MR.strings.online_2) else tr(MR.strings.offline)) + (myPc.detail.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "") +
                if (!usingNow) "\n" + tr(MR.strings.uses_the_local_network_at_home_and) else ""
        },
    )
    if (myPc != null && known.isEmpty()) SettingRow(
        null, tr(MR.strings.note), tr(MR.strings.this_pc_hasnt_told_the_phone_its),
    )
    SettingRow(Icons.Rounded.PhoneAndroid, tr(MR.strings.this_phone), s.name.ifEmpty { "—" } + (s.ips.firstOrNull()?.let { " · $it" } ?: ""))
    Tailnet.expiryText(s.expiry)?.let { SettingRow(Icons.Rounded.Schedule, tr(MR.strings.sign_in_expires), it, titleColor = if (Tailnet.expiring(s.expiry)) MaterialTheme.colorScheme.error else Color.Unspecified) }
    val others = s.peers.filter { it !== myPc }
    if (others.isNotEmpty()) {
        SectionHeader(tr(MR.strings.other_devices_in_your_network))
        others.forEach { Peer(it) }
    }
    SettingRow(Icons.Rounded.Devices, tr(MR.strings.tailscale_admin_console), tr(MR.strings.manage_devices_and_turn_off_key_expiry), onClick = openAdmin)
    SettingRow(Icons.AutoMirrored.Rounded.Logout, tr(MR.strings.sign_out), titleColor = MaterialTheme.colorScheme.error, onClick = logout)
}

@Composable
private fun Peer(p: TailnetPeer) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (p.online) Color(0xFF34A853) else MaterialTheme.colorScheme.outline))
        Column(Modifier.padding(start = Dimens.md)) {
            Text(if (p.pc) tr(MR.strings.app_pc, p.name) else if (p.app) tr(MR.strings.app_phone, p.name) else p.name, style = MaterialTheme.typography.bodyMedium)
            Text((if (p.online) "" else tr(MR.strings.offline) + " · ") + p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Steps() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.md),
        verticalArrangement = Arrangement.spacedBy(Dimens.md),
    ) {
        Tailnet.STEPS.forEachIndexed { i, (title, text) ->
            Row {
                Text("${i + 1}", Modifier.width(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                Column {
                    Text(title, fontWeight = FontWeight.Medium)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Faq(q: String, a: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = Dimens.lg, vertical = Dimens.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(q, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(open) {
            Text(a, Modifier.padding(top = Dimens.xs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
