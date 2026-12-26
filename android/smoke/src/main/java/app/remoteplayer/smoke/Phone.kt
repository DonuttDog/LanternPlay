package app.remoteplayer.smoke

import android.graphics.Bitmap
import android.graphics.Point
import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.io.File
import java.util.regex.Pattern
import kotlin.math.abs

const val PKG = "app.remoteplayer"

/** 每个等待最多这么久，等不到就算没过 */
const val WAIT = 15_000L

/** 手机上能做的动作。找控件用界面里的 tag（见 app 的 ui/components/Tag.kt）；文件名是测试库里的，可以按文字找 */
object Phone {
    private val instr = InstrumentationRegistry.getInstrumentation()
    val args: Bundle = InstrumentationRegistry.getArguments()
    val device: UiDevice = UiDevice.getInstance(instr)

    init {
        // 放着视频、歌时界面一直在变，等「空闲」会白等
        Configurator.getInstance().setWaitForIdleTimeout(0).setWaitForSelectorTimeout(0).setActionAcknowledgmentTimeout(200)
    }

    fun arg(name: String): String = args.getString(name) ?: error("缺少参数 $name")
    fun sh(cmd: String): String = device.executeShellCommand(cmd)

    fun tag(name: String): BySelector = By.res(name)

    fun <T : Any> until(what: String, ms: Long = WAIT, get: () -> T?): T {
        val end = SystemClock.uptimeMillis() + ms
        while (true) {
            try { get()?.let { return it } } catch (_: StaleObjectException) {}
            if (SystemClock.uptimeMillis() > end) throw AssertionError("等了 ${ms / 1000} 秒，没等到：$what")
            SystemClock.sleep(150)
        }
    }

    fun check(what: String, ms: Long = WAIT, ok: () -> Boolean) { until(what, ms) { if (ok()) true else null } }

    /** 等其中一个出现；后面几个是给还没有 tag 的旧版用的 */
    fun see(vararg any: BySelector, ms: Long = WAIT): UiObject2 = until(any.joinToString(" 或 "), ms) { any.firstNotNullOfOrNull(device::findObject) }
    fun has(s: BySelector): Boolean = device.hasObject(s)
    fun gone(s: BySelector, ms: Long = WAIT) = check("$s 消失", ms) { !has(s) }

    fun tap(vararg any: BySelector, ms: Long = WAIT) {
        val where = until(any.joinToString(" 或 "), ms) {
            val o = any.firstNotNullOfOrNull(device::findObject) ?: return@until null
            // 页面切换的动画里位置还在变：停稳了再点
            val a = o.visibleCenter
            SystemClock.sleep(120)
            a.takeIf { o.isEnabled && o.visibleCenter == a }
        }
        device.click(where.x, where.y)
    }

    fun longTap(s: BySelector) { val p: Point = until("$s") { device.findObject(s)?.visibleCenter }; device.swipe(p.x, p.y, p.x, p.y, 160) }

    fun type(text: String, vararg any: BySelector) {
        val box = until("能输入的框") { any.firstNotNullOfOrNull(device::findObject)?.also { it.text = text } }
        // 框有焦点就会弹键盘，弹窗跟着往上挪：等键盘出来再点别的，不然会点到弹窗外面，把它关掉
        if (box.isFocused) check("键盘出来") { keyboard() }
    }

    private fun keyboard() = sh("dumpsys window windows").split("Window #").any { " InputMethod}" in it.lineSequence().first() && "isVisible=true" in it }

    /** 在 [list] 里翻到看得见 [s] 为止：先往下，到底了还没有就往上（首页会停在上次翻到的地方，要找的可能在上面） */
    fun scrollTo(list: BySelector, s: BySelector): UiObject2 {
        see(list)
        for (down in listOf(true, false)) {
            var last = ""
            for (i in 1..12) {
                val (o, y) = found(s) ?: (null to 0)
                // 太靠下的可能只露出一点，或被播放条盖住，点不中：再翻一下
                if (o != null && y < device.displayHeight * 85 / 100) return o
                val now = words()
                if (now == last) { if (o != null) return o; break } // 翻不动了
                last = now
                if (down) swipeUp() else swipeDown()
            }
        }
        return device.findObject(s) ?: throw AssertionError("上下都翻过了，没有 $s")
    }

    /** 现在屏幕上的 [s] 和它中间的高度。刚找到页面就刷新了的话重新找 */
    private fun found(s: BySelector): Pair<UiObject2, Int>? {
        repeat(10) {
            try { return device.findObject(s)?.let { it to it.visibleCenter.y } } catch (_: StaleObjectException) { SystemClock.sleep(150) }
        }
        return null
    }

    fun swipeUp() { val x = device.displayWidth / 2; val h = device.displayHeight; device.swipe(x, h * 7 / 10, x, h * 3 / 10, 20); SystemClock.sleep(300) }

    /** 翻回最上面 */
    fun toTop() {
        var last = ""
        for (i in 1..12) { val now = words(); if (now == last) return; last = now; swipeDown() }
    }

    /** 手指往下拖一点，露出上面的 */
    private fun swipeDown() { val x = device.displayWidth / 2; val h = device.displayHeight; device.swipe(x, h * 4 / 10, x, h * 7 / 10, 20); SystemClock.sleep(300) }

    /** 手指一甩，松手后还会滑很远 */
    fun fling() { val x = device.displayWidth / 2; val h = device.displayHeight; device.swipe(x, h * 8 / 10, x, h * 2 / 10, 4) }

    /** 屏幕上有多少是 [rgb] 这种颜色（隔着取点数）；JPEG 会差一点，所以放宽 */
    fun share(rgb: Int): Double {
        val shot = instr.uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false) ?: return 0.0
        val near = { a: Int, b: Int, shift: Int -> abs((a shr shift and 0xFF) - (b shr shift and 0xFF)) < 24 }
        var hit = 0; var all = 0
        for (y in 0 until shot.height step 24) for (x in 0 until shot.width step 24) {
            val c = shot.getPixel(x, y); all++
            if (near(c, rgb, 16) && near(c, rgb, 8) && near(c, rgb, 0)) hit++
        }
        return hit.toDouble() / all
    }

    fun tapAt(fx: Float, fy: Float = 0.5f) { device.click((device.displayWidth * fx).toInt(), (device.displayHeight * fy).toInt()) }

    fun swipeNext() = device.swipe(device.displayWidth * 8 / 10, device.displayHeight / 2, device.displayWidth * 2 / 10, device.displayHeight / 2, 12)

    // ---- App ----

    fun version(): String = Regex("versionName=(\\S+)").find(sh("dumpsys package $PKG"))?.groupValues?.get(1) ?: "没装"
    fun pid(): String = sh("pidof $PKG").trim()

    /** 从桌面图标那样打开；[fresh] 先关掉 */
    fun open(fresh: Boolean = false) {
        if (fresh) sh("am force-stop $PKG")
        sh("am start -W -n $PKG/.MainActivity")
        ready()
    }

    /** 直接去某一页（和点通知用的是同一条路） */
    fun go(route: String) { sh("am start -W -n $PKG/.MainActivity --es open_route $route"); ready() }

    /** 等留灯能点了：窗口拿到输入焦点，启动画面也撤掉了（撤掉之前点击都落在它上面） */
    private fun ready() = check("留灯到最前面") {
        val w = sh("dumpsys window")
        "$PKG/" in w.lineSequence().firstOrNull { "mCurrentFocus=" in it }.orEmpty() && "Splash Screen $PKG" !in w
    }

    fun home() { go("home"); see(tag("home")) }

    /** 列表里的视频。0.21 及以前写着扩展名，后来不写 */
    fun video(name: String): BySelector = By.text(Pattern.compile("$name(\\.mp4)?"))

    /** 媒体库的卡片。不能只按名字找：首页大卡片上也写着库名 */
    fun library(name: String): BySelector = By.res("library").hasDescendant(By.text(name))

    /** 从首页进库，再进文件夹 */
    fun folder(lib: String, name: String? = null) {
        home()
        scrollTo(tag("home"), library(lib))
        tap(library(lib))
        see(tag("folder"))
        if (name != null) { tap(By.text(name)); see(By.text(name)); gone(By.text("..")) }
    }

    fun airplane(on: Boolean) { sh("cmd connectivity airplane-mode ${if (on) "enable" else "disable"}") }

    /** 系统里登记的播放状态，通知栏和锁屏显示的就是它 */
    class Playing(val on: Boolean, val positionMs: Long, val title: String)

    fun playing(session: String = "playback"): Playing? {
        val block = sh("dumpsys media_session").split(Regex("\n(?=\\s+\\S+ $PKG/)")).firstOrNull { it.trimStart().startsWith("androidx.media3.session.id.$session ") } ?: return null
        val state = Regex("state=PlaybackState \\{state=\\w+\\((\\d+)\\), position=(-?\\d+).*?speed=([\\d.]+), updated=(\\d+)").find(block) ?: return null
        val (code, pos, speed, at) = state.destructured
        val on = code == "3"
        val moved = if (on) ((SystemClock.elapsedRealtime() - at.toLong()) * speed.toFloat()).toLong() else 0
        return Playing(on, pos.toLong() + moved, Regex("description=(.*)").find(block)?.groupValues?.get(1).orEmpty())
    }

    fun waitPlaying(title: String, session: String = "playback") = until("正在放「$title」") { playing(session)?.takeIf { it.on && title in it.title } }

    /** 现在屏幕上所有的字 */
    fun words(): String = File(instr.targetContext.cacheDir, "screen.xml").let { f -> device.dumpWindowHierarchy(f); f.readText() }

    fun saveScene(name: String) {
        val dir = instr.targetContext.getExternalFilesDir(null) ?: return
        runCatching { device.takeScreenshot(File(dir, "$name.png")) }
        runCatching { device.dumpWindowHierarchy(File(dir, "$name.xml")) }
    }
}
