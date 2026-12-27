package app.remoteplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import app.remoteplayer.i18n.*

/**
 * 「打开方式」入口：别的 App（文件管理器、聊天软件）打开视频、音乐或图片时选留灯。
 * 只做转交：交给主界面打开，读取授权一起转过去。
 */
class ExternalPlayActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.data?.let { uri ->
            val open = Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_EXTERNAL, true)
                .setDataAndType(uri, intent.type ?: runCatching { contentResolver.getType(uri) }.getOrNull())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // 发过来的 App 没给读取权限时，转交授权会抛 SecurityException：提示一下，不要闪退
            runCatching { startActivity(open) }.onFailure {
                Toast.makeText(this, tr(MR.strings.app_wasnt_given_permission_to_read_this), Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}
