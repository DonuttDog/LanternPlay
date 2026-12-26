package app.remoteplayer.ui.settings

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

    SettingsPageScaffold("远程访问", onBack) {
        SettingsGroup("当前连接") {
            SettingRow(
                when (link?.route) { Route.LAN -> Icons.Rounded.Lan; Route.TAILNET -> Icons.Rounded.Hub; else -> Icons.Rounded.Public },
                when {
                    checking -> "正在检测…"
                    link != null -> link!!.route.title
                    else -> "未连接"
                },
                if (link?.route == Route.TAILNET) "经留灯自带的 Tailscale 组网，全程加密" else link?.base?.substringAfter("://") ?: (err ?: "点「重新检测」"),
            )
            val v6 = remember(link, err) { conn.phoneHasIpv6() }
            if (link?.route != Route.LAN) SettingRow(
                Icons.Rounded.Public, "手机当前网络",
                when (v6) { true -> "有公网 IPv6，可直连电脑的 IPv6 地址"; false -> "没有 IPv6：用内置组网最稳"; null -> "未知" },
            )
            SettingRow(Icons.Rounded.Refresh, "重新检测", "依次尝试局域网、内置组网、自定义地址和电脑的公网地址") { recheck() }
        }

        SettingsGroup("内置组网（推荐）") {
            NavRow(
                Icons.Rounded.Hub, "内置组网（Tailscale）",
                if (tnOn) Tailnet.stateText(tn) else "在哪都能连回电脑：不用设置路由器、不用装别的 App。点此打开并查看教程",
            ) { open(SettingsPage.TAILNET) }
        }

        SettingsGroup("电脑的外网访问") {
            val r = remote
            SettingRow(
                Icons.Rounded.Public,
                when {
                    r == null -> "未知（连上电脑后显示）"
                    r.allowPublic -> "已开启"
                    else -> "未开启"
                },
                when {
                    r == null -> "在家里连上电脑后会自动读取"
                    !r.device.remote -> "这台手机被禁止从外网访问（电脑托盘 →「设备与远程访问」）"
                    r.allowPublic -> "离开家后可通过公网直连回电脑"
                    else -> "在电脑托盘菜单里勾选「允许外网访问」"
                },
            )
            val list = hosts.lines().filter { it.isNotBlank() }
            SettingRow(
                Icons.Rounded.Shield, "加密与身份校验",
                if (fp.isEmpty()) "还没有电脑证书指纹：请先在家里局域网中打开一次 App"
                else "外网连接全程 HTTPS，只信任指纹 ${fp.take(8).uppercase()}… 的电脑" +
                    if (list.isNotEmpty()) "\n已知公网地址 ${list.size} 个" else "",
            )
        }

        SettingsGroup("自定义地址") {
            Column(Modifier.padding(horizontal = Dimens.lg)) {
                Text(
                    "一般用不到：用内置组网就行。另外装了 NetBird、EasyTier 等组网 App，或有自己的域名时填在这里（一行一个，可带端口）。会和其他地址一起尝试，同样只信任配对的电脑。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    draft, { draft = it }, Modifier.fillMaxWidth().padding(top = Dimens.sm),
                    placeholder = { Text("例如 100.101.102.103 或 home.example.com") }, minLines = 1, maxLines = 4,
                )
                Row(Modifier.fillMaxWidth().padding(top = Dimens.xs), horizontalArrangement = Arrangement.End) {
                    if (draft != custom) TextButton({ draft = custom }) { Text("撤销") }
                    Button({ st.customHosts.set(draft.trim()); recheck() }, enabled = draft != custom) { Text("保存并检测") }
                }
            }
        }

        SettingsGroup("外网画质") {
            SettingRow(Icons.Rounded.DataSaverOn, "不在家时的视频画质", "${quality.title}：${quality.summary}。在家里总是原画") { qualityDialog = true }
            SwitchRow(
                Icons.Rounded.Image, "不在家时先看压小的图",
                "由电脑压到够铺满屏幕再发，翻得快、省流量；放大时自动换成原图。在家里总是原图", small,
            ) { st.remoteSmallImages.set(it) }
            SettingRow(
                Icons.Rounded.Storage, "不在家时的播放缓存",
                if (cacheMb <= 0) "关：往回拖、重看都要重新下载"
                else "最多 ${cacheLabel(cacheMb)}" + (cacheUsed?.let { "，已用 ${Format.size(it)}" } ?: "") +
                    "。看过的部分存在手机上，往回拖、重看、网断一下都不用重新下载；满了删最久没看的。私密库、转码画质、在家时不存",
            ) { cacheDialog = true }
        }
    }
    if (cacheDialog) OptionDialog(
        "不在家时的播放缓存", StreamCache.CHOICES, cacheMb,
        { if (it <= 0) "关（不缓存，并删掉已存的）" else cacheLabel(it) }, { app.setStreamCacheMb(it) }, { cacheDialog = false },
    )
    if (qualityDialog) OptionDialog("不在家时的视频画质", RemoteQuality.entries, quality, { "${it.title}：${it.summary}" }, { st.remoteQuality.set(it) }, { qualityDialog = false })
}

private fun cacheLabel(mb: Int) = if (mb >= 1024) "${mb / 1024} GB" else "$mb MB"
