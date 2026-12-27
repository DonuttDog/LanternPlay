package app.remoteplayer.ui.video

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import app.remoteplayer.R
import app.remoteplayer.i18n.*

/**
 * 系统允许的小窗比例在 2.39:1 到 1:2.39 之间，超出会抛异常；不知道画面大小时用 16:9。
 * 返回（宽, 高），纯函数便于测试。[pixelRatio] 是像素宽高比（变形视频不是 1）。
 */
fun pipAspect(width: Int, height: Int, pixelRatio: Float = 1f): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 16 to 9
    val w = kotlin.math.round(width * (if (pixelRatio > 0f) pixelRatio else 1f)).toInt().coerceAtLeast(1)
    val r = w.toDouble() / height
    return when {
        r > 2.39 -> 239 to 100
        r < 1 / 2.39 -> 100 to 239
        else -> w to height
    }
}

/**
 * 画面在播放器里实际占的区域（按 [aspect] 居中适应 [left]~[bottom] 这块地方），给系统做变小窗的动画用。
 * 返回 left, top, right, bottom；纯函数便于测试。
 */
fun pipSourceRect(left: Int, top: Int, right: Int, bottom: Int, aspect: Pair<Int, Int>): IntArray {
    val w = right - left
    val h = bottom - top
    if (w <= 0 || h <= 0) return intArrayOf(left, top, right, bottom)
    val a = aspect.first.toDouble() / aspect.second
    return if (w.toDouble() / h > a) {
        val vw = (h * a).toInt(); val x = left + (w - vw) / 2
        intArrayOf(x, top, x + vw, bottom)
    } else {
        val vh = (w / a).toInt(); val y = top + (h - vh) / 2
        intArrayOf(left, y, right, y + vh)
    }
}

/**
 * 视频的画中画小窗：小窗参数、小窗里的三个按钮（后退、播放 / 暂停、前进）、是否正在小窗里。
 * 小窗里只显示画面；关掉小窗时由 MainActivity 暂停播放。
 */
object Pip {
    private const val ACTION = "app.remoteplayer.PIP_ACTION"
    private const val EXTRA = "what"
    private const val BACK = 1
    private const val TOGGLE = 2
    private const val FORWARD = 3

    fun supported(ctx: Context) = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /**
     * Android 12 以下没有「自动进入小窗」：按 Home 时 MainActivity.onUserLeaveHint 调这个。
     * 由视频播放页在开了「离开时变成小窗」时设置，离开播放页时清掉。
     */
    var onLeave: (() -> Unit)? = null

    /** 现在由哪个播放页管着小窗参数（离开时只清自己设的） */
    var owner: Any? = null

    /** [view] 是播放器在窗口里的位置（left, top, right, bottom），知道时系统变小窗的动画从画面所在处缩过去 */
    fun params(ctx: Context, width: Int, height: Int, pixelRatio: Float, playing: Boolean, seekSec: Int, autoEnter: Boolean, view: IntArray? = null): PictureInPictureParams {
        val aspect = pipAspect(width, height, pixelRatio)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(aspect.first, aspect.second))
            .setActions(
                listOf(
                    action(ctx, BACK, R.drawable.ic_pip_rewind, trn(MR.plurals.back_seconds, seekSec, seekSec)),
                    if (playing) action(ctx, TOGGLE, R.drawable.ic_pip_pause, tr(MR.strings.pause)) else action(ctx, TOGGLE, R.drawable.ic_pip_play, tr(MR.strings.play)),
                    action(ctx, FORWARD, R.drawable.ic_pip_forward, trn(MR.plurals.forward_seconds, seekSec, seekSec)),
                ),
            )
        if (view != null) pipSourceRect(view[0], view[1], view[2], view[3], aspect).let { builder.setSourceRectHint(android.graphics.Rect(it[0], it[1], it[2], it[3])) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(false) // 视频画面：系统建议关掉，免得缩放时画面交叉淡入淡出
        }
        return builder.build()
    }

    /** 离开播放页后不能再自动进小窗（Android 12 起参数挂在窗口上，不清掉在别的页面按 Home 也会变小窗） */
    fun disableAuto(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supported(activity)) {
            runCatching { activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }
        }
    }

    fun enter(activity: Activity, params: PictureInPictureParams): Boolean =
        runCatching { activity.enterPictureInPictureMode(params) }
            .onFailure { android.util.Log.w("RemotePlayer", "进入小窗失败", it) }.getOrDefault(false) // 不翻：日志

    private fun action(ctx: Context, what: Int, icon: Int, title: String): RemoteAction {
        val pi = PendingIntent.getBroadcast(
            ctx, what, Intent(ACTION).setPackage(ctx.packageName).putExtra(EXTRA, what),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return RemoteAction(Icon.createWithResource(ctx, icon), title, title, pi)
    }

    /** 接收小窗里的按钮。只在视频播放页里注册 */
    @Composable
    fun Actions(onBack: () -> Unit, onToggle: () -> Unit, onForward: () -> Unit) {
        val ctx = LocalContext.current
        val back by rememberUpdatedState(onBack)
        val toggle by rememberUpdatedState(onToggle)
        val forward by rememberUpdatedState(onForward)
        DisposableEffect(ctx) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.getIntExtra(EXTRA, 0)) {
                        BACK -> back()
                        TOGGLE -> toggle()
                        FORWARD -> forward()
                    }
                }
            }
            ContextCompat.registerReceiver(ctx, r, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { runCatching { ctx.unregisterReceiver(r) } }
        }
    }
}

/** 这个界面现在是不是在画中画小窗里 */
@Composable
fun rememberInPip(): Boolean {
    val activity = LocalActivity.current as? ComponentActivity ?: return false
    var inPip by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val l = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(l)
        inPip = activity.isInPictureInPictureMode
        onDispose { activity.removeOnPictureInPictureModeChangedListener(l) }
    }
    return inPip
}
