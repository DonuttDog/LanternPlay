package app.remoteplayer.desktop.ui.video

import androidx.compose.ui.input.key.Key
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format
import app.remoteplayer.util.Notice
import app.remoteplayer.util.SpeedGesture
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 看画面时的操作：快捷键和鼠标手势，以及画面上的提示。真正的播放在 [app.remoteplayer.desktop.playback.Playback] 里。 */
class PictureControl(private val app: AppState) {
    private val scope = app.scope
    private val pb get() = app.playback
    private val st get() = pb.state.value

    /** 屏幕中央的短暂提示（快捷键反馈：音量、快进、字幕延迟…），null 表示不显示 */
    private val _osd = MutableStateFlow<Notice?>(null)
    val osd: StateFlow<Notice?> = _osd.asStateFlow()
    private var osdJob: Job? = null
    fun flash(text: String) = flash(Notice(text))
    fun flash(n: Notice) {
        _osd.value = n
        osdJob?.cancel()
        osdJob = scope.launch { delay(if (n.action == null) 1200 else Notice.ACTION_MS); _osd.value = null }
    }

    // ---------- 字幕 ----------
    /** 点了提示上的按钮 */
    fun act(n: Notice) { if (_osd.value !== n) return; osdJob?.cancel(); _osd.value = null; n.onAction() }
    fun addSub(f: java.io.File) { pb.addSub(f.absolutePath); flash(tr(MR.strings.subtitles_loaded, f.name)) }

    fun chooseSub() {
        val dir = pb.currentFile?.parent
        val d = java.awt.FileDialog(null as java.awt.Frame?, tr(MR.strings.choose_a_subtitle_file), java.awt.FileDialog.LOAD).apply { directory = dir; file = "*.srt;*.ass;*.ssa;*.vtt;*.sub;*.sup"; isVisible = true }
        d.files.forEach(::addSub)
    }

    fun subScaleBy(x: Float) {
        app.store.update { it.copy(subScale = (it.subScale + x).coerceIn(0.5f, 3f)) }
        pb.applySubStyle(); flash(tr(MR.strings.subtitle_size, (app.store.data.value.subScale * 100).roundToInt()))
    }

    fun subPosBy(x: Int) {
        app.store.update { it.copy(subPos = (it.subPos + x).coerceIn(50, 100)) }
        pb.applySubStyle(); flash(tr(MR.strings.subtitle_position, app.store.data.value.subPos))
    }

    // ---------- 控制（界面与快捷键共用） ----------
    fun seekBy(ms: Long) {
        pb.seekBy(ms)
        val to = (st.posMs + ms).coerceIn(0, st.durMs.coerceAtLeast(0))
        val n = (kotlin.math.abs(ms) / 1000).toInt()
        flash((if (ms > 0) trn(MR.plurals.forward_seconds_2, n, n) else trn(MR.plurals.back_seconds, n, n)) + "   ${Format.time(to)} / ${Format.time(st.durMs)}")
    }
    fun volumeBy(d: Int) { pb.setVolume(app.store.data.value.volume + d); showVolume() }
    fun toggleMute() { pb.toggleMute(); showVolume() }
    private fun showVolume() = app.store.data.value.volume.let { flash(if (it == 0) tr(MR.strings.mute) else tr(MR.strings.volume_2, it)) }
    fun setSpeed(s: Double) { gesture.reset(); pb.setSpeed(s); flash(tr(MR.strings.speed_2, SpeedGesture.label(s.toFloat()))) }
    fun subDelayBy(ms: Long) {
        val d = st.subDelayMs + ms
        pb.setSubDelay(d)
        flash(tr(MR.strings.subtitle_delay_s, delayText(d)))
    }
    fun resetSubDelay() { pb.setSubDelay(0); flash(tr(MR.strings.subtitle_delay_reset)) }

    // ---------- 按住倍速 ----------
    // 键盘 →：点一下快进 5 秒；按住超过 0.35 秒变 2× 播放，松开恢复。←：只在按下时后退一次，按住不连跳。
    // 鼠标：在画面上按住 0.55 秒进入 2×，按住左右拖动换档（1.5×…10×），向上拖再松手锁定，与手机一致。

    /** 倍速提示（null 表示没有在按住倍速） */
    private val _boost = MutableStateFlow<String?>(null)
    val boost: StateFlow<String?> = _boost.asStateFlow()
    private val gesture = SpeedGesture(stepPx = 70f, lockPx = 90f)
    private var holdJob: Job? = null
    private var keyHeld: Key? = null
    private var keyBoosting = false
    private var speedBeforeBoost = 1.0
    private var hintsLeft = 2

    private fun startBoost(speed: Float, hint: String) {
        if (_boost.value == null) speedBeforeBoost = st.speed
        pb.setSpeed(speed.toDouble())
        if (st.paused) pb.resume()
        _boost.value = if (hint.isEmpty()) "▶▶ ${SpeedGesture.label(speed)}" else "▶▶ ${SpeedGesture.label(speed)}  ·  $hint"
    }

    private fun endBoost(speed: Double = speedBeforeBoost) {
        pb.setSpeed(speed)
        _boost.value = null
    }

    /** 返回 true 表示按键已处理 */
    fun keyDown(key: Key): Boolean {
        if (keyHeld == key) return true // 系统的按键连发：按住期间忽略
        keyHeld = key
        when (key) {
            Key.DirectionRight -> {
                holdJob?.cancel()
                holdJob = scope.launch {
                    delay(350)
                    keyBoosting = true
                    startBoost(2f, "")
                }
            }
            Key.DirectionLeft -> seekBy(-5_000)
            else -> return false
        }
        return true
    }

    fun keyUp(key: Key): Boolean {
        if (keyHeld == key) keyHeld = null
        if (key != Key.DirectionRight) return key == Key.DirectionLeft
        holdJob?.cancel()
        if (keyBoosting) { keyBoosting = false; endBoost() } else seekBy(5_000)
        return true
    }

    /** 窗口失去焦点、离开画面：收不到松开的消息了，当作已经松开 */
    fun releaseHold() {
        holdJob?.cancel()
        keyHeld = null
        if (gesture.active) gesture.end()
        keyBoosting = false
        if (_boost.value != null) endBoost()
    }

    /** 鼠标在画面上按下；返回的 Job 触发后进入倍速 */
    fun mouseDown() {
        holdJob?.cancel()
        holdJob = scope.launch {
            delay(550)
            val st = gesture.begin()
            // 操作提示只在前几次显示，之后只显示倍速，少挡画面
            startBoost(st.speed, if (hintsLeft-- > 0) tr(MR.strings.drag_sideways_to_change_drag_up_to_lock) else "")
        }
    }

    fun mouseDrag(dx: Float, dy: Float) {
        if (!gesture.active) return
        val st = gesture.move(dx, dy)
        if (st.changed) startBoost(st.speed, if (st.lockArmed) tr(MR.strings.release_to_keep_this_speed_2) else "")
    }

    /** 鼠标松开；返回 true 表示这次是按住倍速（不要再当作单击处理） */
    fun mouseUp(): Boolean {
        holdJob?.cancel()
        if (!gesture.active) return false
        val keep = gesture.end().toDouble()
        endBoost(if (gesture.locked) keep else speedBeforeBoost)
        if (gesture.locked) app.toast(tr(MR.strings.playing_at_from_now_on_change_it_in_the, SpeedGesture.label(keep.toFloat())))
        return true
    }
}

/** 字幕延迟的秒数，带正负号；没有延迟就写 0.0 */
internal fun delayText(ms: Long): String = if (ms == 0L) "0.0" else "%+.1f".format(ms / 1000.0)
