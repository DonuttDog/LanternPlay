package app.remoteplayer.util

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 全局轻提示：任何地方调用 [AppMessages.show]，同时只有一条，新的顶掉旧的。
 * 平时显示在主界面底部，看视频时显示在画面上，开着队列面板时显示在面板里（面板盖住了底部，点不到「撤销」）。
 */
object AppMessages {
    var current by mutableStateOf<Notice?>(null)
        private set
    /** 正在全屏看视频：提示由视频页自己显示，底部的会压住进度条 */
    var immersive by mutableStateOf(false)
    /** 歌曲播放页：底部是播放按钮，提示改到顶部 */
    var onTop by mutableStateOf(false)

    fun show(text: String) = show(Notice(text))
    fun show(n: Notice) {
        current = n
        // 带按钮的不管界面在不在都按时收起：「撤销」只在这几秒里有效，划掉 App 再打开、切换深色模式都不能让它多留
        if (n.action != null) main.postDelayed({ dismiss(n) }, Notice.ACTION_MS)
    }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    /** 收起 [n]；已经换成别的提示了就不动 */
    fun dismiss(n: Notice) { if (current === n) current = null }
    /** 点了提示上的按钮。收起时会淡出一会儿，那时还点得到：同一条只做一次 */
    fun act(n: Notice) { if (current !== n) return; dismiss(n); n.onAction() }
}
