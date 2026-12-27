package app.remoteplayer.desktop

import app.remoteplayer.desktop.ui.SettingsPage
import app.remoteplayer.i18n.*
import kotlinx.coroutines.launch
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.util.Log
import app.remoteplayer.desktop.win.Win32
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.Screen
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

// 启动：只允许一个播放器在运行（再次启动时把参数交给它），以及命令行参数

/** 单实例检查用的本机端口；测试时用环境变量换一个，免得影响正在用的播放器 */
private val INSTANCE_PORT = System.getenv("RP_INSTANCE_PORT")?.toIntOrNull() ?: 18687

/**
 * 单实例：已经在运行就让它显示窗口并打开 [files]，然后退出。
 * 对方要回一句 ok；没回说明这个端口是别的程序占着，照常启动。
 */
internal fun claimInstance(files: List<String>, onMessage: (List<String>) -> Unit): Boolean {
    val server = runCatching { ServerSocket(INSTANCE_PORT, 4, InetAddress.getLoopbackAddress()) }.getOrNull()
    if (server == null) {
        val ok = runCatching {
            runCatching { Win32.allowForeground() }
            Socket().use {
                it.connect(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), INSTANCE_PORT), 1000)
                it.soTimeout = 1500
                it.getOutputStream().write((listOf("show") + files).joinToString("\n", postfix = "\n\n").toByteArray())
                it.getInputStream().bufferedReader().readLine() == "ok"
            }
        }.getOrDefault(false)
        if (!ok) Log.i("端口 $INSTANCE_PORT 被其他程序占用，不检查重复启动")
        return !ok
    }
    thread(isDaemon = true, name = "single-instance") {
        while (true) {
            val s = runCatching { server.accept() }.getOrNull() ?: break
            runCatching {
                s.use {
                    it.soTimeout = 2000
                    val r = it.getInputStream().bufferedReader()
                    if (r.readLine() == "show") {
                        val lines = generateSequence { r.readLine()?.takeIf { l -> l.isNotEmpty() } }.toList()
                        it.getOutputStream().write("ok\n".toByteArray())
                        onMessage(lines)
                    }
                }
            }
        }
    }
    return true
}

/** 命令行：直接给文件路径就打开它；--browse <库 ID 或名称> <路径> 打开文件夹；--play <库 ID 或名称> <路径> 直接播放 */
internal suspend fun openFromArgs(app: AppState, args: Array<String>) {
    // --settings [分类]，例如 --settings privacy；--preferences 是以前的「播放器设置」
    args.indexOf("--settings").takeIf { it >= 0 }?.let { i ->
        val page = args.getOrNull(i + 1)?.let { n -> SettingsPage.entries.firstOrNull { it.name.equals(n, true) } } ?: SettingsPage.LIBRARIES
        app.nav.open(Screen.Settings(page)); return
    }
    if ("--preferences" in args) { app.nav.open(Screen.Settings(SettingsPage.APPEARANCE)); return }
    if ("--nowplaying" in args) app.nav.open(Screen.Player)
    // 等窗口真正显示出来再全屏，否则系统不认
    if ("--fullscreen" in args) app.scope.launch { kotlinx.coroutines.delay(600); app.nav.fullscreen = true }
    if ("--mini" in args) app.nav.mini = true
    val i = args.indexOfFirst { it == "--browse" || it == "--play" }
    if (i < 0 || i + 2 >= args.size) return
    val root = runCatching { app.api.libraries().firstOrNull { it.id == args[i + 1] || it.name == args[i + 1] } }.getOrNull()?.let(Root::of)
    if (root == null) { app.toast(tr(MR.strings.theres_no_library_named, args[i + 1])); return }
    val path = args[i + 2].replace('\\', '/')
    val go = { if (args[i] == "--browse") app.nav.open(Screen.Browse(root, path)) else app.scope.launch { app.openIn(root, path) } }
    // 私密库：和在界面里点开一样，要先输密码
    app.guardOpen(root) { go() }
}
