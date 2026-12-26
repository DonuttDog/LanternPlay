package app.remoteplayer.download

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.remoteplayer.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 下载时的前台服务（Android 13 及更早，或 14 起作业安排不了时）：只负责让系统别把 App 杀掉、在通知栏显示进度。
 * 下载本身在 [Downloads] 里。没活了（下完、暂停、等 Wi-Fi、连不上电脑）就自己停掉。见 [DownloadKeeper]。
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DownloadKeeper.channel(this)
        wake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RemotePlayer:download")?.apply {
            setReferenceCounted(false)
            acquire(6 * 3600 * 1000L)
        }
    }

    @Volatile private var lastStart = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val d = App.get().downloads
        ServiceCompat.startForeground(this, DownloadKeeper.NOTICE_ID, DownloadKeeper.notification(this, d.status.value), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        scope.launch {
            DownloadKeeper.changes(App.get()).collectLatest { s ->
                if (!s.running) {
                    kotlinx.coroutines.delay(1500) // 两个文件之间的空档不要停
                    if (!d.status.value.running) { stop(); return@collectLatest }
                }
                getSystemService(NotificationManager::class.java)?.notify(DownloadKeeper.NOTICE_ID, DownloadKeeper.notification(this@DownloadService, d.status.value))
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Android 15 起 dataSync 前台服务每天最多 6 小时（一般走不到这里：14 起用的是作业）。
     * 到时只停掉服务；没下完的留在队里，打开 App 时会安排作业接着下。
     */
    override fun onTimeout(startId: Int, fgsType: Int) = stop()

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart) // 期间又被拉起过的话不停
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { wake?.release() }
        super.onDestroy()
    }

    companion object {
        /** 有活要干时拉起服务；App 在后台、系统不让启动时就不管（下载照样在跑，只是没有保活） */
        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java)) }
                .onFailure { android.util.Log.w("RemotePlayer", "下载服务没能启动：${it.message}") }
        }
    }
}
