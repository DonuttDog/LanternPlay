package app.remoteplayer.util

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import app.remoteplayer.i18n.Lang
import app.remoteplayer.storage.Settings
import java.util.Locale

/**
 * 界面语言：设置里选了哪种，现在该用哪种。
 * Android 13 起系统设置里也能改每个 App 的语言，以系统里的为准，两边选的是同一项；更早的系统只有 App 里能改。
 */
class AppLanguage(private val ctx: Context, private val settings: Settings) {
    private val system = if (Build.VERSION.SDK_INT >= 33) ctx.getSystemService(LocaleManager::class.java) else null

    /** App 启动时调。第一次有这个设置：以前就在用的保持中文，新装的跟随系统 */
    fun start() {
        if (settings.language.value.isEmpty()) {
            val used = settings.usedBefore || ctx.packageManager.getPackageInfo(ctx.packageName, 0).run { firstInstallTime != lastUpdateTime }
            val inSystem = system?.let { if (Build.VERSION.SDK_INT >= 33) it.applicationLocales else null }
            if (used && inSystem?.isEmpty != false) choose(Lang.CHINESE) else settings.language.set(Lang.AUTO)
        }
        sync()
    }

    /** 从系统设置里回来、系统语言变了之后调 */
    fun sync() {
        if (Build.VERSION.SDK_INT >= 33 && system != null) {
            val chosen = system.applicationLocales
            val choice = if (chosen.isEmpty) Lang.AUTO else Lang.match(chosen[0].toLanguageTag()) ?: Lang.AUTO
            if (choice != settings.language.value) settings.language.set(choice)
        }
        Lang.tag = Lang.resolve(settings.language.value, systemTag())
    }

    /** 在设置里选了 [choice]（见 [Lang.choices]） */
    fun choose(choice: String) {
        settings.language.set(choice)
        Lang.tag = Lang.resolve(choice, systemTag())
        if (Build.VERSION.SDK_INT >= 33 && system != null) {
            system.applicationLocales = if (choice == Lang.AUTO) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(choice)
        }
    }

    private fun systemTag(): String {
        val list = if (Build.VERSION.SDK_INT >= 33 && system != null) system.systemLocales else Resources.getSystem().configuration.locales
        return (if (list.isEmpty) Locale.getDefault() else list[0]).toLanguageTag()
    }

    companion object {
        /** 系统控件自带的文字也用 App 的语言。Android 13 起系统会管，更早的在 Activity 的 attachBaseContext 里调 */
        fun applyTo(activity: Activity) {
            if (Build.VERSION.SDK_INT >= 33) return
            // fontScale 是 0 表示不改字号
            activity.applyOverrideConfiguration(Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(Lang.tag)) })
        }
    }
}
