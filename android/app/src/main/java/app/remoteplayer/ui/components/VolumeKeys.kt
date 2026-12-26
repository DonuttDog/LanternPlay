package app.remoteplayer.ui.components

/**
 * 看图时用音量键翻页：看图页在、且开了「音量键翻页」时设置 [handler]，MainActivity 先把音量键交给它（不再调音量）。
 * [handler] 的参数：next = true 下一页（音量 -）、false 上一页（音量 +）；held = 按住不放时的连续翻页。
 */
object VolumeKeys {
    @Volatile var handler: ((next: Boolean, held: Boolean) -> Unit)? = null

    /** 按住时每页至少停多久：系统每秒发约 20 次重复按键，全翻就看不清了 */
    const val HOLD_INTERVAL_MS = 250L

    /** 这次按键要不要翻：单按总是翻；按住时离上次翻页够久才翻 */
    fun shouldTurn(held: Boolean, sinceLastMs: Long) = !held || sinceLastMs >= HOLD_INTERVAL_MS
}
