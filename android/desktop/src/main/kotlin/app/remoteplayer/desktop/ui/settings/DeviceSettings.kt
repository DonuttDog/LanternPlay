package app.remoteplayer.desktop.ui.settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.remoteplayer.desktop.net.AdminDevice
import app.remoteplayer.desktop.net.AdminState
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.text.SimpleDateFormat
import java.util.Date
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.iconOf

// 设置 → 手机、在外面访问

internal fun lastSeenText(d: AdminDevice) =
    if (d.lastSeen > 0) "最近访问 ${SimpleDateFormat("MM-dd HH:mm").format(Date(d.lastSeen * 1000))}" + (if (d.lastIp.isNotEmpty()) " · ${d.lastIp}" else "") else "还没有访问过"

// ---------- 手机 ----------

@Composable
internal fun DevicesPage(app: AppState, admin: AdminModel, s: AdminState, openLibraries: () -> Unit) {
    val priv by app.privacy.state.collectAsState()
    PageTitle("手机")
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(Dimens.xl),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("配对码", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(s.pairCode.chunked(3).joinToString(" "), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Text(
                "在手机上打开留灯 →「连接电脑」，选这台电脑后输入配对码。手机和电脑要连同一个 Wi-Fi；配对过的手机出门后也能连（见「在外面访问」）。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        QuietButton({
            runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(s.pairCode), null) }
            app.toast("配对码已复制")
        }) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(Dimens.xs)); Text("复制") }
    }
    SettingsGroup("已配对的手机", if (s.devices.isEmpty()) null else "点开可以设置每台手机能做什么") {
        if (s.devices.isEmpty()) SettingsCard(Icons.Rounded.PhoneAndroid, "还没有配对的手机", "按上面的说明在手机上输入配对码")
        s.devices.forEach { d ->
            var confirm by remember(d.id) { mutableStateOf(false) }
            // 开了「藏起私密库」且锁着：个数里不算私密库，免得和首页对不上露了馅
            val libs = s.libraries.count { (it.shareAll || d.id in it.shareWith) && !(priv.concealed && priv.isPrivateLibrary(it.id)) }
            SettingsExpander(Icons.Rounded.PhoneAndroid, d.name, lastSeenText(d)) {
                ExpanderRow("可以看的媒体库", if (libs == 0) "还没有共享给它的库" else "$libs 个") { QuietText(openLibraries) { Text("去设置") } }
                ExpanderRow("允许在外网访问", "不在家里的网络时也能连（还要在库上打开「允许在外网访问」）") {
                    Switch(d.remote, { v -> admin.updateDevice(d, buildJsonObject { put("remote", JsonPrimitive(v)) }) })
                }
                ExpanderRow("允许修改歌词", "在手机上改的歌词会写回电脑上的歌词文件") {
                    Switch(d.editLyrics, { v -> admin.updateDevice(d, buildJsonObject { put("editLyrics", JsonPrimitive(v)) }) })
                }
                ExpanderRow("移除这台手机", "它立即无法再访问；配对码会同时更换") {
                    TextButton({ confirm = true }) { Text("移除", color = MaterialTheme.colorScheme.error) }
                }
            }
            if (confirm) Confirm("移除「${d.name}」？", "这台手机立即无法再访问。配对码会同时更换（防止它用旧码重新配对），其他手机不受影响。", "移除", { confirm = false }) {
                admin.act { app.api.removeDevice(d.id) }
            }
        }
    }
}

// ---------- 在外面访问 ----------

@Composable
internal fun RemotePage(app: AppState, admin: AdminModel, s: AdminState) {
    PageTitle("在外面访问")
    TailnetPanel(app)
    val priv by app.privacy.state.collectAsState()
    SettingsGroup("允许在外网访问的媒体库", "只有打开的库，手机不在家里的网络时才看得到") {
        s.libraries.filterNot { priv.hidden(it.id, "") }.forEach { lib ->
            SwitchCard(iconOf(lib), lib.name, shareText(lib, s.devices), lib.remote) { on -> admin.updateLibrary(lib, buildJsonObject { put("remote", JsonPrimitive(on)) }) }
        }
    }
    if (s.devices.isNotEmpty()) SettingsGroup("允许在外网访问的手机") {
        s.devices.forEach { d ->
            SwitchCard(Icons.Rounded.PhoneAndroid, d.name, lastSeenText(d), d.remote) { on -> admin.updateDevice(d, buildJsonObject { put("remote", JsonPrimitive(on)) }) }
        }
    }
}

// ---------- 外观 ----------
