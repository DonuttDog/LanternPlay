package app.remoteplayer.novel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import app.remoteplayer.i18n.*
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.remoteplayer.App
import app.remoteplayer.MainActivity
import app.remoteplayer.R
import app.remoteplayer.Routes
import app.remoteplayer.data.PrivateAllow
import app.remoteplayer.i18n.*
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** 听书时留在后台，管通知栏、锁屏、耳机的控制。和放音乐的分开：两边各有各的通知，互不影响 */
@OptIn(UnstableApi::class)
class SpeechService : MediaSessionService() {
    private lateinit var session: MediaSession
    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        val app = App.get()
        // 先建好：交给它建的话，名字按系统的语言，不按 App 里选的
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, tr(MR.strings.read_aloud), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).setNotificationId(NOTIFICATION).setChannelId(CHANNEL).setChannelName(R.string.channel_speech).build(),
        )
        val player = SpeechPlayer(app)
        session = MediaSession.Builder(this, player).setId("novel-speech").build()
        scope.launch {
            combine(app.speech.now, app.privacy.state) { now, _ -> now }.collect { now ->
                player.refresh()
                if (now != null) session.setSessionActivity(open(now))
            }
        }
    }

    /** 点通知回到这本书；私密库锁着时那一页会先要密码 */
    private fun open(now: SpeechNow) = PendingIntent.getActivity(
        this, 2,
        Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ROUTE, Routes.novel(now.root, now.path)).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    /** 划掉任务时，没在念就退出 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (App.get().speech.now.value?.playing != true) App.get().speech.stop()
    }

    override fun onDestroy() {
        scope.cancel()
        session.release()
        App.get().speech.serviceGone()
        super.onDestroy()
    }

    private companion object {
        /** 放音乐的用的是 1001 */
        const val NOTIFICATION = 1101
        const val CHANNEL = "novel_speech"
    }
}

/** 给系统会话看的一层：整本书算一项，上一个、下一个是换段；等引擎时显示缓冲；私密库的不露名字 */
@OptIn(UnstableApi::class)
private class SpeechPlayer(private val app: App) : ForwardingSimpleBasePlayer(app.speech.player) {
    fun refresh() = invalidateState()

    override fun getState(): State {
        val s = super.getState()
        val now = app.speech.now.value
        val b = s.buildUpon().clearPositionDiscontinuity().setPlayerError(null)
            .setAvailableCommands(
                Player.Commands.Builder().addAll(
                    Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_AUDIO_ATTRIBUTES, Player.COMMAND_RELEASE,
                ).build(),
            )
            .setContentPositionMs(0).setContentBufferedPositionMs(PositionSupplier.ZERO).setTotalBufferedDurationMs(PositionSupplier.ZERO)
        if (now == null) return b.setPlaylist(emptyList<SimpleBasePlayer.MediaItemData>()).setCurrentMediaItemIndex(C.INDEX_UNSET).setPlaybackState(Player.STATE_IDLE).setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).build()
        val masked = app.privacy.blocks(now.root.key, PrivateAllow.MEDIA_INFO)
        val title = if (masked) tr(MR.strings.private_content) else now.title
        val info = MediaMetadata.Builder().setTitle(title).setDisplayTitle(title)
            .setArtist(if (masked) tr(MR.strings.app) else now.chapter.ifEmpty { tr(MR.strings.read_aloud) }).setIsPlayable(true).setIsBrowsable(false).build()
        val item = MediaItemData.Builder("speech").setMediaItem(MediaItem.Builder().setMediaId("speech").setMediaMetadata(info).build())
            .setMediaMetadata(info).setDurationUs(C.TIME_UNSET).setIsSeekable(false).build()
        return b.setPlaylist(listOf(item)).setCurrentMediaItemIndex(0)
            .setPlaybackState(if (now.waiting) Player.STATE_BUFFERING else Player.STATE_READY)
            .setPlayWhenReady(now.playing, s.playWhenReadyChangeReason).build()
    }

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()
    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> { if (playWhenReady) app.speech.play() else app.speech.pause(); return done() }
    override fun handleStop(): ListenableFuture<*> { app.speech.stop(); return done() }
    /** 播放器属于 App，会话退出时不能跟着释放 */
    override fun handleRelease(): ListenableFuture<*> = done()
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> app.speech.step(1)
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> app.speech.step(-1)
        }
        return done()
    }
}
