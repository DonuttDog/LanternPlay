package app.remoteplayer.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.remoteplayer.App
import app.remoteplayer.MainActivity
import app.remoteplayer.data.PrivateAllow
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 后台播放服务：把 [Playback] 的播放器交给系统，负责通知栏、锁屏、耳机/蓝牙控制，播放时让 App 留在后台。
 * 播放器本身属于 App，服务退出不影响队列。
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var session: MediaSession
    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        val app = App.get()
        val player = app.playback.sessionPlayer
        player.isMasked = { key -> app.privacy.blocks(key, PrivateAllow.MEDIA_INFO) }
        scope.launch { app.privacy.state.collect { player.refresh() } }
        scope.launch {
            combine(app.playback.currentLyricLine, app.settings.mediaInfoLyrics.state) { line, on ->
                if (on) line?.replace("\n", " ")?.takeIf { it.isNotBlank() } else null
            }.collect { player.lyric = it }
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // 封面和播放走同一条连电脑的线路（带令牌、认得虚拟地址）
        val covers = DataSourceBitmapLoader.Builder(this)
            .setDataSourceFactory(DefaultDataSource.Factory(this, OkHttpDataSource.Factory(app.api.client))).build()
        session = MediaSession.Builder(this, player)
            .setId("playback").setSessionActivity(open).setBitmapLoader(CacheBitmapLoader(covers)).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    /** 划掉任务时，没在播放就退出 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!App.get().playback.ui.value.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session.release()
        super.onDestroy()
    }
}
