package app.remoteplayer.lyrics

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.remoteplayer.MainActivity
import app.remoteplayer.R
import app.remoteplayer.i18n.*

/**
 * 状态栏歌词：Android 16 的“实时动态”（Live Updates）通知。
 * 系统允许推广时，当前歌词会显示在状态栏胶囊里（vivo OriginOS 6 为原子岛）。
 * 系统不推广时它就是一条普通的静音常驻通知，下拉通知栏也能看到当前歌词。
 */
class StatusBarLyrics(private val app: Context) {
    private val nm = NotificationManagerCompat.from(app)

    @android.annotation.SuppressLint("MissingPermission")
    fun show(f: LyricFrame?) {
        if (f == null) { nm.cancel(ID); return }
        if (!nm.areNotificationsEnabled()) return
        ensureChannel()
        val text = f.line ?: f.title
        val open = PendingIntent.getActivity(
            app, 1, Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(text)
            .setContentText(if (f.line != null) f.title else tr(MR.strings.no_lyrics))
            .setShortCriticalText(text)
            .setRequestPromotedOngoing(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(ID, n) } // 没有通知权限时会抛异常，吞掉
    }

    /** 通知类别已经是哪种语言的：每句歌词都会来一次，没换语言就不用再建 */
    private var channelLang = ""

    private fun ensureChannel() {
        if (channelLang == Lang.tag) return
        channelLang = Lang.tag
        val sys = app.getSystemService(NotificationManager::class.java)
        sys.createNotificationChannel(
            NotificationChannel(CHANNEL, tr(MR.strings.status_bar_lyrics), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr(MR.strings.shows_the_current_lyric_line_in_the)
                setSound(null, null); enableVibration(false); setShowBadge(false)
            },
        )
    }

    companion object {
        private const val CHANNEL = "status_lyrics"
        private const val ID = 0x4C59

        /** 系统是否允许本 App 显示实时动态（Android 16+） */
        fun canPromote(context: Context): Boolean =
            Build.VERSION.SDK_INT >= 36 && NotificationManagerCompat.from(context).canPostPromotedNotifications()

        /** 打开系统的“实时动态”设置页，找不到就打开本 App 的通知设置 */
        fun openPromotionSettings(context: Context) {
            val pkg = context.packageName
            val tries = buildList {
                if (Build.VERSION.SDK_INT >= 36) add(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
                add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
                add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
            }
            for (i in tries) if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }
}
