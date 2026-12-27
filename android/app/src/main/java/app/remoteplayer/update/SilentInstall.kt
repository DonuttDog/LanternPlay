package app.remoteplayer.update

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
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import app.remoteplayer.i18n.*
import app.remoteplayer.util.BuildConfigInfo
import app.remoteplayer.MainActivity
import app.remoteplayer.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** 安装包下好以后怎么办（纯函数，便于测试） */
object InstallRules {
    enum class Next {
        /** 直接换上新版，不经过系统安装界面 */
        NOW,
        /** 正在放、正在念或正在下载：先不打断，等用户离开并停下来再换 */
        WAIT,
        /** 交给系统安装界面 */
        SYSTEM,
    }

    fun next(silent: Boolean, busy: Boolean, forced: Boolean = false): Next = when {
        !silent -> Next.SYSTEM
        busy && !forced -> Next.WAIT
        else -> Next.NOW
    }

    /** 新版第一次启动时要不要自己打开：是这次更新要求的，并且刚发生不久 */
    fun shouldReopen(wanted: String, at: Long, installed: String, now: Long): Boolean =
        wanted.isNotEmpty() && wanted == installed.substringBefore('-') && now - at in 0..REOPEN_WITHIN_MS

    private const val REOPEN_WITHIN_MS = 10 * 60_000L
}

/**
 * Android 12 起，App 更新自己可以不弹系统的确认（USER_ACTION_NOT_REQUIRED）。系统可能不答应
 * （各家改过的系统、应用安装保护等）：这时 [commit] 返回原因，由 [Updater] 退回系统安装界面。
 */
object SilentInstall {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private const val TIMEOUT_MS = 120_000L
    @Volatile private var session = -1
    @Volatile private var result: CompletableDeferred<String>? = null

    /** 换上 [file]。成功时系统会结束这个进程，不会返回；返回的都是没成的原因，旧版原样还在 */
    @RequiresApi(Build.VERSION_CODES.S)
    suspend fun commit(ctx: Context, file: File): String {
        val installer = ctx.packageManager.packageInstaller
        val done = CompletableDeferred<String>()
        try {
            withContext(Dispatchers.IO) {
                installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } } // 上次半途留下的
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(ctx.packageName)
                    setSize(file.length())
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                session = id
                result = done
                installer.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out) }
                        s.fsync(out)
                    }
                    // 系统要往这个 intent 里填结果，所以必须可变；写明了接收的类，别的 App 收不到
                    val back = PendingIntent.getBroadcast(
                        ctx, id, Intent(ctx, InstallResult::class.java),
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    s.commit(back.intentSender)
                }
            }
            return withTimeoutOrNull(TIMEOUT_MS) { done.await() } ?: "系统一直没有答复" // 不翻：只写日志
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return e.message ?: e.javaClass.simpleName
        } finally {
            result = null
            if (session >= 0) runCatching { installer.abandonSession(session) }
            session = -1
        }
    }

    internal fun onResult(id: Int, status: Int, message: String?) {
        if (status == PackageInstaller.STATUS_SUCCESS || id != session) return
        result?.complete(if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) "系统要求用户确认" else "$status ${message.orEmpty()}") // 不翻：只写日志
    }

    // ---------- 换好以后重新打开 ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)

    /** 记下「换成 [version] 后要重新打开」。马上就会被结束进程，所以当场写进磁盘 */
    fun wantReopen(ctx: Context, version: String) {
        prefs(ctx).edit().putString("reopen", version).putLong("at", System.currentTimeMillis()).commit()
    }

    fun forgetReopen(ctx: Context) { prefs(ctx).edit().clear().commit() }

    internal fun takeReopen(ctx: Context): Boolean {
        val p = prefs(ctx)
        val yes = InstallRules.shouldReopen(p.getString("reopen", "").orEmpty(), p.getLong("at", 0), BuildConfigInfo.versionName(ctx), System.currentTimeMillis())
        forgetReopen(ctx)
        return yes
    }

    /** 系统只让有「显示在其他应用上层」权限（桌面歌词用的）的 App 从后台打开自己；没有的话留一条通知，点了打开 */
    fun canReopen(ctx: Context): Boolean = android.provider.Settings.canDrawOverlays(ctx)

    private const val CHANNEL = "updates"
    private const val NOTICE_ID = 4204

    internal fun notifyUpdated(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, tr(MR.strings.updates), NotificationManager.IMPORTANCE_DEFAULT).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(ctx, NOTICE_ID, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(
            NOTICE_ID,
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(tr(MR.strings.updated_to, BuildConfigInfo.versionName(ctx))).setContentText(tr(MR.strings.tap_to_open_app))
                .setSilent(true).setAutoCancel(true).setContentIntent(open).build(),
        )
    }

    fun clearNotice(ctx: Context) { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTICE_ID) }

    // ---------- 等用户离开 ----------

    private const val JOB_ID = 4203
    private const val AWAY_MS = 5 * 60_000L

    /** 离开几分钟后再换：只是切出去回个消息的话，回来还在原来那页。用系统的作业，App 在后台被冻结了也会按时叫醒 */
    fun scheduleAway(ctx: Context) {
        val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, UpdateJob::class.java)).setMinimumLatency(AWAY_MS).build()
        runCatching { ctx.getSystemService(JobScheduler::class.java)?.schedule(job) }
    }

    fun cancelAway(ctx: Context) { ctx.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID) }
}

/** 系统对 [SilentInstall.commit] 的答复 */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = SilentInstall.onResult(
        intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
        intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
        intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
    )
}

/** 新版装好后系统发来的第一条广播：清掉用过的安装包；是用户在 App 里点的更新就重新打开 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        File(context.cacheDir, "updates").deleteRecursively()
        if (!SilentInstall.takeReopen(context)) return
        if (SilentInstall.canReopen(context)) runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        // 有的系统会悄悄拦下，不报错：过一会儿还没显示出来就留通知
        val wait = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            if (!Updater.inForeground()) SilentInstall.notifyUpdated(context)
            wait.finish()
        }, 3_000)
    }
}

/** 用户离开几分钟了：换上等着的新版，见 [SilentInstall.scheduleAway] */
class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean = Updater.installAway(this) { jobFinished(params, false) }
    override fun onStopJob(params: JobParameters): Boolean = false
}
