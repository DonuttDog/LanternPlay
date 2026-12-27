package app.remoteplayer.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import app.remoteplayer.App
import app.remoteplayer.MainActivity
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 下载时让系统别把 App 停掉，并在通知栏显示进度。下载本身在 [Downloads] 里。
 *
 * Android 14 起用「用户发起的数据传输」作业（[DownloadJob]）：没有前台服务每天 6 小时的上限；
 * 断网、换网、等 Wi-Fi 时作业先结束，网络合适了系统会自己再拉起来接着下（App 被关掉了也一样）。
 * 这种作业只能在 App 显示在前台时安排；安排不了（在后台）或更早的系统用前台服务 [DownloadService]。
 */
object DownloadKeeper {
    private const val JOB_ID = 4202
    private const val EXTRA_UNMETERED = "unmetered"

    fun start(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 34 && scheduleJob(ctx)) return
        DownloadService.start(ctx)
    }

    @RequiresApi(34)
    private fun scheduleJob(ctx: Context): Boolean {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return false
        val d = App.get().downloads
        val unmetered = d.needsUnmetered()
        // 正在跑：不动（重新安排会把它停掉）。只是排着的（可能在等退避，最长几小时）：重新安排，网络要求也跟着更新；
        // 这只在 App 显示着时能成功，失败时原来排着的那个还在
        if (js.getPendingJob(JOB_ID) != null && js.getPendingJobReason(JOB_ID) == JobScheduler.PENDING_JOB_REASON_EXECUTING) return true
        val info = JobInfo.Builder(JOB_ID, ComponentName(ctx, DownloadJob::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(if (unmetered) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setEstimatedNetworkBytes(d.remainingBytes().takeIf { it > 0 } ?: JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), 0L)
            .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(PersistableBundle().apply { putBoolean(EXTRA_UNMETERED, unmetered) })
            .build()
        return runCatching { js.schedule(info) == JobScheduler.RESULT_SUCCESS }
            .onFailure { android.util.Log.w("RemotePlayer", "下载作业没能安排：${it.message}") }
            .getOrDefault(false)
    }

    // ---------- 通知 ----------

    const val CHANNEL = "downloads"
    const val NOTICE_ID = 4201
    const val ACTION_PAUSE = "app.remoteplayer.PAUSE_DOWNLOADS"

    fun channel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr(MR.strings.downloads), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
    }

    /** 通知要重新写一遍的时候：下载有变化，或者哪些库私密变了 */
    fun changes(app: App): Flow<DlStatus> = combine(app.downloads.status, app.privacy.state) { s, _ -> s }

    fun notification(ctx: Context, s: DlStatus): Notification {
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ROUTE, app.remoteplayer.Routes.DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pause = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, DownloadActions::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val pct = if (s.total > 0) (s.done * 100 / s.total).toInt().coerceIn(0, 100) else 0
        val title = s.waiting?.let { tr(MR.strings.downloads_paused, it.text) } ?: trn(MR.plurals.downloading_files, s.pending, s.pending)
        val text = buildList {
            if (s.total > 0) add("${Format.size(s.done)} / ${Format.size(s.total)}")
            if (s.speed > 0) add(tr(MR.strings.s, Format.size(s.speed)))
            // 私密库的文件不写名字；下到一半才设为私密的也一样，所以每次都现问
            s.file?.takeIf { s.waiting == null }?.let { add(if (App.of(ctx).privacy.isPrivate(it.root)) tr(MR.strings.private_content) else it.name) }
        }.filter { it.isNotEmpty() }.joinToString(" · ")
        return NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(text)
            .setProgress(100, pct, s.total <= 0)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .addAction(0, tr(MR.strings.pause_all), pause)
            .build()
    }
}

/** 通知上的「全部暂停」 */
class DownloadActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DownloadKeeper.ACTION_PAUSE) App.get().downloads.pauseAll()
    }
}

/** Android 14 起的下载作业：见 [DownloadKeeper]（只在 14 起安排） */
class DownloadJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartJob(params: JobParameters): Boolean {
        val d = App.get().downloads
        DownloadKeeper.channel(this)
        // 必须在 10 秒内给出通知
        if (Build.VERSION.SDK_INT >= 34) setNotification(params, DownloadKeeper.NOTICE_ID, DownloadKeeper.notification(this, d.status.value), JOB_END_NOTIFICATION_POLICY_REMOVE)
        d.kick(force = true)
        scope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            val progress = launch { DownloadKeeper.changes(App.get()).collect { nm?.notify(DownloadKeeper.NOTICE_ID, DownloadKeeper.notification(this@DownloadJob, it)) } }
            delay(1500) // 等这一轮开始
            while (true) {
                d.status.first { !it.running }
                delay(1500) // 两个文件之间的空档不算停
                if (!d.status.value.running) break
            }
            progress.cancel()
            // 还有没下完的（断网、等 Wi-Fi、连不上电脑）：让系统在网络合适时再拉起来
            jobFinished(params, d.retryLater())
        }
        return true
    }

    /** 系统停了这个作业（比如网络断了、不再满足要求）：返回 true 让系统之后再安排 */
    override fun onStopJob(params: JobParameters): Boolean {
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        return App.get().downloads.retryLater()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
