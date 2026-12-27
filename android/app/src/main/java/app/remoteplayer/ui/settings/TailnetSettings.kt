package app.remoteplayer.ui.settings

import androidx.compose.foundation.layout.width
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

    SettingsPageScaffold("内置组网", onBack) {
        Text(
            Tailnet.SUMMARY,
            Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsGroup(null) {
            SwitchRow(Icons.Rounded.Hub, "内置组网（Tailscale）", if (enabled) Tailnet.stateText(s) else "未打开", enabled) { on ->
                app.settings.tailnet.set(on)
                if (on) { autoOpen = true; tn.start() } else tn.stop()
            }
        }

        if (enabled) when (s.state) {
            "login" -> Column(Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm), verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                if (s.authUrl.isNotEmpty()) {
                    Button({ browse(s.authUrl) }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.OpenInBrowser, null); Text("  在浏览器里登录")
                    }
                    Text("用和电脑相同的账号登录。登录完回到这里，会自动变成「已连接」。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Button({ autoOpen = true; tn.login() }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Login, null); Text("  获取登录链接") }
                }
            }
            "approve" -> SettingRow(null, "等待批准", "你的组网开启了「设备需要批准」：请在 Tailscale 网页后台批准这部手机") {
                browse("https://login.tailscale.com/admin/machines")
            }
            "error" -> SettingRow(null, "出错了", "${s.error}\n点此重试") { tn.stop(); tn.start() }
            "running" -> RunningSection(s, link?.route == Route.TAILNET, { browse("https://login.tailscale.com/admin/machines") }) { confirmLogout = true }
        }

        SettingsGroup("怎么用", if (help) "收起" else "展开", { help = !help }) {
            AnimatedVisibility(help) { Steps() }
        }
        SettingsGroup("常见问题") {
            Tailnet.FAQ.forEach { (q, a) -> Faq(q, a) }
        }
    }
    if (confirmLogout) ConfirmDialog(
        "退出内置组网的登录？",
        "这部手机会从你的组网里移除，不在家时就连不上电脑了。要再用时重新登录即可。",
        "退出登录", { confirmLogout = false; tn.logout() }, { confirmLogout = false }, destructive = true,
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
            myPc == null -> "组网里还没有看到电脑"
            usingNow -> "正在经组网连接电脑"
            else -> "电脑已在组网里"
        },
        when {
            myPc == null -> "在电脑播放器的「设置 → 在外面访问」里打开内置组网，并用同一个账号（${s.user.ifEmpty { "当前账号" }}）登录"
            else -> myPc.name + " · " + (if (myPc.online) "在线" else "离线") + (myPc.detail.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "") +
                if (!usingNow) "\n在家时走局域网，出门后会自动改走组网" else ""
        },
    )
    if (myPc != null && known.isEmpty()) SettingRow(
        null, "提示", "这台电脑还没在局域网里告诉过手机它的组网地址，现在按名字认出了它；在家连一次后会更可靠。",
    )
    SettingRow(Icons.Rounded.PhoneAndroid, "这部手机", s.name.ifEmpty { "—" } + (s.ips.firstOrNull()?.let { " · $it" } ?: ""))
    Tailnet.expiryText(s.expiry)?.let { SettingRow(Icons.Rounded.Schedule, "登录有效期", it, titleColor = if (Tailnet.expiring(s.expiry)) MaterialTheme.colorScheme.error else Color.Unspecified) }
    val others = s.peers.filter { it !== myPc }
    if (others.isNotEmpty()) {
        SectionHeader("组网里的其他设备")
        others.forEach { Peer(it) }
    }
    SettingRow(Icons.Rounded.Devices, "Tailscale 网页后台", "管理设备、关闭登录过期", onClick = openAdmin)
    SettingRow(Icons.AutoMirrored.Rounded.Logout, "退出登录", titleColor = MaterialTheme.colorScheme.error, onClick = logout)
}

@Composable
private fun Peer(p: TailnetPeer) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.lg, vertical = Dimens.xs), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (p.online) Color(0xFF34A853) else MaterialTheme.colorScheme.outline))
        Column(Modifier.padding(start = Dimens.md)) {
            Text(p.name + if (p.pc) "（留灯电脑）" else if (p.app) "（留灯手机）" else "", style = MaterialTheme.typography.bodyMedium)
            Text((if (p.online) "" else "离线 · ") + p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
