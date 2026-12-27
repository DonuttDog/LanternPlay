package app.remoteplayer

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.Toast
import app.remoteplayer.i18n.*
import app.remoteplayer.ui.settings.clearAllHistory
import app.remoteplayer.ui.settings.clearAllText

/**
 * 桌面快捷方式「清除播放记录」：只弹一个确认框，清完提示一下就结束。
 * 这个入口别的 App 也能打开，所以一定要用户自己点「清除」。
 */
class ClearHistoryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr(MR.strings.clear_history))
            .setMessage(clearAllText(inSettings = false))
            .setPositiveButton(tr(MR.strings.clear)) { _, _ ->
                clearAllHistory()
                Toast.makeText(this, tr(MR.strings.history_cleared), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(tr(MR.strings.cancel), null)
            .setOnDismissListener { finish() }
            .show()
    }
}
