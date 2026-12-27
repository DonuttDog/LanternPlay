package app.remoteplayer.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import app.remoteplayer.i18n.*
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * 包在播放器外面、只给系统会话（通知栏、锁屏、耳机、车机）用：
 * - 队列在 [Playback] 里，这里只露出当前这一个；上一个 / 下一个、播放、跳转都转给它。
 * - 电脑转码的流从中间开始计时，进度和时长换算成整个文件的。
 * - 开启「媒体信息显示歌词」时，标题换成当前歌词、歌手栏换成歌名。
 * - 私密库的内容（用户没放开时）不显示名字和封面。
 */
@OptIn(UnstableApi::class)
class SessionPlayer(private val playback: Playback) : ForwardingSimpleBasePlayer(playback.player) {
    var lyric: String? = null
        set(v) { if (field != v) { field = v; invalidateState() } }

    /** 要不要遮住。参数是库 ID */
    var isMasked: (String?) -> Boolean = { false }
    fun refresh() = invalidateState()

    override fun getState(): State {
        val s = super.getState()
        val b = s.buildUpon().setAvailableCommands(
            s.availableCommands.buildUpon()
                .removeAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_SET_REPEAT_MODE, Player.COMMAND_SET_SHUFFLE_MODE)
                .addAll(
                    Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                ).build(),
        )
        val cur = s.playlist.getOrNull(s.currentMediaItemIndex) ?: return b.build()
        val d = cur.buildUpon()
        if (playback.ui.value.transcoding) {
            val total = playback.duration
            d.setDurationUs(if (total > 0) total * 1000 else C.TIME_UNSET).setIsSeekable(true).setIsDynamic(false).setLiveConfiguration(null) // 不然系统当直播，通知栏没有进度
            b.setContentPositionMs { playback.position }
            val buffered = playback.position - playback.player.currentPosition + playback.player.contentBufferedPosition
            b.setContentBufferedPositionMs { maxOf(buffered, playback.position) }
        }
        val md = cur.mediaMetadata ?: cur.mediaItem.mediaMetadata
        val l = lyric
        if (isMasked(md.extras?.getString("root"))) {
            // 整个换掉：mediaId 是文件的相对路径、extras 里有库 ID，都会经系统会话（METADATA_KEY_MEDIA_ID 等）
            // 被有通知使用权的 App 读到；只留标题「私密内容」
            val masked = MediaMetadata.Builder().setTitle(tr(MR.strings.private_content)).setDisplayTitle(tr(MR.strings.private_content)).setArtist(tr(MR.strings.app))
                .setIsPlayable(true).setIsBrowsable(false).build()
            d.setMediaItem(MediaItem.Builder().setMediaId("private").setMediaMetadata(masked).build()).setMediaMetadata(masked)
        } else if (l != null) {
            d.setMediaMetadata(md.buildUpon().setTitle(l).setDisplayTitle(l).setArtist(md.title ?: md.displayTitle).build())
        }
        return b.setPlaylist(listOf(d.build())).setCurrentMediaItemIndex(0).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) playback.play() else playback.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> playback.next()
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> playback.previous()
            else -> playback.seekTo(if (positionMs == C.TIME_UNSET) 0 else positionMs)
        }
        return Futures.immediateVoidFuture()
    }
}
