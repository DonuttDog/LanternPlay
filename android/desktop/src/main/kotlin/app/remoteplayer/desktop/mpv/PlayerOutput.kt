package app.remoteplayer.desktop.mpv

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 一个播放输出（画面或只有声音）。正式运行时是 [MpvPlayer]；测试里换成假的，用来检查
 * Playback 的队列切换、续播、出错跳过和进度保存，不需要 libmpv。
 */
interface PlayerOutput {
    val state: StateFlow<MpvState>
    val events: SharedFlow<MpvEvent>
    fun load(path: String, startMs: Long = 0, paused: Boolean = false)
    fun stop()
    fun setPaused(p: Boolean)
    fun togglePause()
    fun seekTo(ms: Long)
    fun seekBy(ms: Long)
    fun setVolume(v: Int)
    fun setSpeed(s: Double)
    fun setAudio(id: String)
    fun setSub(id: String)
    fun setSubDelay(ms: Long)
    fun addSub(path: String)
    fun setProp(name: String, value: String)
    fun getProp(name: String): String?
    fun destroy()
}
