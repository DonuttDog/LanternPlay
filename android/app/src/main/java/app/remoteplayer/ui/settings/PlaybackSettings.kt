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
private fun cm(dp: Int) = tr(MR.strings.about_cm, "%.1f".format(dp / 160f * 2.54f))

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
    if (orientDialog) OptionDialog(tr(MR.strings.screen_direction_2), VideoOrientation.entries, st.videoOrientation.value, { it.title }, { st.videoOrientation.set(it) }, { orientDialog = false })
    SettingsPageScaffold(tr(MR.strings.video_playback), onBack) {
        SettingsGroup(null) {
            SettingRow(Icons.Rounded.History, tr(MR.strings.continue_where_you_left_off), resume.title) { dialog = true }
            SwitchRow(Icons.Rounded.Headphones, tr(MR.strings.keep_playing_video_sound_in_the), tr(MR.strings.keeps_the_sound_playing_after_you_leave), bg) { st.videoBackgroundAudio.set(it) }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            if (app.remoteplayer.ui.video.Pip.supported(ctx)) {
                val autoPip by st.videoAutoPip.state.collectAsState()
                SwitchRow(
                    Icons.Rounded.PictureInPictureAlt, tr(MR.strings.picture_in_picture_when_going_to_the),
                    tr(MR.strings.if_you_go_to_the_home_screen_while_a),
                    autoPip,
                ) { st.videoAutoPip.set(it) }
            }
            val subSize by st.subSize.state.collectAsState()
            val subColor by st.subColor.state.collectAsState()
            NavRow(Icons.Rounded.Subtitles, tr(MR.strings.subtitle_style), "${SubtitleStyle.sizeTitles[subSize]} · ${subColor.title}") { open(SettingsPage.SUBTITLE) }
            val orient by st.videoOrientation.state.collectAsState()
            SettingRow(Icons.Rounded.ScreenRotation, tr(MR.strings.screen_direction_2), orient.title) { orientDialog = true }
        }
        SettingsGroup(tr(MR.strings.gestures)) {
            SliderRow(tr(MR.strings.press_and_hold_speed_how_far_to_slide), cm(step), step.toFloat(), 40f..200f) { st.speedStepDp.set(it.toInt()) }
            SliderRow(tr(MR.strings.press_and_hold_speed_how_far_to_slide_2), cm(lock), lock.toFloat(), 40f..200f) { st.speedLockDp.set(it.toInt()) }
            val seekSteps = listOf(2, 3, 5, 10, 15, 20, 30, 45, 60)
            val seekIdx = seekSteps.indexOfFirst { it >= seekSec }.let { if (it < 0) seekSteps.lastIndex else it }
            SliderRow(tr(MR.strings.skip_length_buttons_and_double_tap), tr(MR.strings.s_4, seekSec), seekIdx.toFloat(), 0f..seekSteps.lastIndex.toFloat(), steps = seekSteps.size - 2) {
                st.seekStepSec.set(seekSteps[it.roundToInt().coerceIn(0, seekSteps.lastIndex)])
            }
        }
    }
    if (dialog) OptionDialog(tr(MR.strings.continue_where_you_left_off), ResumeMode.entries, resume, { it.title }, { st.resumeMode.set(it) }, { dialog = false })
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
    SettingsPageScaffold(tr(MR.strings.lyrics), onBack) {
        SettingsGroup(tr(MR.strings.lyrics_page)) {
            SliderRow(tr(MR.strings.lyrics_text_size), "$font sp", font.toFloat(), 12f..32f, steps = 9) { st.lyricFontSp.set(it.toInt()) }
            SettingRow(
                Icons.Rounded.Edit, tr(MR.strings.allow_editing_lyrics),
                if (editOn) tr(MR.strings.press_and_hold_a_line_for_1_second_on) else tr(MR.strings.off_so_lyrics_files_on_the_pc_arent),
                trailing = { Switch(editOn, { if (it) askEdit = true else st.lyricEditEnabled.set(false) }) },
            ) { if (editOn) st.lyricEditEnabled.set(false) else askEdit = true }
        }
        SettingsGroup(tr(MR.strings.shown_outside_the_app)) {
            SettingRow(
                Icons.Rounded.PictureInPicture, tr(MR.strings.floating_lyrics),
                when {
                    desk && !overlayOk -> tr(MR.strings.app_cant_show_on_top_of_other_apps_yet)
                    else -> tr(MR.strings.shows_lyrics_on_top_of_other_apps_while)
                },
                trailing = { Switch(desk, { on -> st.desktopLyrics.set(on); if (on && !overlayOk) LyricDisplay.openOverlaySettings(ctx) }) },
            ) { if (desk && !overlayOk) LyricDisplay.openOverlaySettings(ctx) else open(SettingsPage.DESKTOP) }
            SettingRow(
                Icons.Rounded.Notifications, tr(MR.strings.status_bar_lyrics),
                when {
                    !LyricDisplay.statusBarSupported() -> tr(MR.strings.needs_android_16_live_updates_when_on)
                    bar && !promoteOk -> tr(MR.strings.the_system_hasnt_allowed_live_updates)
                    else -> tr(MR.strings.shows_the_current_line_in_the_status)
                },
                trailing = { Switch(bar, { st.statusBarLyrics.set(it) }) },
            ) {
                if (bar && LyricDisplay.statusBarSupported() && !promoteOk) StatusBarLyrics.openPromotionSettings(ctx) else st.statusBarLyrics.set(!bar)
            }
            SwitchRow(Icons.Rounded.Lyrics, tr(MR.strings.lyrics_as_media_info), tr(MR.strings.shows_the_current_line_in_place_of_the), mediaInfo) { st.mediaInfoLyrics.set(it) }
            val priv = privateNow()
            if (priv.count > 0 && !priv.concealed) {
                val on = listOfNotNull(
                    tr(MR.strings.floating_lyrics).takeIf { priv.allows(PrivateAllow.DESKTOP_LYRICS) },
                    tr(MR.strings.status_bar_lyrics).takeIf { priv.allows(PrivateAllow.STATUS_LYRICS) },
                    tr(MR.strings.media_info).takeIf { priv.allows(PrivateAllow.MEDIA_INFO) },
                )
                NavRow(Icons.Rounded.Lock, tr(MR.strings.lyrics_in_private_libraries), if (on.isEmpty()) tr(MR.strings.none_are_shown_now_tap_to_choose) else tr(MR.strings.allowed, on.joined())) { open(SettingsPage.PRIVACY) }
            }
        }
    }
    if (askEdit) ConfirmDialog(
        tr(MR.strings.allow_editing_lyrics_2), tr(MR.strings.once_on_press_and_hold_a_line_for_1) + "\n\n" + tr(MR.strings.changes_are_written_straight_to_the_lrc),
        tr(MR.strings.turn_on), onConfirm = { st.lyricEditEnabled.set(true); askEdit = false }, onDismiss = { askEdit = false },
    )
}
