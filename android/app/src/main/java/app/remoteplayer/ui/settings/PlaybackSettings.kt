package app.remoteplayer.ui.settings

import app.remoteplayer.i18n.*
import app.remoteplayer.ui.components.SettingsGroup
import app.remoteplayer.ui.components.privateNow
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.remoteplayer.App
import app.remoteplayer.Routes.SettingsPage
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.storage.ResumeMode
import app.remoteplayer.storage.VideoOrientation
import androidx.compose.material.icons.rounded.ScreenRotation
import app.remoteplayer.lyrics.LyricDisplay
import app.remoteplayer.lyrics.StatusBarLyrics
import app.remoteplayer.ui.components.ConfirmDialog
import app.remoteplayer.ui.components.OptionDialog
import app.remoteplayer.ui.components.SettingRow
import app.remoteplayer.ui.components.SliderRow
import app.remoteplayer.ui.components.SwitchRow
import app.remoteplayer.ui.components.NavRow
import app.remoteplayer.storage.SubtitleStyle
import androidx.compose.material.icons.rounded.Subtitles

/** 手指要移多远：写厘米，比 dp 好懂 */
private fun cm(dp: Int) = "约 ${"%.1f".format(dp / 160f * 2.54f)} 厘米"

@Composable
internal fun VideoSettings(onBack: () -> Unit, open: (String) -> Unit) {
    val st = App.get().settings
    val resume by st.resumeMode.state.collectAsState()
    val step by st.speedStepDp.state.collectAsState()
    val lock by st.speedLockDp.state.collectAsState()
    val seekSec by st.seekStepSec.state.collectAsState()
    val bg by st.videoBackgroundAudio.state.collectAsState()
    var dialog by remember { mutableStateOf(false) }
    var orientDialog by remember { mutableStateOf(false) }
    if (orientDialog) OptionDialog("屏幕方向", VideoOrientation.entries, st.videoOrientation.value, { it.title }, { st.videoOrientation.set(it) }, { orientDialog = false })
    SettingsPageScaffold("视频播放", onBack) {
        SettingsGroup(null) {
            SettingRow(Icons.Rounded.History, "断点续播", resume.title) { dialog = true }
            SwitchRow(Icons.Rounded.Headphones, "后台播放视频声音", "离开播放页或锁屏时继续播放声音。关着时会暂停；歌曲和视频混着放的列表会跳过视频", bg) { st.videoBackgroundAudio.set(it) }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            if (app.remoteplayer.ui.video.Pip.supported(ctx)) {
                val autoPip by st.videoAutoPip.state.collectAsState()
                SwitchRow(
                    Icons.Rounded.PictureInPictureAlt, "回到桌面时变成小窗",
                    "播放视频时回到桌面，画面缩成小窗浮在其他 App 上面；播放页右上角也能随时点「小窗」。私密库的视频要在隐私设置里另外允许",
                    autoPip,
                ) { st.videoAutoPip.set(it) }
            }
            val subSize by st.subSize.state.collectAsState()
            val subColor by st.subColor.state.collectAsState()
            NavRow(Icons.Rounded.Subtitles, "字幕样式", "${SubtitleStyle.sizeTitles[subSize]} · ${subColor.title}") { open(SettingsPage.SUBTITLE) }
            val orient by st.videoOrientation.state.collectAsState()
            SettingRow(Icons.Rounded.ScreenRotation, "屏幕方向", orient.title) { orientDialog = true }
        }
        SettingsGroup("手势") {
            SliderRow("按住倍速：左右移多远换一档", cm(step), step.toFloat(), 40f..200f) { st.speedStepDp.set(it.toInt()) }
            SliderRow("按住倍速：上滑多远可以锁定", cm(lock), lock.toFloat(), 40f..200f) { st.speedLockDp.set(it.toInt()) }
            val seekSteps = listOf(2, 3, 5, 10, 15, 20, 30, 45, 60)
            val seekIdx = seekSteps.indexOfFirst { it >= seekSec }.let { if (it < 0) seekSteps.lastIndex else it }
            SliderRow("快进/快退步长（按钮和双击两侧）", "$seekSec 秒", seekIdx.toFloat(), 0f..seekSteps.lastIndex.toFloat(), steps = seekSteps.size - 2) {
                st.seekStepSec.set(seekSteps[it.roundToInt().coerceIn(0, seekSteps.lastIndex)])
            }
        }
    }
    if (dialog) OptionDialog("断点续播", ResumeMode.entries, resume, { it.title }, { st.resumeMode.set(it) }, { dialog = false })
}

/** 歌词的设置都在这一页：App 里的歌词页，和显示到 App 外面的 */
@Composable
internal fun LyricSettings(onBack: () -> Unit, open: (String) -> Unit) {
    val st = App.get().settings
    val ctx = LocalContext.current
    val desk by st.desktopLyrics.state.collectAsState()
    val bar by st.statusBarLyrics.state.collectAsState()
    val mediaInfo by st.mediaInfoLyrics.state.collectAsState()
    val font by st.lyricFontSp.state.collectAsState()
    val editOn by st.lyricEditEnabled.state.collectAsState()
    var askEdit by remember { mutableStateOf(false) }
    var overlayOk by remember { mutableStateOf(LyricDisplay.canDrawOverlays(ctx)) }
    var promoteOk by remember { mutableStateOf(StatusBarLyrics.canPromote(ctx)) }
    // 从系统设置页回来时刷新权限状态
    LifecycleResumeEffect(Unit) {
        overlayOk = LyricDisplay.canDrawOverlays(ctx)
        promoteOk = StatusBarLyrics.canPromote(ctx)
        LyricDisplay.refresh()
        onPauseOrDispose {}
    }
    SettingsPageScaffold("歌词", onBack) {
        SettingsGroup("歌词页") {
            SliderRow("歌词字号", "$font sp", font.toFloat(), 12f..32f, steps = 9) { st.lyricFontSp.set(it.toInt()) }
            SettingRow(
                Icons.Rounded.Edit, "允许修改歌词",
                if (editOn) "在歌词页按住某句 1 秒即可修改文字，会改动电脑上的 .lrc 文件（自动备份）" else "关闭（防止误改电脑上的歌词文件）",
                trailing = { Switch(editOn, { if (it) askEdit = true else st.lyricEditEnabled.set(false) }) },
            ) { if (editOn) st.lyricEditEnabled.set(false) else askEdit = true }
        }
        SettingsGroup("显示在 App 外面") {
            SettingRow(
                Icons.Rounded.PictureInPicture, "桌面歌词",
                when {
                    desk && !overlayOk -> "还没有悬浮窗权限：点右侧开关旁的这一行去打开「显示在其他应用上层」"
                    else -> "播放时在其他应用上方显示歌词。点这里调整颜色、透明度和样式"
                },
                trailing = { Switch(desk, { on -> st.desktopLyrics.set(on); if (on && !overlayOk) LyricDisplay.openOverlaySettings(ctx) }) },
            ) { if (desk && !overlayOk) LyricDisplay.openOverlaySettings(ctx) else open(SettingsPage.DESKTOP) }
            SettingRow(
                Icons.Rounded.Notifications, "状态栏歌词",
                when {
                    !LyricDisplay.statusBarSupported() -> "需要 Android 16（实时动态）。开启后当前歌词会显示在通知栏里"
                    bar && !promoteOk -> "系统还没允许本 App 的「实时动态」：点此去打开。未允许时歌词只显示在通知栏"
                    else -> "用 Android 16 实时动态在状态栏胶囊 / 原子岛显示当前歌词"
                },
                trailing = { Switch(bar, { st.statusBarLyrics.set(it) }) },
            ) {
                if (bar && LyricDisplay.statusBarSupported() && !promoteOk) StatusBarLyrics.openPromotionSettings(ctx) else st.statusBarLyrics.set(!bar)
            }
            SwitchRow(Icons.Rounded.Lyrics, "媒体信息显示歌词", "锁屏、媒体卡片、原子岛音乐卡、蓝牙/车机的歌名处改为显示当前歌词", mediaInfo) { st.mediaInfoLyrics.set(it) }
            val priv = privateNow()
            if (priv.count > 0 && !priv.concealed) {
                val on = listOfNotNull(
                    "桌面歌词".takeIf { priv.allows(PrivateAllow.DESKTOP_LYRICS) },
                    "状态栏歌词".takeIf { priv.allows(PrivateAllow.STATUS_LYRICS) },
                    "媒体信息".takeIf { priv.allows(PrivateAllow.MEDIA_INFO) },
                )
                NavRow(Icons.Rounded.Lock, "私密库的歌词", if (on.isEmpty()) "现在都不显示 · 点此选择要显示的" else "已允许：" + on.joinToString("、")) { open(SettingsPage.PRIVACY) }
            }
        }
    }
    if (askEdit) ConfirmDialog(
        "允许修改歌词？", "开启后，在歌词页按住某一句 1 秒可以修改这句的文字（例如错别字）。" + "\n\n" + "修改会直接写入电脑上的 .lrc 文件，修改前电脑会自动备份原文件。",
        "开启", onConfirm = { st.lyricEditEnabled.set(true); askEdit = false }, onDismiss = { askEdit = false },
    )
}
