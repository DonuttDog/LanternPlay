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
import app.remoteplayer.i18n.*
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
    if (d.lastSeen > 0) tr(MR.strings.last_seen, SimpleDateFormat("MM-dd HH:mm").format(Date(d.lastSeen * 1000))) + (if (d.lastIp.isNotEmpty()) " · ${d.lastIp}" else "") else tr(MR.strings.never_connected)

// ---------- 手机 ----------

@Composable
internal fun DevicesPage(app: AppState, admin: AdminModel, s: AdminState, openLibraries: () -> Unit) {
    val priv by app.privacy.state.collectAsState()
    PageTitle(tr(MR.strings.phones))
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(Dimens.xl),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr(MR.strings.pairing_code), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(s.pairCode.chunked(3).joinToString(" "), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Text(
                tr(MR.strings.on_the_phone_open_app_connect_to_your),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        QuietButton({
            runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(s.pairCode), null) }
            app.toast(tr(MR.strings.pairing_code_copied))
        }) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(Dimens.xs)); Text(tr(MR.strings.copy)) }
    }
    SettingsGroup(tr(MR.strings.paired_phones), if (s.devices.isEmpty()) null else tr(MR.strings.expand_a_phone_to_set_what_it_can_do)) {
        if (s.devices.isEmpty()) SettingsCard(Icons.Rounded.PhoneAndroid, tr(MR.strings.no_paired_phones_yet), tr(MR.strings.follow_the_steps_above_and_enter_the))
        s.devices.forEach { d ->
            var confirm by remember(d.id) { mutableStateOf(false) }
            // 开了「藏起私密库」且锁着：个数里不算私密库，免得和首页对不上露了馅
            val libs = s.libraries.count { (it.shareAll || d.id in it.shareWith) && !(priv.concealed && priv.isPrivateLibrary(it.id)) }
            SettingsExpander(Icons.Rounded.PhoneAndroid, d.name, lastSeenText(d)) {
                ExpanderRow(tr(MR.strings.libraries_it_can_see), if (libs == 0) tr(MR.strings.no_library_is_shared_with_it_yet) else trn(MR.plurals.libraries, libs, libs)) { QuietText(openLibraries) { Text(tr(MR.strings.set_up)) } }
                ExpanderRow(tr(MR.strings.allow_internet_access), tr(MR.strings.it_can_also_connect_when_its_not_on)) {
                    Switch(d.remote, { v -> admin.updateDevice(d, buildJsonObject { put("remote", JsonPrimitive(v)) }) })
                }
                ExpanderRow(tr(MR.strings.allow_editing_lyrics), tr(MR.strings.lyrics_edited_on_the_phone_are_written)) {
                    Switch(d.editLyrics, { v -> admin.updateDevice(d, buildJsonObject { put("editLyrics", JsonPrimitive(v)) }) })
                }
                ExpanderRow(tr(MR.strings.remove_this_phone), tr(MR.strings.it_loses_access_right_away_and_the)) {
                    TextButton({ confirm = true }) { Text(tr(MR.strings.remove_2), color = MaterialTheme.colorScheme.error) }
                }
            }
            if (confirm) Confirm(tr(MR.strings.remove, d.name), tr(MR.strings.this_phone_loses_access_right_away_the), tr(MR.strings.remove_2), { confirm = false }) {
                admin.act { app.api.removeDevice(d.id) }
            }
        }
    }
}

// ---------- 在外面访问 ----------

@Composable
internal fun RemotePage(app: AppState, admin: AdminModel, s: AdminState) {
    PageTitle(tr(MR.strings.access_away_from_home))
    TailnetPanel(app)
    val priv by app.privacy.state.collectAsState()
    SettingsGroup(tr(MR.strings.libraries_with_internet_access), tr(MR.strings.phones_only_see_these_libraries_when)) {
        s.libraries.filterNot { priv.hidden(it.id, "") }.forEach { lib ->
            SwitchCard(iconOf(lib), lib.name, shareText(lib, s.devices), lib.remote) { on -> admin.updateLibrary(lib, buildJsonObject { put("remote", JsonPrimitive(on)) }) }
        }
    }
    if (s.devices.isNotEmpty()) SettingsGroup(tr(MR.strings.phones_with_internet_access)) {
        s.devices.forEach { d ->
            SwitchCard(Icons.Rounded.PhoneAndroid, d.name, lastSeenText(d), d.remote) { on -> admin.updateDevice(d, buildJsonObject { put("remote", JsonPrimitive(on)) }) }
        }
    }
}

// ---------- 外观 ----------
