package app.remoteplayer.lyrics

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.remoteplayer.playback.Playback
import app.remoteplayer.storage.Privacy
import app.remoteplayer.storage.Settings as AppSettings
import app.remoteplayer.data.PrivateAllow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** 一次要显示的内容：当前歌词（没有则为 null）和歌名 */
data class LyricFrame(val line: String?, val title: String, val next: String? = null)

/**
 * 把正在播放的歌词送到 App 外：桌面悬浮歌词、状态栏（实时动态通知）。
 * 写进媒体信息的那一路在 [app.remoteplayer.playback.PlaybackService] 里（它持有 MediaSession）。
 */
object LyricDisplay {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    /** 从系统权限页回来时 +1，让桌面歌词重新判断有没有悬浮窗权限 */
    private val permissionTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun refresh() { permissionTick.value++ }

    /** 当前要显示的内容：暂停/没在播放时为 null。私密库的歌要用户放开 [what] 才显示 */
    private fun frames(playback: Playback, privacy: Privacy, what: PrivateAllow) = combine(
        combine(playback.ui, privacy.state) { m, priv ->
            m.isPlaying to m.current?.takeIf { !it.isVideo && !priv.blocks(it.root.key, it.file.path, what) }?.title
        }.distinctUntilChanged(),
        playback.currentLyricLine,
        playback.nextLyricLine,
    ) { (playing, title), line, next ->
        // 间奏的空行显示 ♪，不要在歌词和歌名之间来回跳；还没到第一句时 line 为 null，显示歌名
        if (playing && title != null) LyricFrame(line?.let { it.oneLine() ?: "♪" }, title, next.oneLine()) else null
    }.distinctUntilChanged()

    private fun String?.oneLine() = this?.replace('\n', ' ')?.takeIf { it.isNotBlank() }

    /** 只在 App 启动时调一次 */
    fun start(app: Context, playback: Playback, privacy: Privacy, st: AppSettings) {
        if (started) return
        started = true
        val foreground = ProcessLifecycleOwner.get().lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged()

        val floating = FloatingLyrics(app, st)
        scope.launch {
            combine(frames(playback, privacy, PrivateAllow.DESKTOP_LYRICS), st.desktopLyrics.state, st.desktopLyricsInApp.state, foreground, permissionTick) { f, on, inApp, fg, _ ->
                if (on && f != null && (inApp || !fg) && canDrawOverlays(app)) f else null
            }.distinctUntilChanged().collect { floating.show(it) }
        }
        scope.launch { st.desktopLyricsLocked.state.collect { floating.setLocked(it) } }
        scope.launch { st.deskStyleFlow().distinctUntilChanged().collect { floating.setStyle(it) } }

        val status = StatusBarLyrics(app)
        scope.launch {
            combine(frames(playback, privacy, PrivateAllow.STATUS_LYRICS), st.statusBarLyrics.state) { f, on -> if (on) f else null }
                .distinctUntilChanged().collect { status.show(it) }
        }
    }

    // ---------------- 权限 ----------------

    fun canDrawOverlays(context: Context) = Settings.canDrawOverlays(context)

    /** 打开“显示在其他应用上层”授权页（由用户自己打开开关） */
    fun openOverlaySettings(context: Context) {
        val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }.onFailure {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun statusBarSupported() = Build.VERSION.SDK_INT >= 36
}
