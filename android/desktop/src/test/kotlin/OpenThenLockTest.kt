import app.remoteplayer.data.FileEntry
import app.remoteplayer.desktop.Services
import app.remoteplayer.desktop.net.External
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.desktop.ui.AppState
import app.remoteplayer.desktop.ui.Navigator
import app.remoteplayer.desktop.ui.Screen
import app.remoteplayer.desktop.win.Shell
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 点开私密的，文件夹列表还没回来就锁上：回来以后不能再打开 */
class OpenThenLockTest {
    @Test fun nothingOpensAfterLocking() {
        val dir = kotlin.io.path.createTempDirectory("lock").toFile()
        // 当作「打开方式」已经登记过这一版，不去碰这台电脑的注册表
        val store = DesktopStore(File(dir, "data").apply { mkdirs() }).apply { update { it.copy(openWith = Shell.OPEN_WITH_VERSION) } }
        val nav = Navigator()
        val app = AppState(nav, Services({ nav.screen == Screen.Player }, { true }, { nav.open(Screen.Player) }, store))
        val secret = File(dir, "S").apply { mkdirs() }
        fun mk(n: String) = File(secret, n).apply { writeText("x") }.absolutePath.replace('\\', '/')
        app.privateActions.setPrivate("lib-p", secret.path, clear = false); app.privacy.setPin("1234")
        for (f in listOf(mk("密.mp3"), mk("密.mp4"), mk("密.jpg"))) {
            app.privacy.unlock("1234"); nav.home()
            runBlocking {
                // 读列表在 IO 线程上：先占满，锁上以后才放行，不然电脑忙时可能已经读完了
                val threads = maxOf(64, Runtime.getRuntime().availableProcessors())
                val busy = CountDownLatch(threads); val go = CountDownLatch(1)
                repeat(threads) { launch(Dispatchers.IO) { busy.countDown(); go.await() } }
                try {
                    assertTrue(withContext(Dispatchers.Default) { busy.await(20, TimeUnit.SECONDS) })
                    val opening = launch(start = CoroutineStart.UNDISPATCHED) { app.openIn(External.root, f) }
                    assertTrue("列表还没回来", opening.isActive)
                    app.lockPrivate(); go.countDown(); opening.join()
                } finally { go.countDown() }
            }
            assertEquals(f, Screen.Home, nav.screen); assertNull(f, app.playback.current)
        }
        // 随机一个系列也一样：挑好了才发现锁上了，返回 false，不再弹带名字的提示
        val e = FileEntry("密.mp3", mk("密.mp3"))
        assertEquals(false, app.play(External.root, listOf(e), e, "密的文件夹"))
        assertEquals(false, app.showImages(External.root, listOf(e), 0))
        // 没锁：照常打开
        app.privacy.unlock("1234")
        runBlocking { app.openIn(External.root, mk("密.jpg")) }
        assertTrue(nav.screen is Screen.Image)
        app.scope.cancel()
    }
}
