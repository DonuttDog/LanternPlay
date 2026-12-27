package app.remoteplayer.desktop.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NoEncryption
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.net.AdminState
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.desktop.storage.LOCK_DELAYS
import app.remoteplayer.desktop.storage.lockDelayTitle
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.SettingsPage
import app.remoteplayer.desktop.ui.components.AppDialog
import app.remoteplayer.desktop.ui.components.Confirm
import app.remoteplayer.desktop.ui.components.QuietButton
import app.remoteplayer.desktop.ui.components.QuietText
import app.remoteplayer.desktop.ui.components.RecordDialog
import app.remoteplayer.desktop.ui.components.SetPinDialog
import app.remoteplayer.desktop.ui.components.UnlockDialog
import app.remoteplayer.desktop.ui.components.hotkey
import app.remoteplayer.desktop.ui.theme.Dimens
import app.remoteplayer.desktop.ui.theme.iconOf
import app.remoteplayer.desktop.win.HotAction
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format

/** 把库设为私密 / 取消私密。设为私密要先有密码，再确认一次（可以顺便清掉已有的记录） */
class PrivacyToggle internal constructor(private val app: AppState, private val ask: (id: String, name: String, path: String) -> Unit) {
    fun toggle(id: String, name: String, path: String, on: Boolean) {
        if (on) ask(id, name, path)
        else app.requireUnlock { app.privateActions.setNormal(id); app.toast("「$name」不再是私密库") }
    }
}

@Composable
fun rememberPrivacyToggle(app: AppState): PrivacyToggle {
    var pending by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var needPin by remember { mutableStateOf(false) }
    val t = remember { PrivacyToggle(app) { id, name, path -> pending = Triple(id, name, path); needPin = !app.privacy.hasPin } }
    pending?.let { (id, name, path) ->
        // 先设密码：设好了接着问要不要设为私密，取消了就算了
        if (needPin) SetPinDialog(app, { needPin = false; if (!app.privacy.hasPin) pending = null }) {}
        else MakePrivateDialog(name, { pending = null }) { clear ->
            app.privateActions.setPrivate(id, path, clear)
            app.requireUnlock {} // 刚设置过密码时已经是解锁状态
            app.toast("已设为私密。首页右上角可以随时锁上")
        }
    }
    return t
}

@Composable
private fun MakePrivateDialog(name: String, onDismiss: () -> Unit, onOk: (clear: Boolean) -> Unit) {
    var clear by remember { mutableStateOf(false) }
    AppDialog(
    onDismiss, title = { Text("把「$name」设为私密？") },
    text = { Column {
        Text(
            "设为私密后：\n" +
                "· 锁着时首页和设置里都不显示这个库，打开要输入密码\n" +
                "· 只在这台电脑上记进度（在库里面接着看），不进首页的最近列表，也不同步给手机\n" +
                "· 不显示桌面歌词，托盘图标不显示歌名；截屏、录屏和屏幕共享拍不到播放器窗口\n" +
                "· 这些都可以在「设置 → 隐私与私密库」里调整\n" +
                "· 只在播放器里隐藏：会用资源管理器的人仍然能找到这个文件夹",
        )
        // 清掉就找不回来了：要自己勾，不跟「确定」放在一起
        Row(
            Modifier.fillMaxWidth().padding(top = Dimens.md).clip(MaterialTheme.shapes.small).toggleable(clear, role = Role.Checkbox) { clear = it }.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(clear, null, Modifier.padding(end = Dimens.sm))
            Column {
                Text("同时清除这个库已有的记录", style = MaterialTheme.typography.bodyMedium)
                Text("最近看过和看到哪，不能恢复。收藏、书签留着", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } },
    confirmButton = { TextButton({ onDismiss(); onOk(clear) }) { Text("设为私密") } },
    dismissButton = { QuietText(onDismiss) { Text("取消") } },
    )
}

/** 设置 → 隐私与私密库：和手机上的「隐私」页对应 */
@Composable
fun PrivacyPage(app: AppState, s: AdminState?, toggle: PrivacyToggle, go: (SettingsPage) -> Unit) {
    val priv by app.privacy.state.collectAsState()
    val unlocked = priv.unlocked
    val lockDelay by app.privacy.lockDelaySec.collectAsState()
    val data by app.store.data.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    var recording by remember { mutableStateOf(false) }
    val hasPin = priv.hasPin
    // 开了「藏起私密库」且锁着：私密库那几组整个不显示，看起来像没用这个功能（长按首页标题解锁后才出现）
    val concealed = priv.concealed
    /** 放开限制、看私密库名字之类要先解锁；收紧随时可以 */
    fun guarded(f: () -> Unit) { if (!hasPin || unlocked) f() else app.requireUnlock(f) }

    PageTitle("隐私与私密库")
    Note("私密库在这台电脑上要输入密码才看得到，和手机上的私密设置互不相干。")

    if (!concealed) SettingsGroup("私密媒体库") {
        if (!hasPin) {
            SettingsCard(Icons.Rounded.Lock, "还没有设置密码", "设好密码后，就能在下面、媒体库的设置里或首页库卡片的右键菜单里把库设为私密") {
                Button({ dialog = "pin" }) { Text("设置密码") }
            }
        } else {
            val names = s?.libraries?.filter { priv.isPrivateLibrary(it.id) }?.map { it.name }.orEmpty()
            SettingsCard(
                if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                when {
                    priv.count == 0 -> "还没有私密库"
                    unlocked && names.isNotEmpty() -> "私密库：" + names.joinToString("、")
                    else -> "${priv.count} 个私密库（解锁后显示名称）"
                },
                if (unlocked) "已解锁" else "已锁上",
            ) {
                if (unlocked) QuietButton(app::lockPrivate) { Text("立即锁上") } else Button({ app.requireUnlock {} }) { Text("解锁") }
            }
            SettingsCard(Icons.Rounded.LockClock, "自动锁上", "正在放私密库里的音乐时，等放完或暂停后再锁") {
                ChoiceButton(LOCK_DELAYS, lockDelay.takeIf { it in LOCK_DELAYS } ?: 60, ::lockDelayTitle) { sec ->
                    // 改得更久（或从不）算放宽，要先解锁
                    val looser = sec < 0 || (lockDelay >= 0 && sec > lockDelay)
                    if (looser) guarded { app.privacy.setLockDelay(sec) } else app.privacy.setLockDelay(sec)
                }
            }
            val k = app.hotkey(HotAction.PANIC)
            SettingsCard(
                Icons.Rounded.Keyboard, "老板键",
                if (k.isEmpty()) "还没有设置。设好后在任何程序里按下：暂停播放、锁上私密库并把播放器收到后台" else "在任何程序里按 $k：暂停播放、锁上私密库并把播放器收到后台",
            ) {
                QuietButton({ recording = true }) { Text(k.ifEmpty { "设置" }) }
                if (k.isNotEmpty()) QuietText({ app.store.update { it.copy(hotkeys = it.hotkeys + (HotAction.PANIC.id to "")) } }) { Text("清除") }
            }
            SwitchCard(
                Icons.Rounded.VisibilityOff, "藏起私密库",
                "锁着时首页和设置里都不提私密库，长按首页左上角的「留灯」才能解锁",
                priv.hideEntry,
            ) { on -> if (on) dialog = "hide" else app.privacy.setHideEntry(false) }
            SettingsCard(Icons.Rounded.Password, "修改密码", null, onClick = { dialog = "change" })
            SettingsCard(Icons.Rounded.NoEncryption, "关闭私密功能", "所有私密库恢复成普通媒体库，删除密码", danger = true, onClick = { dialog = "off" })
        }
    }

    if (s != null && s.libraries.isNotEmpty() && (unlocked || !hasPin)) SettingsGroup("哪些库是私密的") {
        s.libraries.forEach { lib ->
            SwitchCard(iconOf(lib), lib.name, Format.counts(lib, books = true).ifEmpty { null }, priv.isPrivateLibrary(lib.id)) { on -> toggle.toggle(lib.id, lib.name, lib.path, on) }
        }
    } else if (hasPin && !unlocked && priv.count > 0 && !concealed) SettingsGroup("哪些库是私密的") {
        SettingsCard(Icons.Rounded.Lock, "解锁后可以修改", null) { Button({ app.requireUnlock {} }) { Text("解锁") } }
    }

    if (hasPin && !concealed) SettingsGroup("私密库里允许", "除了「记住进度」默认都关着。打开要先解锁") {
        fun set(a: PrivateAllow, on: Boolean) { if (on) guarded { app.privateActions.setAllowed(a, true) } else app.privateActions.setAllowed(a, false) }
        SwitchCard(
            Icons.Rounded.Bookmark, "记住进度",
            "视频、漫画和小说从上次的位置接着看。只存在这台电脑上，不进首页，不同步给手机",
            priv.allows(PrivateAllow.PROGRESS),
        ) { on -> if (on) set(PrivateAllow.PROGRESS, true) else dialog = "progressOff" }
        SwitchCard(
            Icons.Rounded.History, "最近看过、听过的列表",
            "显示在解锁后的私密库页面，不会出现在播放器首页。关闭时清除已有的列表",
            priv.allows(PrivateAllow.HISTORY),
        ) { set(PrivateAllow.HISTORY, it) }
        SwitchCard(Icons.Rounded.Image, "私密库页面显示缩略图和封面", "关闭时只显示文件名", priv.allows(PrivateAllow.RECENT_THUMBS)) { set(PrivateAllow.RECENT_THUMBS, it) }
        SwitchCard(Icons.Rounded.Lyrics, "桌面歌词", "放私密库的歌时也显示桌面歌词（要先打开桌面歌词）", priv.allows(PrivateAllow.DESKTOP_LYRICS)) { set(PrivateAllow.DESKTOP_LYRICS, it) }
        SwitchCard(Icons.Rounded.Notifications, "托盘图标显示歌名", "关闭时托盘的提示和右键菜单里显示「私密内容」", priv.allows(PrivateAllow.MEDIA_INFO)) { set(PrivateAllow.MEDIA_INFO, it) }
        SwitchCard(
            Icons.Rounded.Screenshot, "截屏、录屏和屏幕共享",
            "关闭时，显示着私密内容的播放器窗口不会出现在截图、录屏和会议共享屏幕里（Windows 10 2004 及以上）",
            priv.allows(PrivateAllow.CAPTURE),
        ) { set(PrivateAllow.CAPTURE, it) }
    }

    SettingsGroup("播放记录", "对所有库生效") {
        SwitchCard(Icons.Rounded.OndemandVideo, "记录最近看过和进度", "关掉后视频每次都从头放，也不和手机互相同步进度；小说和图片也不记看到哪", !data.noVideoHistory) { on -> app.store.update { it.copy(noVideoHistory = !on) } }
        SwitchCard(Icons.Rounded.MusicNote, "记录最近听过", "关掉后长音频听到哪也不记", !data.noMusicHistory) { on -> app.store.update { it.copy(noMusicHistory = !on) } }
    }
    SettingsGroup("清除记录", "进度会和手机同步；这里清除只影响这台电脑") {
        SettingsCard(Icons.Rounded.History, "清除最近看过", null, onClick = { dialog = "clearVideo" })
        SettingsCard(Icons.Rounded.MusicNote, "清除最近听过", null, onClick = { dialog = "clearMusic" })
        SettingsCard(Icons.Rounded.Bookmark, "清除这台电脑上的视频进度和「看过」标记", "和手机同步过的进度还存在服务里，打开时仍会接着放", onClick = { dialog = "clearPos" })
        SettingsCard(Icons.AutoMirrored.Rounded.MenuBook, "清除小说和图片看到哪", "首页「继续」里的也会没有；书签和每本书的设置留着", onClick = { dialog = "clearRead" })
        SettingsCard(Icons.Rounded.DeleteSweep, "全部清除", "这台电脑上的最近看过、听过、进度、看书的位置和「看过」标记。设置、媒体库和文件不受影响", danger = true, onClick = { dialog = "clearAll" })
    }

    if (recording) RecordDialog(HotAction.PANIC, { recording = false }) { c -> app.store.update { it.copy(hotkeys = it.hotkeys + (HotAction.PANIC.id to c.toString())) } }
    when (dialog) {
        "progressOff" -> AppDialog(
            { dialog = null }, title = { Text("不再记住进度") },
            text = { Text("私密库里已经记下的（视频放到哪、漫画和小说看到哪）要不要清掉？清掉不能恢复；留着的话，以后重新打开这个开关还能接着看。") },
            confirmButton = {
                Row {
                    TextButton({ dialog = null; app.privateActions.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true); app.toast("以后不记了，已有的也清掉了") }) { Text("清掉已有的", color = MaterialTheme.colorScheme.error) }
                    TextButton({ dialog = null; app.privateActions.setAllowed(PrivateAllow.PROGRESS, false); app.toast("以后不记了，已有的留着") }) { Text("只是不再记") }
                }
            },
            dismissButton = { QuietText({ dialog = null }) { Text("取消") } },
        )
        "pin" -> SetPinDialog(app, { dialog = null }) { app.toast("密码已设置，现在可以把库设为私密了") }
        "hide" -> Confirm(
            "藏起私密库？",
            "锁着时：首页不再显示「私密媒体库」，设置里也不提私密库，看起来像没有用这个功能。\n\n" +
                "要打开时：在首页长按左上角的「留灯」，再输入密码。\n\n请记住这个方法（项目的使用教程里也写着）。",
            "藏起来", { dialog = null },
        ) { app.privacy.setHideEntry(true); app.toast("已藏起，锁上后首页和设置里就看不到了") }
        "change" -> UnlockDialog(app, "输入现在的密码", { if (dialog == "change") dialog = null }) { dialog = "newPin" }
        "newPin" -> SetPinDialog(app, { dialog = null }) { app.toast("密码已修改") }
        "off" -> UnlockDialog(app, "输入密码以关闭私密功能", { if (dialog == "off") dialog = null }) { dialog = "offConfirm" }
        "offConfirm" -> Confirm("关闭私密功能？", "所有私密库会恢复成普通媒体库，直接显示在首页；密码会被删除。", "关闭", { dialog = null }) {
            app.privateActions.turnOff(); app.toast("私密功能已关闭")
        }
        "clearVideo" -> Confirm("清除最近看过？", "只清除列表，进度不受影响。", "清除", { dialog = null }) { app.store.records.clearRecents(music = false); app.toast("已清除") }
        "clearMusic" -> Confirm("清除最近听过？", "长音频听到哪也一起清掉，下次从头放。", "清除", { dialog = null }) { app.store.records.clearRecents(music = true); app.toast("已清除") }
        "clearPos" -> Confirm("清除这台电脑上的视频进度？", "「看过」的标记也会去掉。和手机同步过的进度存在服务里，不受影响，打开那些视频时仍会接着放。", "清除", { dialog = null }) { app.store.records.clearPositions(); app.toast("已清除") }
        "clearRead" -> Confirm("清除小说和图片看到哪？", "打开时会从头开始看。书签、编码和章节规则这些留着。", "清除", { dialog = null }) { app.store.records.clearReading(); app.toast("已清除") }
        "clearAll" -> Confirm("全部清除？", "这台电脑上的最近看过、最近听过、视频进度、小说和图片看到的位置、「看过」标记都会清掉，不能恢复。" +
            // 藏起了私密库又锁着时，这里也不提它
            (if (priv.count > 0 && !concealed) "\n\n私密库的也一起清：看过什么、看到哪。只想清普通库的，用上面几项。" else "") +
            "\n\n书签、收藏、设置、媒体库和文件不受影响。", "全部清除", { dialog = null }) {
            app.store.records.clearAllHistory(); app.toast("播放记录已全部清除")
        }
    }
}
