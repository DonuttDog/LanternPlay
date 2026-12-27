package app.remoteplayer.util

import app.remoteplayer.text.*

/** 屏幕上弹一下的提示。[action] 不为空时带一个按钮（「撤销」「回到刚才」），多留几秒，点了执行 [onAction]。手机和电脑共用 */
class Notice(val text: String, val action: String? = null, val onAction: () -> Unit = {}) {
    companion object {
        /** 带按钮的显示多久：要留出看清楚再点的时间 */
        const val ACTION_MS = 6000L
        fun undo(text: String, onUndo: () -> Unit) = Notice(text, say(Say.UNDO), onUndo)
    }
}
