package app.remoteplayer.desktop.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.remoteplayer.data.Tailnet
import app.remoteplayer.data.TailnetPeer
import app.remoteplayer.data.TailnetStatus
import app.remoteplayer.desktop.net.TailnetState
import app.remoteplayer.i18n.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.net.URI
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.theme.Dimens

/** 「在外面也能连」：内置组网（Tailscale）的开关、登录、设备列表和教程。 */
@Composable
fun TailnetPanel(app: AppState) {
    var st by remember { mutableStateOf<TailnetState?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var openedUrl by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tick) {
        while (true) {
            runCatching { app.api.tailnet() }.onSuccess { st = it }
            val s = st?.status?.state
            delay(if (s == "running" || s == "off") 5000 else 1500)
        }
    }
    fun act(action: String, then: () -> Unit = {}) {
        busy = true
        scope.launch {
            runCatching { app.api.tailnetAction(action) }.onFailure { app.toast(it.message ?: tr(MR.strings.something_went_wrong)) }.onSuccess { then() }
            busy = false
            tick++
        }
    }
    fun browse(url: String) {
        runCatching { Desktop.getDesktop().browse(URI(url)) }.onFailure { app.toast(tr(MR.strings.couldnt_open_the_browser, url)) }
    }

    val s = st ?: return
    if (!s.available) return
    val ts = s.status
    // 打开后第一次拿到登录链接时，自动打开浏览器
    LaunchedEffect(ts.authUrl) {
        if (ts.state == "login" && ts.authUrl.isNotEmpty() && openedUrl == "pending") { openedUrl = ts.authUrl; browse(ts.authUrl) }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(MR.strings.connect_from_anywhere), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        TextButton({ help = !help }) {
            Text(if (help) tr(MR.strings.hide_steps) else tr(MR.strings.how_does_it_work))
            Icon(if (help) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
    }
    Text(Tailnet.SUMMARY, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.padding(top = Dimens.sm))
    if (help) TailnetHelp()

    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(Dimens.lg),
        verticalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateDot(ts)
            Column(Modifier.weight(1f).padding(start = Dimens.md)) {
                Text(tr(MR.strings.built_in_network_tailscale), fontWeight = FontWeight.Medium)
                Text(
                    if (s.enabled) Tailnet.stateText(ts) else tr(MR.strings.off),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(s.enabled, { on -> if (on) { openedUrl = "pending"; act("on") } else act("off") }, enabled = !busy)
        }
        if (s.enabled) when (ts.state) {
            "login" -> Row(horizontalArrangement = Arrangement.spacedBy(Dimens.sm), verticalAlignment = Alignment.CenterVertically) {
                if (ts.authUrl.isNotEmpty()) {
                    Button({ openedUrl = ts.authUrl; browse(ts.authUrl) }) {
                        Icon(Icons.Rounded.OpenInBrowser, null); Spacer(Modifier.width(Dimens.xs)); Text(tr(MR.strings.sign_in_in_the_browser))
                    }
                    Text(tr(MR.strings.this_changes_to_connected_by_itself), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    QuietButton({ openedUrl = "pending"; act("login") }, enabled = !busy) { Text(tr(MR.strings.get_sign_in_link)) }
                }
            }
            "running" -> {
                Text(
                    tr(MR.strings.this_pc_2, ts.name.ifEmpty { "—" }) + (ts.ips.firstOrNull()?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                Tailnet.expiryText(ts.expiry)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = if (Tailnet.expiring(ts.expiry)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val phones = ts.peers.filter { !it.pc }
                Text(tr(MR.strings.other_devices_in_your_network), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = Dimens.xs))
                if (ts.peers.isEmpty()) Text(
                    tr(MR.strings.none_yet_in_the_phone_app_open_settings),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ts.peers.forEach { PeerRow(it) }
                if (ts.peers.isNotEmpty() && phones.none { it.app }) Text(
                    tr(MR.strings.no_phone_with_app_found_yet_in_the),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    TextButton({ browse("https://login.tailscale.com/admin/machines") }) { Text(tr(MR.strings.tailscale_admin_console)) }
                    TextButton({ confirmLogout = true }, enabled = !busy) { Text(tr(MR.strings.sign_out), color = MaterialTheme.colorScheme.error) }
                }
            }
            "approve" -> Text(
                tr(MR.strings.your_network_requires_device_approval_2),
                style = MaterialTheme.typography.bodySmall,
            )
            "error" -> QuietButton({ act("off") { act("on") } }, enabled = !busy) { Text(tr(MR.strings.reconnect)) }
            "starting" -> if (ts.health.isNotEmpty()) Text(ts.health.first(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (confirmLogout) Confirm(
        tr(MR.strings.sign_out_of_the_built_in_network),
        tr(MR.strings.this_pc_will_be_removed_from_your),
        tr(MR.strings.sign_out), { confirmLogout = false },
    ) { act("logout") }
}

@Composable
private fun StateDot(ts: TailnetStatus) {
    val c = when (ts.state) {
        "running" -> Color(0xFF34A853)
        "login", "approve", "starting" -> Color(0xFFF9AB00)
        "error" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }
    Box(Modifier.size(10.dp).clip(CircleShape).background(c))
}

@Composable
private fun PeerRow(p: TailnetPeer) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (p.online) Color(0xFF34A853) else MaterialTheme.colorScheme.outline))
        Column(Modifier.padding(start = Dimens.md)) {
            Text(
                if (!p.app) p.name else if (p.pc) tr(MR.strings.app_pc, p.name) else tr(MR.strings.app_phone, p.name),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                (if (p.online) "" else tr(MR.strings.offline) + " · ") + p.detail,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 分步教程和常见问题 */
@Composable
fun TailnetHelp() {
    Column(
        Modifier.fillMaxWidth().padding(bottom = Dimens.md).clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)).padding(Dimens.lg),
        verticalArrangement = Arrangement.spacedBy(Dimens.md),
    ) {
        Tailnet.STEPS.forEachIndexed { i, (title, text) ->
            Row {
                Box(Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                }
                Column(Modifier.padding(start = Dimens.md)) {
                    Text(title, fontWeight = FontWeight.Medium)
                    Text(text, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text(tr(MR.strings.questions_and_answers), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = Dimens.xs))
        Tailnet.FAQ.forEach { (q, a) -> FaqItem(q, a) }
    }
}

@Composable
private fun FaqItem(q: String, a: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { open = !open }.padding(vertical = Dimens.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(q, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        if (open) Text(a, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
