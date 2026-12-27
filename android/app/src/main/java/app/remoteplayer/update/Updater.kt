package app.remoteplayer.update

import app.remoteplayer.i18n.*
import app.remoteplayer.util.SaidException
import app.remoteplayer.util.Said
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.remoteplayer.net.Api
import app.remoteplayer.storage.Settings as AppSettings
import app.remoteplayer.util.BuildConfigInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.io.File

/** 最新的安装包：来自电脑的 Release 目录，或 GitHub Release（[url] 非空时） */
@Serializable
data class AppRelease(
    val version: String = "", val name: String = "", val size: Long = 0, val url: String = "",
    /** 安装包的 SHA-256；旧版服务和 GitHub 不给，为空时不核对 */
    val sha256: String = "",
    /** 从手机上这个版本升上去的差异包大小；0 = 没有，下整包 */
    val patchSize: Long = 0,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val version: String) : UpdateState
    data class Available(val release: AppRelease, val current: String) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float, val note: String = "") : UpdateState
    /** 下好了，等用户点。[waiting]：正在放或正在下载，先不打断，离开并停下来后会自己换上 */
    data class Ready(val release: AppRelease, val file: File, val waiting: Boolean = false) : UpdateState
    /** 正在换上新版，成了 App 会被系统关掉 */
    data class Installing(val release: AppRelease) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** 更新要从 App 拿的：问电脑、看设置，换上新版前看有没有正在放的 */
interface UpdateHost {
    val api: Api
    val settings: AppSettings
    /** 在放、在念、在下载 */
    fun busy(): Boolean
    /** 正在放的、念的先停下 */
    fun pauseAll()
}

/**
 * App 自更新：先问已配对的电脑（/api/app），没配对或连不上再查 GitHub Release。
 * 下载后能不经系统安装界面就直接换上（见 [SilentInstall]），不行再交给系统安装器。查 GitHub 用单独的客户端，不带任何令牌或个人信息。
 */
object Updater {
    private lateinit var host: UpdateHost
    /** App 启动时调一次 */
    fun start(host: UpdateHost) { this.host = host }

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    /** 静默检查（启动时）：没有新版本或出错都不打扰用户 */
    private var silent = false
    private var checkedThisRun = false

    fun dismiss() { _state.value = UpdateState.Idle }

    /** 每次启动只自动检查一次。电脑没答复的不算，等连上了再问 */
    suspend fun checkOnStart(context: Context) {
        if (checkedThisRun || _state.value != UpdateState.Idle) return
        check(context, silent = true)
    }

    suspend fun check(context: Context, silent: Boolean) {
        if (_state.value is UpdateState.Downloading || _state.value is UpdateState.Installing) return
        this.silent = silent
        val current = BuildConfigInfo.versionName(context)
        if (!silent) _state.value = UpdateState.Checking
        try {
            val api = host.api
            val pc = if (!host.settings.isPaired) null else runCatching {
                // 手动检查：之前判定过连不上的话先重新找一次电脑（可能刚换网、电脑刚重启），不等后台重试
                if (!silent) api.connection.reconnect()
                withContext(Dispatchers.IO) {
                    api.client.newCall(Request.Builder().url(api.appLatestUrl(current.substringBefore('-'))).build()).execute().use { r ->
                        if (!r.isSuccessful) throw SaidException(tr(MR.strings.app_on_the_pc_is_too_old_for_updates, r.code))
                        api.json.decodeFromString<AppRelease>(r.body.string())
                    }
                }
            }
            if (pc == null || pc.isSuccess) checkedThisRun = true
            val rel = pc?.getOrNull() ?: run {
                // 启动时的自动检查：GitHub 一天最多查一次
                val last = host.settings.lastGithubCheck.value.toLongOrNull() ?: 0L
                if (silent && System.currentTimeMillis() - last < 24 * 3600_000L) return
                host.settings.lastGithubCheck.set(System.currentTimeMillis().toString())
                try {
                    githubLatest()
                } catch (e: Exception) {
                    // GitHub 也查不到（没网、还没有发布）：先告诉用户电脑为什么连不上，那才是能解决的
                    throw pc?.exceptionOrNull()?.let { IllegalStateException(pcFailure(it)) } ?: e
                }
            }
            _state.value = when {
                rel.version.isNotEmpty() && isNewer(rel.version, current) -> UpdateState.Available(rel, current)
                silent -> UpdateState.Idle
                else -> UpdateState.UpToDate(current)
            }
        } catch (e: Exception) {
            _state.value = if (silent) UpdateState.Idle else UpdateState.Failed(e.message ?: tr(MR.strings.couldnt_check_for_updates))
        }
    }

    @Volatile private var cancelDownload = false
    /** 取消正在进行的下载 */
    fun cancel() { cancelDownload = true }

    suspend fun download(context: Context, rel: AppRelease) {
        cancelDownload = false
        _state.value = UpdateState.Downloading(rel, 0f)
        try {
            val api = host.api
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val out = File(dir, rel.name.ifEmpty { "RemotePlayer-${rel.version}.apk" })
            // 上次下好了还没装（在等用户离开时 App 被关掉了）：不用再下
            if (rel.sha256.isNotEmpty() && withContext(Dispatchers.IO) { out.exists() && ApkPatch.sha256(out) == rel.sha256 }) { ready(context, rel, out); return }
            dir.listFiles()?.forEach { it.delete() }
            if (rel.patchSize > 0 && rel.sha256.isNotEmpty()) {
                val done = tryPatch(context, rel, dir, out)
                if (cancelDownload) { dir.listFiles()?.forEach { it.delete() }; _state.value = UpdateState.Idle; return }
                if (done) { ready(context, rel, out); return }
                _state.value = UpdateState.Downloading(rel, 0f, PATCH_FAILED)
            }
            val note = if (rel.patchSize > 0) PATCH_FAILED else ""
            val (client, url) = if (rel.url.isNotEmpty()) github to rel.url else api.client to api.appDownloadUrl()
            withContext(Dispatchers.IO) {
                fetch(client, url, out, rel, rel.size, note)
                if (!cancelDownload && rel.sha256.isNotEmpty() && ApkPatch.sha256(out) != rel.sha256) error(tr(MR.strings.the_downloaded_package_failed))
            }
            if (cancelDownload) { out.delete(); _state.value = UpdateState.Idle; return }
            ready(context, rel, out)
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.message ?: tr(MR.strings.download_failed))
        }
    }

    /** 下载差异包并和手机上装着的安装包合成新版。任何一步不成都返回 false，由调用方改下整包 */
    private suspend fun tryPatch(context: Context, rel: AppRelease, dir: File, out: File): Boolean = withContext(Dispatchers.IO) {
        val patch = File(dir, "update.patch")
        try {
            val api = host.api
            fetch(api.client, api.appPatchUrl(BuildConfigInfo.versionName(context).substringBefore('-')), patch, rel, rel.patchSize, "")
            if (cancelDownload) return@withContext false
            ApkPatch.apply(File(context.applicationInfo.sourceDir), patch, out, rel.sha256)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Updater", "增量更新没成，改下整包", e)
            out.delete()
            false
        } catch (e: OutOfMemoryError) {
            out.delete()
            false
        } finally {
            patch.delete()
        }
    }

    /** 下载到 [out]，边下边报进度；被取消时提前返回，由调用方看 [cancelDownload] */
    private fun fetch(client: okhttp3.OkHttpClient, url: String, out: File, rel: AppRelease, size: Long, note: String) {
        client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            if (!r.isSuccessful) error(tr(MR.strings.download_failed_http, r.code))
            val total = r.body.contentLength().takeIf { it > 0 } ?: size
            var done = 0L
            var lastReport = 0L
            r.body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelDownload) return
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0 && done - lastReport > 256 * 1024) {
                            lastReport = done
                            _state.value = UpdateState.Downloading(rel, done.toFloat() / total, note)
                        }
                    }
                }
            }
            if (size > 0 && done != size) error(tr(MR.strings.the_download_is_incomplete_please_try))
        }
    }

    private val PATCH_FAILED get() = tr(MR.strings.the_small_update_didnt_work_so_the_full)

    /** Android 8+ 需要用户在系统设置里允许本 App「安装未知应用」 */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    // ---------- 下好以后 ----------

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** 下好了还没装上的 */
    private var pending: UpdateState.Ready? = null
    /** 这次启动里系统不答应免确认：不再试，走系统安装界面 */
    private var refused = false
    private var watching = false

    /** 能不能不经系统安装界面 */
    fun silentInstall(context: Context) = SilentInstall.supported && !refused && canInstall(context)

    fun inForeground() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** 现在换会打断用户：在放、在念、在下载 */
    private fun busy() = host.busy()

    private suspend fun ready(context: Context, rel: AppRelease, file: File) = withContext(Dispatchers.Main) {
        val r = UpdateState.Ready(rel, file)
        pending = r
        _state.value = r
        if (canInstall(context)) proceed(context, r) // 没有权限时界面会提示去开启，开好后再继续
    }

    /** 装 [r]。[forced]：用户点了「现在更新」，正在放的先停下 */
    fun proceed(context: Context, r: UpdateState.Ready, forced: Boolean = false) {
        val app = context.applicationContext
        when (InstallRules.next(silentInstall(app), busy(), forced)) {
            InstallRules.Next.SYSTEM -> { _state.value = r.copy(waiting = false); install(context, r.file) }
            InstallRules.Next.WAIT -> {
                _state.value = r.copy(waiting = true)
                watch(app)
                if (!inForeground()) SilentInstall.scheduleAway(app)
            }
            InstallRules.Next.NOW -> { watch(app); scope.launch { replace(app, r) } }
        }
    }

    private suspend fun replace(app: Context, r: UpdateState.Ready) {
        if (_state.value is UpdateState.Installing || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        _state.value = UpdateState.Installing(r.release)
        if (busy()) host.pauseAll()
        delay(SAVE_MS)
        if (!r.file.exists()) { // 刚清过缓存
            pending = null
            _state.value = if (inForeground()) UpdateState.Failed(tr(MR.strings.the_downloaded_package_was_removed)) else UpdateState.Idle
            return
        }
        // 用户正看着：换好后重新打开。已经离开了就不跳出来
        if (inForeground()) SilentInstall.wantReopen(app, r.release.version) else SilentInstall.forgetReopen(app)
        val why = SilentInstall.commit(app, r.file)
        android.util.Log.w("Updater", "不能免确认安装，改走系统安装界面：$why")
        refused = true
        SilentInstall.forgetReopen(app)
        _state.value = r.copy(waiting = false) // 在后台打不开系统安装界面，回到 App 时会看到提示
        if (inForeground()) install(app, r.file)
    }

    /** 等着换新版时，离开 App 就开始计时，回来就取消 */
    private fun watch(app: Context) {
        if (watching) return
        watching = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = SilentInstall.cancelAway(app)
            override fun onStop(owner: LifecycleOwner) {
                if (_state.value is UpdateState.Installing) SilentInstall.forgetReopen(app)
                else if (pending != null && silentInstall(app)) SilentInstall.scheduleAway(app)
            }
        })
    }

    /** 离开几分钟了。返回是否还在忙；忙完（没换成）调 [done] */
    fun installAway(context: Context, done: () -> Unit): Boolean {
        val app = context.applicationContext
        val r = pending ?: return false // App 被关掉过：下次打开会重新提示，不用重新下载
        if (inForeground() || !silentInstall(app) || _state.value is UpdateState.Installing) return false
        if (busy()) { SilentInstall.scheduleAway(app); return false }
        scope.launch { try { replace(app, r) } finally { done() } }
        return true
    }

    /** 各处的记录最多攒 1 秒才写进磁盘，换之前等它们写完 */
    private const val SAVE_MS = 2_000L

    fun install(context: Context, file: File) {
        if (!canInstall(context)) return // 界面会提示去开启权限，开好后再点「安装」
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private const val UA = "RemotePlayer-Android"
    private const val GITHUB_LATEST = "https://api.github.com/repos/DonuttDog/LanternPlay/releases/latest"
    private val github by lazy { okhttp3.OkHttpClient.Builder().followRedirects(true).build() }

    /** GitHub 上最新 Release 里的 .apk */
    private suspend fun githubLatest(): AppRelease = withContext(Dispatchers.IO) {
        github.newCall(Request.Builder().url(GITHUB_LATEST).header("User-Agent", UA).header("Accept", "application/vnd.github+json").build()).execute().use { r ->
            if (r.code == 404) error(tr(MR.strings.no_downloadable_version_found_on_github))
            if (!r.isSuccessful) error(tr(MR.strings.couldnt_check_github_http, r.code))
            parseGithubRelease(r.body.string()) ?: error(tr(MR.strings.the_latest_version_on_github_has_no))
        }
    }

    /** 解析 GitHub releases/latest 的 JSON（纯函数，便于测试） */
    fun parseGithubRelease(text: String): AppRelease? {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject ?: return null
        fun kotlinx.serialization.json.JsonElement?.str() = (this as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        val tag = o["tag_name"].str() ?: return null
        val assets = o["assets"] as? kotlinx.serialization.json.JsonArray ?: return null
        val apk = assets.mapNotNull { it as? kotlinx.serialization.json.JsonObject }.firstOrNull { it["name"].str()?.endsWith(".apk", true) == true } ?: return null
        val size = (apk["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
        return AppRelease(tag.removePrefix("v"), apk["name"].str() ?: "", size, apk["browser_download_url"].str() ?: return null)
    }

    /** 问电脑失败时给用户看的话（纯函数，便于测试） */
    fun pcFailure(e: Throwable): String = when (e) {
        is app.remoteplayer.net.OfflineException -> tr(MR.strings.cant_check_for_updates_because_the_pc, e.message)
        else -> (e as? Said)?.takeIf { it.said }?.message ?: tr(MR.strings.cant_check_for_updates_because_the_pc_2, e.message ?: e.javaClass.simpleName)
    }

    /** "0.10.0" > "0.9.2"：逐段按数字比较 */
    fun isNewer(remote: String, local: String): Boolean {
        val a = remote.split('.').map { it.toIntOrNull() ?: 0 }
        val b = local.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
