package app.remoteplayer.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NoEncryption
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.remoteplayer.App
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.data.Root
import app.remoteplayer.i18n.*
import app.remoteplayer.storage.PrivateCacheKeep
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.OptionDialog
import app.remoteplayer.ui.components.SetPinDialog
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SettingsGroup
import app.remoteplayer.ui.components.ShieldScreen
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.components.UnlockDialog
import app.remoteplayer.ui.components.biometricAvailable
import app.remoteplayer.ui.components.privateNow
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.util.AppMessages
import app.remoteplayer.util.Format

private val lockDelays = listOf(0, 60, 300, 1800)
private fun delayTitle(s: Int) = when (s) { 0 -> "离开 App 立即锁上"; 60 -> "离开 1 分钟后"; 300 -> "离开 5 分钟后"; else -> "离开 30 分钟后" }

/** 隐私：私密媒体库的密码与锁定、播放记录开关、一键清除 */
@Composable
internal fun PrivacySettings(onBack: () -> Unit) {
    val app = App.get()
    val ctx = LocalContext.current
    val p = app.privacy
    val st = app.settings
    val priv = privateNow()
    val hasPin = priv.hasPin
    val unlocked = priv.unlocked
    val none = priv.count == 0
    val bio by p.biometric.collectAsState()
    val delay by p.lockDelaySec.collectAsState()
    // 开了「藏起私密库」且锁着：私密库那几节整个不显示，看起来像没用这个功能（长按首页标题解锁后才出现）
    val concealed = priv.concealed
    val noMusic by st.noMusicHistory.state.collectAsState()
    val noVideo by st.noVideoHistory.state.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    /** 需要先解锁才能做的操作 */
    var afterUnlock by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(f: () -> Unit) { if (!hasPin || unlocked) f() else afterUnlock = f }

    SettingsPageScaffold("隐私", onBack) {
      if (!concealed) {
        SettingsGroup("私密媒体库") {
            Text(
                "在首页长按一个媒体库，可以把它设为私密。私密库不出现在首页，输入密码或指纹后在私密页里打开。",
                Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.xs),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!hasPin) {
                SettingRow(Icons.Rounded.Password, "设置密码", "设好后就可以把库设为私密") { dialog = "pin" }
            } else {
                val names = priv.eachLibrary { Root.of(it).title }
                if (unlocked && !none) ShieldScreen() // 下面列着私密库的名字
                SettingRow(
                    if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    if (none) "还没有私密库" else "私密库：" + if (unlocked) names.joinToString("、") else "${priv.count} 个（解锁后显示名称）",
                    if (unlocked) "已解锁 · 点此立即锁上" else "已锁上 · 点此解锁",
                ) { if (unlocked) { p.lock(); AppMessages.show("已锁上") } else afterUnlock = {} }
                SettingRow(Icons.Rounded.LockClock, "自动锁上", delayTitle(delay)) { dialog = "delay" }
                SwitchRow(
                    Icons.Rounded.VisibilityOff, "藏起私密库",
                    "首页一直不提私密库，锁着时设置里也不提；长按首页左上角的「留灯」才能进去", priv.hideEntry,
                ) { if (it) dialog = "hide" else p.setHideEntry(false) }
                if (biometricAvailable(ctx)) SwitchRow(Icons.Rounded.Fingerprint, "使用指纹解锁", "不行时仍可输入密码", bio) { p.setBiometric(it) }
                SettingRow(Icons.Rounded.Password, "修改密码", if (bio && biometricAvailable(ctx)) "忘了旧密码也可以用指纹重设" else null) { dialog = "pin" }
                SettingRow(Icons.Rounded.NoEncryption, "关闭私密功能", "所有库取消私密，删除密码", titleColor = MaterialTheme.colorScheme.error) { dialog = "off" }
            }
        }

        if (hasPin) {
            SettingsGroup("私密库里允许") {
                Text(
                    "进度和最近看过只在私密页里用到，默认打开；其余默认关闭，打开要先解锁。",
                    Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.xs),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 放开限制要先解锁；收紧随时可以
                fun set(what: PrivateAllow, on: Boolean) { if (on) guarded { app.privateActions.setAllowed(what, true) } else app.privateActions.setAllowed(what, false) }
                SwitchRow(Icons.Rounded.Lyrics, "桌面歌词", "播放私密库的歌时也显示悬浮歌词（要先开启桌面歌词）", priv.allows(PrivateAllow.DESKTOP_LYRICS)) { set(PrivateAllow.DESKTOP_LYRICS, it) }
                SwitchRow(Icons.Rounded.Subtitles, "状态栏歌词", "歌词和歌名会出现在状态栏、通知栏，锁屏上也可能看到", priv.allows(PrivateAllow.STATUS_LYRICS)) { set(PrivateAllow.STATUS_LYRICS, it) }
                SwitchRow(Icons.Rounded.Notifications, "通知栏、锁屏和蓝牙显示歌名", "包括封面和媒体信息歌词；关闭时显示「私密内容」", priv.allows(PrivateAllow.MEDIA_INFO)) { set(PrivateAllow.MEDIA_INFO, it) }
                SwitchRow(Icons.Rounded.Screenshot, "截屏和录屏", "最近任务里也会显示画面", priv.allows(PrivateAllow.CAPTURE)) { set(PrivateAllow.CAPTURE, it) }
                SwitchRow(Icons.Rounded.PictureInPicture, "画中画小窗", "私密库的视频也能变成小窗，浮在其他 App 上面", priv.allows(PrivateAllow.PIP)) { set(PrivateAllow.PIP, it) }
                SwitchRow(
                    Icons.Rounded.Bookmark, "记住进度",
                    "视频从上次的位置接着放，漫画记住看到第几张。只在私密库里面用到，没有缩略图，不同步到电脑",
                    priv.allows(PrivateAllow.PROGRESS),
                ) { on ->
                    if (on) set(PrivateAllow.PROGRESS, true) else dialog = "progressOff"
                }
                SwitchRow(
                    Icons.Rounded.History, "最近看过、听过的列表",
                    "只显示在解锁后的私密页，单独保存，不会出现在首页。关闭时清除已有的列表",
                    priv.allows(PrivateAllow.HISTORY),
                ) { set(PrivateAllow.HISTORY, it) }
                SwitchRow(
                    Icons.Rounded.Image, "私密页里显示缩略图和封面", "视频和漫画的画面；关闭时只显示名字",
                    priv.allows(PrivateAllow.RECENT_THUMBS),
                ) { set(PrivateAllow.RECENT_THUMBS, it) }
            }
        }

        if (hasPin) {
            SettingsGroup("私密库的图片缓存") {
                val keep by p.cacheKeep.collectAsState()
                var bytes by remember { mutableStateOf<Long?>(null) }
                LaunchedEffect(keep, dialog) { bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.cacheBytes(privateOnly = true) } }
                Text(
                    "私密库的缩略图和看过的图片单独存在手机上，翻看时不用每次重新下载；删除后只能重新从电脑取。",
                    Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.xs),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingRow(Icons.Rounded.LockClock, "保留方式", "${keep.title}：${keep.summary}") { dialog = "cacheKeep" }
                SettingRow(
                    Icons.Rounded.DeleteSweep, "立即删除私密库的图片缓存", bytes?.let { if (it > 0) "占用 ${Format.size(it)}" else "现在没有缓存" },
                    titleColor = MaterialTheme.colorScheme.error,
                ) { dialog = "clearPrivateCache" }
            }
        }

      }

        SettingsGroup("播放记录") {
            SwitchRow(Icons.Rounded.MusicNote, "记录最近听过", "关掉后所有库都不记，上次的播放队列和长音频听到哪也不记", !noMusic) { st.noMusicHistory.set(!it) }
            SwitchRow(Icons.Rounded.OndemandVideo, "记录最近看过和进度", "关掉后看到哪也不记，不同步到电脑", !noVideo) { st.noVideoHistory.set(!it) }
        }

        SettingsGroup("清除记录") {
            SettingRow(Icons.Rounded.MusicNote, "清除最近听过", null) { dialog = "clearMusic" }
            SettingRow(Icons.Rounded.History, "清除最近看过和视频进度", if (concealed || none) "每个视频放到哪也一起清" else "普通库里视频的播放进度会一起清除；私密库的在私密页里清") { dialog = "clearVideo" }
            SettingRow(Icons.Rounded.Search, "清除搜索记录", null) { dialog = "clearSearch" }
            SettingRow(Icons.Rounded.DeleteSweep, "全部清除", "长按桌面上的 App 图标也能找到「清除播放记录」", titleColor = MaterialTheme.colorScheme.error) { dialog = "clearAll" }
            Text(
                "电脑上记的播放进度是多台设备共用的，这里清除只影响这台手机。",
                Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    afterUnlock?.let { f -> UnlockDialog(onUnlocked = { afterUnlock = null; f() }, onDismiss = { afterUnlock = null }) }
    when (dialog) {
        "pin" -> SetPinDialog(onDone = { dialog = null; AppMessages.show("密码已保存") }, onDismiss = { dialog = null })
        "cacheKeep" -> OptionDialog("私密库图片缓存的保留方式", PrivateCacheKeep.entries, app.privacy.cacheKeep.collectAsState().value, { "${it.title}：${it.summary}" }, { p.setCacheKeep(it) }, { dialog = null })
        "clearPrivateCache" -> ConfirmDialog("删除私密库的图片缓存？", "缩略图和看过的图片会从这台手机上删除，下次打开时重新从电脑下载。", "删除", destructive = true,
            onConfirm = {
                dialog = null
                Thread { app.clearPrivateCache() }.start()
                AppMessages.show("已删除私密库的图片缓存")
            }, onDismiss = { dialog = null })
        "delay" -> OptionDialog("自动锁上", lockDelays, delay, ::delayTitle, { p.setLockDelay(it) }, { dialog = null })
        "hide" -> ConfirmDialog(
            "藏起私密库？",
            "首页不再显示「私密媒体库」，锁着时设置里也不提私密库，看起来像没有用这个功能。\n\n" +
                "要打开时：长按首页左上角的「留灯」，再输入密码或指纹。\n\n" +
                "请记住这个方法（项目的使用教程里也写着）。",
            "藏起来",
            onConfirm = { p.setHideEntry(true); dialog = null; AppMessages.show("已藏起，锁上后首页和设置里就看不到了") }, onDismiss = { dialog = null },
        )
        "off" -> ConfirmDialog(
            "关闭私密功能？", "所有私密库会变回普通库并一直显示在首页，密码会被删除，私密页的最近记录和书架会清掉。", "关闭", destructive = true,
            onConfirm = { dialog = null; guarded { app.privateActions.turnOff(); AppMessages.show("私密功能已关闭") } }, onDismiss = { dialog = null },
        )
        "progressOff" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("不再记住进度") },
            text = { Text("私密库里已经记下的（视频放到哪、漫画和小说看到哪）要不要清掉？清掉不能恢复；留着的话，以后重新打开这个开关还能接着看。") },
            confirmButton = { TextButton({ app.privateActions.setAllowed(PrivateAllow.PROGRESS, false); dialog = null; AppMessages.show("以后不记了，已有的留着") }) { Text("只是不再记") } },
            dismissButton = {
                TextButton({
                    app.privateActions.setAllowed(PrivateAllow.PROGRESS, false, clearProgress = true)
                    dialog = null; AppMessages.show("以后不记了，已有的也清掉了")
                }) { Text("清掉已有的", color = MaterialTheme.colorScheme.error) }
            },
        )
        "clearMusic" -> ConfirmDialog("清除最近听过？", "长音频听到哪也一起清掉，下次从头放。", "清除", destructive = true,
            onConfirm = { app.store.records.clearRecents(music = true); dialog = null; AppMessages.show("已清除") }, onDismiss = { dialog = null })
        "clearVideo" -> ConfirmDialog("清除最近看过和视频进度？", "清掉这台手机上记的：最近看过的、每个视频放到哪。电脑上记的进度还在，再打开时可能又从那里接着放。" + if (concealed || none) "" else "私密库的不受影响。", "清除", destructive = true,
            onConfirm = { app.store.records.clearRecents(music = false); app.store.records.clearPositions(); dialog = null; AppMessages.show("已清除") }, onDismiss = { dialog = null })
        "clearSearch" -> ConfirmDialog("清除搜索记录？", null, "清除", destructive = true,
            onConfirm = { st.searchHistory.set(""); dialog = null; AppMessages.show("已清除") }, onDismiss = { dialog = null })
        "clearAll" -> ConfirmDialog("全部清除？", clearAllText(), "全部清除", destructive = true,
            onConfirm = { clearAllHistory(); dialog = null; AppMessages.show("播放记录已全部清除") }, onDismiss = { dialog = null })
    }
}

/** 「全部清除」会清掉什么（设置页和桌面快捷方式共用）。藏起了私密库又锁着时，这里也不提它 */
fun clearAllText(inSettings: Boolean = true): String {
    val private = App.get().privacy.now.let { it.count > 0 && !it.concealed }
    return "「最近」「继续」、视频放到哪、漫画和小说看到哪、搜索记录和上次的播放队列都会清掉，不能恢复。" +
        (if (private) "\n\n私密库的也一起清：看过什么、看到哪、图片缓存。只想清普通库的，${if (inSettings) "用上面几项" else "到 App 的「设置 → 隐私与播放记录」里分开清"}。" else "") + "\n\n收藏、书签、下载和文件不受影响。"
}

/** 一键清除（设置页和桌面快捷方式共用） */
fun clearAllHistory() {
    val app = App.get()
    app.store.records.clearAllHistory()
    Thread { app.clearPrivateCache() }.start() // 一键清除时私密库的图片缓存也一起删
    app.settings.searchHistory.set("")
}
