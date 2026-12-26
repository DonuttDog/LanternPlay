package app.remoteplayer.ui.video

import android.app.Activity
import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.dp
import app.remoteplayer.playback.Playback
import app.remoteplayer.util.SpeedGesture
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

// 视频页的手势：长按倍速（上下滑调档、滑到底锁定）、单击显示控制栏、双击中间暂停、双击两侧快退 / 快进、放大时双击还原、
// 双指缩放平移、横滑拖进度、左半屏竖滑亮度、右半屏竖滑音量。
// 怎么算的（拖多远对应多少秒、缩放能平移多远）在 GestureMath 里，有单元测试。

/** 手势要读写的状态和要做的事，由 VideoScreen 提供 */
internal class VideoGestureEnv(
    val playback: Playback,
    val speed: SpeedGesture,
    val view: View,
    val activity: Activity,
    val audio: AudioManager,
    val maxVol: Int,
    val zoom: MutableFloatState,
    val pan: MutableState<Offset>,
    val feedback: MutableState<Feedback?>,
    val lockedSpeed: MutableFloatState,
    /** 锁屏或字幕面板开着：手势不起作用 */
    val blocked: () -> Boolean,
    val onBlockedTap: () -> Unit,
    /** 开始长按倍速（第一次用时显示提示） */
    val onSpeedStart: () -> Unit,
    /** 双击两侧时一次跳多少毫秒（和控制栏的快退、快进按钮一样） */
    val skipStepMs: () -> Long,
    /** 双击中间（没放大时）：暂停 / 继续 */
    val onDoubleTap: () -> Unit,
    /** 单击：显示 / 隐藏控制栏 */
    val onTap: () -> Unit,
    /** 横滑跳完：从哪跳到哪（毫秒），给「回到原处」 */
    val onSought: (from: Long, to: Long) -> Unit,
)

/** 手势里的计算，不碰界面，便于测试 */
internal object GestureMath {
    /** 横滑整屏对应的时长：约 2 分钟，长视频按比例放大（最多 10 分钟、最少 1.5 分钟） */
    fun seekSpanMs(durMs: Long): Long = if (durMs > 0) maxOf(90_000L, minOf(durMs / 4, 600_000L)) else 120_000L

    /** 从 [startMs] 横滑 [dx] 像素（屏宽 [width]）后的目标位置 */
    fun seekTarget(startMs: Long, dx: Float, width: Float, durMs: Long): Long =
        (startMs + (dx / width * seekSpanMs(durMs)).toLong()).coerceIn(0, if (durMs > 0) durMs else Long.MAX_VALUE)

    /** 双击在哪一块：-1 左边三分之一（快退），1 右边三分之一（快进），0 中间 */
    fun side(x: Float, width: Float): Int = when { x < width / 3 -> -1; x > width * 2 / 3 -> 1; else -> 0 }

    /** 双击一侧以后，隔不到这么久再点一下，就再跳一次 */
    const val SKIP_AGAIN_MS = 600L

    /** 从左右边缘往里滑是系统的返回，不是拖进度：[x] 离边不到 [edge] 就不管 */
    fun fromEdge(x: Float, width: Float, edge: Float): Boolean = x < edge || x > width - edge

    /** 竖滑调亮度 / 音量：往上滑变大，滑过屏高的八成从 0 到满 */
    fun level(start: Float, dy: Float, height: Float, min: Float): Float = (start - dy / (height * 0.8f)).coerceIn(min, 1f)

    /** 放大 [zoom] 倍时画面能平移的最大距离（不露出黑边） */
    fun panLimit(zoom: Float, size: Float): Float = (zoom - 1) * size / 2

    /** 缩放倍数限制在 1–4 倍；松手时接近 1 倍就还原 */
    fun clampZoom(z: Float): Float = z.coerceIn(1f, 4f)
    fun snapBack(z: Float): Boolean = z < 1.05f
}

/** 等手指都抬起；中途被系统收走（返回手势、下拉通知栏）的返回 false */
private suspend fun AwaitPointerEventScope.liftedCleanly(): Boolean {
    while (true) {
        val ev = awaitPointerEvent()
        if (ev.changes.none { it.pressed }) return ev.changes.none { it.isConsumed }
    }
}

/** 刚双击一侧跳过：[item] 是哪个视频，[until] 之前再点两侧就接着跳 */
private class Skipping(val item: Long, val totalMs: Long, val until: Long)

/** 往 [side] 那边跳一次，返回之后接着点要用的记录。换了方向重新数 */
private fun skip(env: VideoGestureEnv, side: Int, was: Skipping?, upAt: Long): Skipping? {
    val s = env.playback
    val item = s.current ?: return null
    val by = side * env.skipStepMs()
    val start = s.position + by <= 0
    s.seekBy(by)
    val total = by + (was?.totalMs?.takeIf { it * side > 0 } ?: 0L)
    env.feedback.value = Feedback.Skip(total, start)
    return Skipping(item.uid, total, upAt + GestureMath.SKIP_AGAIN_MS)
}

/** 手势层：放在画面上面、控制栏下面 */
internal suspend fun PointerInputScope.videoGestures(env: VideoGestureEnv) {
    val longPress = viewConfiguration.longPressTimeoutMillis
    val slop = viewConfiguration.touchSlop
    val edge = 32.dp.toPx()
    val s = env.playback
    var skipping: Skipping? = null
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (env.blocked()) {
            // 锁定时只显示解锁按钮；字幕面板打开时点空白处关闭它
            while (awaitPointerEvent().changes.any { it.pressed }) { }
            env.onBlockedTap()
            return@awaitEachGesture
        }
        var delta = Offset.Zero
        // 0 = 抬起（点击），1 = 移动，2 = 第二根手指（缩放），null = 长按
        val r: Int? = withTimeoutOrNull(longPress) {
            while (true) {
                val ev = awaitPointerEvent()
                if (ev.changes.count { it.pressed } >= 2) return@withTimeoutOrNull 2
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull 0
                if (!ch.pressed) return@withTimeoutOrNull if (ch.isConsumed) 3 else 0
                delta = ch.position - down.position
                if (delta.getDistance() > slop) return@withTimeoutOrNull 1
            }
            @Suppress("UNREACHABLE_CODE") 0
        }
        when (r) {
            3 -> {} // 被系统收走了（返回手势、下拉通知栏），不算点击
            null -> {
                // 长按：倍速
                val st = env.speed.begin()
                s.setSpeed(st.speed)
                env.onSpeedStart()
                env.feedback.value = Feedback.Speed(st)
                env.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    ch.consume()
                    val d = ch.position - down.position
                    val ns = env.speed.move(d.x, d.y)
                    if (ns.changed) {
                        s.setSpeed(ns.speed)
                        env.view.performHapticFeedback(if (ns.lockArmed) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
                    }
                    env.feedback.value = Feedback.Speed(ns)
                }
                val final = env.speed.end()
                s.setSpeed(final)
                env.lockedSpeed.floatValue = if (env.speed.locked) final else 1f
                if (env.speed.locked) env.view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                env.feedback.value = null
            }
            0 -> {
                val w = size.width.toFloat()
                // 刚双击一侧跳过：接着点一下就再跳一次。跳到结尾换了下一个视频就不算，免得把下一个也跳过去
                val again = skipping?.takeIf { down.uptimeMillis <= it.until && it.item == s.current?.uid && env.zoom.floatValue <= 1f }
                val more = GestureMath.side(down.position.x, w)
                if (again != null && more != 0) { skipping = skip(env, more, again, currentEvent.changes.first().uptimeMillis); return@awaitEachGesture }
                // 点击：等待看是否双击
                val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown(requireUnconsumed = false) }
                if (second != null) {
                    val lifted = liftedCleanly()
                    // 两下要点在同一侧：一左一右的不知道想往哪边跳
                    val side = GestureMath.side(second.position.x, w).takeIf { it == more }
                    when {
                        !lifted -> {}
                        env.zoom.floatValue > 1f -> { env.zoom.floatValue = 1f; env.pan.value = Offset.Zero }
                        side == 0 -> env.onDoubleTap()
                        side != null -> skipping = skip(env, side, null, currentEvent.changes.first().uptimeMillis)
                    }
                } else env.onTap()
            }
            2 -> {
                // 双指缩放 + 平移，平移不超出画面边缘
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                while (true) {
                    val ev = awaitPointerEvent()
                    if (ev.changes.none { it.pressed }) break
                    val nz = GestureMath.clampZoom(env.zoom.floatValue * ev.calculateZoom())
                    val p = ev.calculatePan()
                    val mx = GestureMath.panLimit(nz, w)
                    val my = GestureMath.panLimit(nz, h)
                    val pan = env.pan.value
                    env.pan.value = Offset((pan.x + p.x).coerceIn(-mx, mx), (pan.y + p.y).coerceIn(-my, my))
                    env.zoom.floatValue = nz
                    ev.changes.forEach { it.consume() }
                }
                if (GestureMath.snapBack(env.zoom.floatValue)) { env.zoom.floatValue = 1f; env.pan.value = Offset.Zero }
            }
            else -> {
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                if (abs(delta.x) > abs(delta.y) && GestureMath.fromEdge(down.position.x, w, edge)) {
                    while (awaitPointerEvent().changes.any { it.pressed }) { }
                } else if (abs(delta.x) > abs(delta.y)) {
                    // 横滑：拖动进度
                    val dur = s.duration
                    val start = s.position
                    var target = start
                    var cancelled = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { cancelled = ch.isConsumed; break }
                        ch.consume()
                        target = GestureMath.seekTarget(start, (ch.position - down.position).x, w, dur)
                        env.feedback.value = Feedback.Seek(target, target - start, dur)
                    }
                    if (!cancelled) { s.seekTo(target); env.onSought(start, target) }
                    env.feedback.value = null
                } else {
                    // 竖滑：左半屏亮度，右半屏音量
                    val brightness = down.position.x < w / 2
                    val win = env.activity.window
                    val startB = win.attributes.screenBrightness.let { if (it < 0) currentBrightness(env.activity) else it }
                    val startV = env.audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / env.maxVol
                    val before = win.attributes.screenBrightness
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) {
                            // 手势被系统收走（下拉通知栏）：调到一半的还原
                            if (ch.isConsumed) {
                                if (brightness) win.attributes = win.attributes.apply { screenBrightness = before }
                                else env.audio.setStreamVolume(AudioManager.STREAM_MUSIC, (startV * env.maxVol).roundToInt(), 0)
                            }
                            break
                        }
                        ch.consume()
                        val dy = (ch.position - down.position).y
                        if (brightness) {
                            val v = GestureMath.level(startB, dy, h, 0.01f)
                            win.attributes = win.attributes.apply { screenBrightness = v }
                            env.feedback.value = Feedback.Level(true, v)
                        } else {
                            val v = GestureMath.level(startV, dy, h, 0f)
                            env.audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * env.maxVol).toInt(), 0)
                            env.feedback.value = Feedback.Level(false, v)
                        }
                    }
                    env.feedback.value = null
                }
            }
        }
    }
}
