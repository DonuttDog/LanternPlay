package app.remoteplayer

import app.remoteplayer.ui.PlayerScreen
import app.remoteplayer.ui.PrivateScreen
import app.remoteplayer.storage.External
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import app.remoteplayer.ui.components.AppSnackbarHost
import app.remoteplayer.ui.theme.Dimens
import app.remoteplayer.ui.theme.RemotePlayerTheme
import app.remoteplayer.ui.theme.isAppInDarkTheme
import app.remoteplayer.ui.theme.Motion
import app.remoteplayer.ui.theme.LocalTiming
import app.remoteplayer.ui.theme.LocalShared
import app.remoteplayer.ui.theme.LocalNavScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import app.remoteplayer.ui.UpdateDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.remoteplayer.data.Root
import app.remoteplayer.ui.BrowserScreen
import app.remoteplayer.ui.ConnectScreen
import app.remoteplayer.ui.HomeScreen
import app.remoteplayer.ui.ImageHandoff
import app.remoteplayer.ui.ImageScreen
import app.remoteplayer.data.FileEntry
import app.remoteplayer.ui.SearchScreen
import app.remoteplayer.ui.novel.NovelScreen
import app.remoteplayer.ui.settings.SettingsScreen
import app.remoteplayer.ui.components.PrivateGate
import app.remoteplayer.ui.components.PrivateOnly
import app.remoteplayer.ui.DownloadsScreen

class MainActivity : ComponentActivity() {
    /** 从通知/悬浮窗打开时要跳转的页面；计数器保证同一页面也能再次触发 */
    private var openRequest by mutableStateOf(0 to "")
    /** 要跳但还没跳的页面。更新后第一次打开时系统可能因为换语言把这里重建一次，得带过去 */
    private var pending: String? = null

    private fun open(route: String) {
        pending = route
        openRequest = (openRequest.first + 1) to route
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(PENDING, pending)
    }

    private fun handle(intent: Intent?) {
        val uri = intent?.data
        if (intent?.getBooleanExtra(EXTRA_OPEN_EXTERNAL, false) == true && uri != null) {
            // 别的 App 打开的单个文件：只放这一个，不留记录
            intent.removeExtra(EXTRA_OPEN_EXTERNAL)
            val f = External.describe(this, uri, intent.type)
            val route = if (f.isImage) Routes.image(External.root, f.path) else if (f.isBook) Routes.novel(External.root, f.path) else {
                App.get().playback.playNow(External.root, f, External.root.title)
                Routes.PLAYER
            }
            open(route)
            return
        }
        val route = when {
            intent == null -> null
            intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false) -> Routes.PLAYER
            else -> intent.getStringExtra(EXTRA_OPEN_ROUTE)
        } ?: return
        open(route)
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        App.get().language.sync()
        app.remoteplayer.storage.AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 屏幕转向时它会按这里给的样式再设一遍图标颜色，所以答现在的颜色，不然会按系统主题盖掉 App 和首页大图设的
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { !bars.isAppearanceLightStatusBars },
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { !bars.isAppearanceLightNavigationBars },
        )
        super.onCreate(savedInstanceState)
        // 进程被杀后从最近任务恢复时，系统会把当初启动用的 intent 再交一次（removeExtra 只改了内存里那份），
        // 不能再处理一遍：否则会重新播放当初「打开方式」传进来的文件、或者又跳一次页面
        if (savedInstanceState == null) handle(intent) else savedInstanceState.getString(PENDING)?.let(::open)
        setContent {
            RemotePlayerTheme {
                // 状态栏/导航栏图标颜色跟随 App 主题（而不是系统主题）
                val dark = isAppInDarkTheme()
                LaunchedEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                // 屏幕上有私密内容时：禁止截屏，最近任务里不显示画面（可在隐私设置里放开）。只是解锁了、在看普通库的不算
                val priv by App.get().privacy.state.collectAsState()
                val playing by App.get().playback.ui.collectAsState()
                val secure = !priv.allows(app.remoteplayer.data.PrivateAllow.CAPTURE) && app.remoteplayer.ui.components.PrivateOnScreen.count > 0
                LaunchedEffect(secure) {
                    if (secure) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    // 通知权限只为播放通知：等第一次放歌时再问，而不是一打开就弹，也不挡着视频
                    // 视频开着后台播放声音时也需要通知栏
                    if (playing.isPlaying && (playing.current?.isVideo == false || App.get().settings.videoBackgroundAudio.state.collectAsState().value)) AskNotificationPermission()
                    // 听书也靠通知栏控制。念出声了再问，不挡着「没有语音引擎」这类提示
                    val listening by App.get().speech.now.collectAsState()
                    var voiced by remember { mutableStateOf(false) }
                    LaunchedEffect(listening) { voiced = listening?.let { voiced || it.playing && !it.waiting } == true }
                    if (voiced) AskNotificationPermission()
                    AppNav(openRequest) { pending = null }
                    app.remoteplayer.ui.components.AppMessageTimer()
                    AppSnackbarHost(
                        if (app.remoteplayer.util.AppMessages.onTop) Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp)
                        else Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = Dimens.miniPlayer),
                    )
                    UpdateDialog()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    // ---- 画中画小窗（见 video/Pip.kt） ----
    /** 刚离开小窗的时刻：随后马上 onStop 说明是关掉了小窗，而不是点开回到全屏 */
    private var pipLeftAt = 0L

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12 起由系统按参数自动进小窗；更早的系统在按 Home 时自己进
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) app.remoteplayer.ui.video.Pip.onLeave?.invoke()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (!isInPictureInPictureMode) pipLeftAt = android.os.SystemClock.elapsedRealtime()
    }

    // 看图开了「音量键翻页」时，音量键用来翻页，不调音量；按住不放连续翻。
    // 界面不处理音量键，会落到这里；这里返回 true 系统就不再调音量
    private var volumeTurnAt = 0L
    private fun isVolumeKey(code: Int) = code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN || code == android.view.KeyEvent.KEYCODE_VOLUME_UP

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val h = app.remoteplayer.ui.components.VolumeKeys.handler
        if (h != null && isVolumeKey(keyCode)) {
            val held = event.repeatCount > 0
            if (app.remoteplayer.ui.components.VolumeKeys.shouldTurn(held, event.eventTime - volumeTurnAt)) {
                volumeTurnAt = event.eventTime
                h(keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN, held)
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean =
        if (app.remoteplayer.ui.components.VolumeKeys.handler != null && isVolumeKey(keyCode)) true else super.onKeyUp(keyCode, event)

    override fun onResume() {
        super.onResume()
        app.remoteplayer.update.SilentInstall.clearNotice(this)
        pipLeftAt = 0L // 点开小窗回到了全屏，之后的 onStop 不是关小窗
    }

    override fun onStop() {
        super.onStop()
        // 关掉小窗（或小窗开着时息屏）：暂停，不在后台接着放声音。点开小窗回到全屏不会走到这里
        if (isInPictureInPictureMode || android.os.SystemClock.elapsedRealtime() - pipLeftAt < 1000) App.get().playback.pause()
    }

    companion object {
        private const val PENDING = "pending"
        const val EXTRA_OPEN_PLAYER = "open_player"
        const val EXTRA_OPEN_ROUTE = "open_route"
        const val EXTRA_OPEN_EXTERNAL = "open_external"
    }
}

/** Android 13+ 需要通知权限才能显示播放通知 */
@Composable
private fun AskNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

object Routes {
    const val CONNECT = "connect"
    const val HOME = "home"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    /** 已下载到手机的 */
    const val DOWNLOADS = "downloads"
    /** 私密页，和只列私密库的「已下载」；都要解锁后才进得去 */
    const val PRIVATE = "private"
    const val PRIVATE_DOWNLOADS = "private/downloads"
    fun settings(page: String) = "settings?page=$page"

    /** 设置的子页面 */
    object SettingsPage {
        const val MAIN = "main"
        const val VIDEO = "video"
        const val LYRICS = "lyrics"
        const val DESKTOP = "desktop"
        const val SUBTITLE = "subtitle"
        const val REMOTE = "remote"
        const val PRIVACY = "privacy"
        const val TAILNET = "tailnet"
    }
    /** [saved]：只列下载到手机上的 */
    fun browse(root: Root, path: String, saved: Boolean = false) = "browse/${root.key}?path=${Uri.encode(path)}" + if (saved) "&saved=true" else ""
    fun image(root: Root, path: String) = "image/${root.key}?path=${Uri.encode(path)}"
    fun novel(root: Root, path: String) = "novel/${root.key}?path=${Uri.encode(path)}"
    /** 首页的搜索：所有库一起找（私密库除外） */
    const val SEARCH_ALL = "search"
    fun search(root: Root, path: String) = "search/${root.key}?path=${Uri.encode(path)}"
}

/** 让页面里的播放条封面等能参与共享元素动画 */
@Composable
private fun androidx.compose.animation.AnimatedContentScope.Scoped(content: @Composable () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(LocalNavScope provides this, content = content)

@Composable
private fun AppNav(openRequest: Pair<Int, String>, onOpened: () -> Unit) {
    val app = App.get()
    val nav = rememberNavController()
    // 首页就是播放器本身；连接电脑是可选的
    val start = Routes.HOME
    LaunchedEffect(openRequest) {
        if (openRequest.first > 0) { nav.navigate(openRequest.second) { launchSingleTop = true }; onOpened() }
    }
    val t = LocalTiming.current
    fun isPlayer(e: androidx.navigation.NavBackStackEntry) = e.destination.route == Routes.PLAYER
    androidx.compose.animation.SharedTransitionLayout {
    androidx.compose.runtime.CompositionLocalProvider(LocalShared provides this) {
    NavHost(
        nav, startDestination = start,
        // 打开播放页时下面的页面原样留着，收起时直接露出来（不再先淡出、露出底色）
        enterTransition = { Motion.navEnter(t) },
        exitTransition = { if (isPlayer(targetState)) ExitTransition.KeepUntilTransitionsFinished else Motion.navExit(t) },
        popEnterTransition = { if (isPlayer(initialState)) EnterTransition.None else Motion.navPopEnter(t) },
        popExitTransition = { Motion.navPopExit(t) },
        predictivePopEnterTransition = { edge -> if (isPlayer(initialState)) EnterTransition.None else Motion.backEnter(t, edge) },
        predictivePopExitTransition = { edge -> if (isPlayer(initialState)) Motion.sheetBackExit(t) else Motion.backExit(t, edge) },
    ) {
        composable(Routes.CONNECT) {
            ConnectScreen(
                onPaired = { nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } } },
                onLocalOnly = { if (!nav.popBackStack()) nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } } },
            )
        }
        composable(Routes.HOME) { Scoped { HomeScreen(nav) } }
        composable(Routes.DOWNLOADS) { Scoped { DownloadsScreen(nav) } }
        // 私密库里的页面一层套一层，取消解锁时一次退回首页，不用每层都取消一遍
        val toHome = { nav.popBackStack(Routes.HOME, inclusive = false); Unit }
        composable(Routes.PRIVATE) { Scoped { PrivateOnly(toHome) { PrivateScreen(nav) } } }
        composable(Routes.PRIVATE_DOWNLOADS) { Scoped { PrivateOnly(toHome) { DownloadsScreen(nav, private = true) } } }
        composable(
            "browse/{root}?path={path}&saved={saved}",
            arguments = listOf(navArgument("root") { type = NavType.StringType }, navArgument("path") { type = NavType.StringType; defaultValue = "" }, navArgument("saved") { type = NavType.BoolType; defaultValue = false }),
        ) { e ->
            val root = Root.of(e.arguments?.getString("root") ?: "")
            Scoped { PrivateGate(root, onCancel = toHome) { BrowserScreen(nav, root, e.arguments?.getString("path") ?: "", saved = e.arguments?.getBoolean("saved") == true) } }
        }
        composable(Routes.SEARCH_ALL) { Scoped { SearchScreen(nav, null, "") } }
        composable(
            "search/{root}?path={path}",
            arguments = listOf(navArgument("root") { type = NavType.StringType }, navArgument("path") { type = NavType.StringType; defaultValue = "" }),
        ) { e ->
            val root = Root.of(e.arguments?.getString("root") ?: "")
            Scoped { PrivateGate(root, onCancel = toHome) { SearchScreen(nav, root, e.arguments?.getString("path") ?: "") } }
        }
        composable(
            "image/{root}?path={path}",
            arguments = listOf(navArgument("root") { type = NavType.StringType }, navArgument("path") { type = NavType.StringType; defaultValue = "" }),
        ) { e ->
            val root = Root.of(e.arguments?.getString("root") ?: "")
            PrivateGate(root, onCancel = toHome) { ImageScreen(root, e.arguments?.getString("path") ?: "", onBack = { nav.popBackStack() }) }
        }
        composable(
            "novel/{root}?path={path}",
            arguments = listOf(navArgument("root") { type = NavType.StringType }, navArgument("path") { type = NavType.StringType; defaultValue = "" }),
        ) { e ->
            val root = Root.of(e.arguments?.getString("root") ?: "")
            PrivateGate(root, onCancel = toHome) {
                NovelScreen(root, e.arguments?.getString("path") ?: "", onBack = { nav.popBackStack() })
            }
        }
        // 播放页从底部滑上来，收起时滑下去（与迷你播放条的位置呼应）
        composable(
            Routes.PLAYER,
            enterTransition = { Motion.sheetEnter(t) },
            exitTransition = { Motion.navExit(t) },
            popEnterTransition = { Motion.navPopEnter(t) },
            popExitTransition = { Motion.sheetExit(t) },
        ) {
            Scoped { PlayerScreen(onBack = { nav.popBackStack() }, onLocked = toHome) }
        }
        composable(
            "settings?page={page}",
            arguments = listOf(navArgument("page") { type = NavType.StringType; defaultValue = Routes.SettingsPage.MAIN }),
        ) { e ->
            SettingsScreen(nav, e.arguments?.getString("page") ?: Routes.SettingsPage.MAIN, onUnpaired = {
                nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
            }, onConnect = { nav.navigate(Routes.CONNECT) })
        }
    }
    }
    }
}

/** 看图；[images] 是同一层的图片，左右滑动切换 */
fun NavHostController.openImage(root: Root, folder: String, images: List<FileEntry>, f: FileEntry) {
    ImageHandoff.put(root, folder, images)
    navigate(Routes.image(root, f.path))
}

/** 看图，不带列表：让看图页自己取这张图所在的整个文件夹 */
fun NavHostController.openImage(root: Root, path: String) {
    ImageHandoff.clear() // 上次带过去的可能不全，例如断网时只有下载过的
    navigate(Routes.image(root, path))
}

fun NavHostController.openFolder(root: Root, path: String, saved: Boolean = false) = navigate(Routes.browse(root, path, saved))

/** 打开播放页；已经在播放页就不再叠一层 */
fun NavHostController.openPlayer() = navigate(Routes.PLAYER) { launchSingleTop = true }
