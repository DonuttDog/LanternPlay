package app.remoteplayer.smoke

import android.graphics.Point
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import app.remoteplayer.smoke.Phone.airplane
import app.remoteplayer.smoke.Phone.arg
import app.remoteplayer.smoke.Phone.check
import app.remoteplayer.smoke.Phone.device
import app.remoteplayer.smoke.Phone.folder
import app.remoteplayer.smoke.Phone.go
import app.remoteplayer.smoke.Phone.gone
import app.remoteplayer.smoke.Phone.has
import app.remoteplayer.smoke.Phone.home
import app.remoteplayer.smoke.Phone.library
import app.remoteplayer.smoke.Phone.longTap
import app.remoteplayer.smoke.Phone.open
import app.remoteplayer.smoke.Phone.playing
import app.remoteplayer.smoke.Phone.scrollTo
import app.remoteplayer.smoke.Phone.see
import app.remoteplayer.smoke.Phone.sh
import app.remoteplayer.smoke.Phone.swipeNext
import app.remoteplayer.smoke.Phone.swipeUp
import app.remoteplayer.smoke.Phone.tag
import app.remoteplayer.smoke.Phone.tap
import app.remoteplayer.smoke.Phone.tapAt
import app.remoteplayer.smoke.Phone.toTop
import app.remoteplayer.smoke.Phone.type
import app.remoteplayer.smoke.Phone.until
import app.remoteplayer.smoke.Phone.version
import app.remoteplayer.smoke.Phone.video
import app.remoteplayer.smoke.Phone.waitPlaying
import app.remoteplayer.smoke.Phone.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.junit.runners.MethodSorters
import org.junit.runners.model.Statement

private const val MEDIA = "测试影音"
private const val SECRET = "测试私密"
private const val RANDOM = "测试随机"
private const val PIN = "2468"

/** 一步接着一步，后面的用前面留下的数据；一步没过，后面的都不跑（算没测） */
internal class StopOnFailure : TestRule {
    // 不用 TestWatcher：它的 starting 里抛出异常时，测试照样会跑
    override fun apply(base: Statement, d: Description) = object : Statement() {
        override fun evaluate() {
            assumeTrue("前面没过，不跑了", !failed)
            try { base.evaluate() } catch (e: Throwable) { failed = true; Phone.saveScene(d.methodName); throw e }
        }
    }

    private companion object { var failed = false }
}

/** 发版测试的第一段：手机上装的是上一个版本，先配对、留下记录。它的界面可能没有新加的 tag，所以多给了按文字找的办法 */
@RunWith(JUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class OldVersion {
    @get:Rule val stop: TestRule = StopOnFailure()

    @Test
    fun t01_旧版配对() {
        assertEquals(arg("old"), version())
        open(fresh = true)
        tap(tag("home-connect"), By.textStartsWith("未连接电脑"))
        type(arg("server"), tag("connect-address"), By.clazz("android.widget.EditText"))
        tap(tag("connect-go"), By.text("连接"))
        see(By.text("输入配对码"))
        type(arg("code"), tag("pair-code"), By.clazz("android.widget.EditText").focused(true))
        tap(tag("pair-go"), By.text("配对"))
        see(By.text(MEDIA))
    }

    @Test
    fun t02_旧版留下记录() {
        // 看一段视频
        tap(By.text(MEDIA)); tap(By.text("视频")); tap(video("短片一"))
        waitPlaying("短片一")
        check("放到 8 秒") { (playing()?.positionMs ?: 0) > 8_000 }
        device.pressBack()
        see(video("短片二")); device.pressBack()
        // 看几页漫画
        tap(By.text("漫画")); tap(By.desc("01.png"), By.text("01.png"))
        see(By.res("image-page").text("1")); swipeNext(); see(By.res("image-page").text("2")); still("02.png"); swipeNext(); see(By.res("image-page").text("3"))
        device.pressBack(); see(By.text("继续看")); device.pressBack()
        // 翻几页小说
        tap(By.text("小说")); tap(By.text("测试长篇")); see(By.descContains("第1章"))
        repeat(3) { swipeNext(); SystemClock.sleep(500) }
        device.pressBack(); see(By.textContains("看到 ")); device.pressBack()
        // 下载一个文件夹
        tap(By.text("歌曲")); see(By.text("第一首")); tap(By.desc("下载到手机")); tap(By.text("下载"))
        until("两首歌都下完") { device.findObjects(By.desc("已下载到手机")).takeIf { it.size == 2 } }
        SystemClock.sleep(1500) // 等它把数据写进磁盘
    }
}

/** 第二段：从上一版更新上来，再把主要功能走一遍 */
@RunWith(JUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ReleaseCheck {
    @get:Rule val stop: TestRule = StopOnFailure()

    /** 走 App 里的更新：差异包下载、合成、装上。0.27 起不经过系统安装界面，之前的要点两下。用的是不是差异包，由电脑那边看服务日志 */
    @Test
    fun t03_应用内更新() {
        open(fresh = true)
        // 0.21 及以前：启动时连得慢一点，半分钟内都不再连，也不提示更新，只能重开。0.22 起会自己再连
        if (arg("old").startsWith("0.21.")) for (i in 1..2) {
            if (device.wait(Until.hasObject(By.text("下载并安装")), 8_000)) break
            open(fresh = true)
        }
        tap(tag("update-go"), By.text("下载并安装"))
        val (major, minor) = arg("old").split('.').map(String::toInt)
        if (major == 0 && minor < 27) {
            tap(By.res("android", "button1"), ms = 60_000)
            check("装上 ${arg("new")}", 60_000) { version() == arg("new") }
            tap(By.res("android", "button1")) // 系统说装好了，点「打开」
        } else {
            check("不用确认就装上 ${arg("new")}", 90_000) {
                assertFalse("弹出了系统安装界面", device.hasObject(By.pkg("com.android.packageinstaller")))
                version() == arg("new")
            }
            // smoke.ps1 收回了「显示在其他应用上层」，不会自己重新打开，留的是通知
            check("留下「已更新」通知") { "已更新到 ${arg("new")}" in sh("dumpsys notification --noredact") }
            open()
        }
        see(tag("home"))
    }

    @Test
    fun t04_升级后数据都在() {
        home()
        see(tag("hero-go"))
        for (name in listOf("短片一", "漫画", "测试长篇")) scrollTo(tag("home"), By.text(name))
        folder(MEDIA, "漫画")
        tap(tag("folder-continue"))
        assertEquals("3", see(tag("image-page")).text)
        folder(MEDIA, "小说")
        see(By.textContains("看到 "))
        folder(MEDIA, "歌曲")
        until("下载还在") { device.findObjects(tag("download-done")).takeIf { it.size == 2 } }
        // 从「已下载」进去，先只列下载好的，能改成显示全部
        go("downloads"); scrollTo(tag("downloads"), By.text("歌曲")); tap(By.text("歌曲"))
        see(tag("folder-saved")); see(By.text("第一首"))
        tap(By.text("显示全部")); gone(tag("folder-saved")); see(By.text("第一首"))
    }

    @Test
    fun t05_视频续播和下一个() {
        folder(MEDIA, "视频")
        // 点的就是播放条上那个时，App 直接接着放、不提示：先换成另一个，再点才走续播
        tap(video("短片二")); waitPlaying("短片二")
        device.pressBack(); see(tag("folder"))
        tap(video("短片一"))
        see(tag("video")); see(tag("video-resume"))
        val from = waitPlaying("短片一").positionMs
        assertTrue("从 $from 毫秒开始放，应该接着上次的 8 秒", from > 6_000)
        check("继续往下放") { (playing()?.positionMs ?: 0) > from + 2_000 }
        assertFalse(has(tag("video-error")))
        assertEquals("有外挂字幕", "短片一", waitPlaying("短片一").title.substringBefore(","))
        // 进度条要真的点得动、拖得动。它接不住时点击会落到画面上，把控制栏收起来
        dragSeekBar(0.6f, 0.6f)
        dragSeekBar(0.6f, 0.2f)
        // 双击右边快进一步（默认 10 秒）
        val was = playing()?.positionMs ?: 0
        tapFast(0.85f, 0.3f, 2)
        check("双击右边快进", 4_000) { (playing()?.positionMs ?: 0) >= was + 9_000 }
        // 正在放第一个：「上一个」从头放它，不跳到最后一个
        sh("cmd media_session dispatch previous")
        check("从头放第一个") { playing()?.let { "短片一" in it.title && it.positionMs < 6_000 } == true }
        sh("cmd media_session dispatch next")
        waitPlaying("短片二")
        // 不到 5 秒不记进度，下一步首页要接着看它
        check("短片二放到 7 秒") { (playing()?.positionMs ?: 0) > 7_000 }
        assertFalse(has(tag("video-error")))
        device.pressBack(); see(tag("folder"))
    }

    /** 在「短片一」（60 秒）的进度条上从 [from] 按到 [to]（0~1，一样就是点一下），看真的跳到了那里 */
    private fun dragSeekBar(from: Float, to: Float) {
        val bar = By.clazz("android.widget.SeekBar")
        // 控制栏过几秒会自己收起来：没看见就点一下画面叫出来
        val r = until("视频的进度条") { device.findObject(bar)?.visibleBounds ?: run { Phone.tapAt(0.5f, 0.3f); SystemClock.sleep(600); null } }
        fun x(f: Float) = (r.left + r.width() * f).toInt()
        if (from == to) device.click(x(to), r.centerY()) else device.swipe(x(from), r.centerY(), x(to), r.centerY(), 20)
        val want = (60_000 * to).toLong()
        check("跳到 $want 毫秒附近", 5_000) { (playing()?.positionMs ?: -1) in want - 1_500..want + 4_000 }
    }

    @Test
    fun t06_首页接着看() {
        home()
        see(tag("hero-go"))
        for (t in listOf("home-search", "home-downloads", "home-settings")) see(tag(t))
        tap(tag("hero-go"))
        see(tag("video")); assertFalse(has(tag("video-error")))
        device.pressBack()
        see(tag("home"))
        for (lib in listOf(MEDIA, SECRET)) scrollTo(tag("home"), library(lib))
    }

    @Test
    fun t07_音乐歌词和后台播放() {
        folder(MEDIA, "歌曲")
        tap(By.text("第一首"))
        waitPlaying("第一首")
        tap(tag("mini-player")); see(tag("song")); see(By.text("第一句歌词"))
        tap(tag("song-next"))
        waitPlaying("第二首")
        // 队列里移出一首，点「撤销」放回来
        tap(By.desc("播放队列")); see(tag("queue-remove"))
        val count = device.findObjects(tag("queue-remove")).size
        tap(tag("queue-remove"))
        check("移出一首") { device.findObjects(tag("queue-remove")).size == count - 1 }
        tap(tag("notice-action"))
        check("撤销后放回来") { device.findObjects(tag("queue-remove")).size == count }
        device.pressBack(); gone(tag("queue-remove"))
        // 从顶上往下拖，歌曲页收起来，歌接着放
        val x = device.displayWidth / 2
        device.swipe(x, device.displayHeight / 9, x, device.displayHeight * 6 / 10, 20)
        gone(tag("song")); see(tag("mini-player")); waitPlaying("第二首")
        device.pressHome()
        val at = waitPlaying("第二首").positionMs
        check("退到后台还在放") { playing()?.let { it.on && it.positionMs > at + 2_000 } == true }
        sh("cmd media_session dispatch pause")
        check("耳机按键能暂停") { playing()?.on == false }
    }

    @Test
    fun t08_漫画() {
        folder(MEDIA, "漫画")
        tap(tag("folder-continue"))
        see(By.res("image-page").text("3"))
        swipeNext(); see(By.res("image-page").text("4"))
        // 页码会比翻页动画先变；动画里点两侧，App 会当成点中间，所以等这张图停稳
        still("04.png")
        tapAt(0.92f); see(By.res("image-page").text("5"))
        device.pressBack()
        tap(tag("folder-continue")); see(By.res("image-page").text("5"))
        device.pressBack()
        // 误点了第一张：看到哪不能丢，点一下就回去
        tap(By.desc("01.png"), By.text("01.png")); see(By.res("image-page").text("1"))
        tap(tag("image-back")); see(By.res("image-page").text("5"))
        device.pressBack()
    }

    @Test
    fun t09_小说() {
        folder(MEDIA, "小说")
        tap(By.text("测试长篇")); see(tag("novel-page"))
        val start = page()
        tapAt(0.5f); tap(tag("novel-toc")); tap(By.textStartsWith("第5章"))
        see(By.res("novel-page").descContains("第5章"))
        tap(tag("novel-back"))
        check("跳走后能回到刚才看的地方") { page() == start }
        tapAt(0.5f); tap(tag("novel-toc")); tap(By.textStartsWith("第5章"))
        see(By.res("novel-page").descContains("第5章"))
        val before = page()
        tapAt(0.9f)
        check("点右边翻页") { page().let { it.isNotEmpty() && it != before } }
        // 拖到一半又往回拖：不翻
        SystemClock.sleep(900) // 等翻页动画放完
        val here = page()
        val y = device.displayHeight * 3 / 4
        val w = device.displayWidth
        device.swipe(arrayOf(Point(w * 9 / 10, y), Point(w * 3 / 10, y), Point(w * 8 / 10, y)), 15)
        SystemClock.sleep(1_000)
        check("拖过去又拖回来，还在这一页") { page() == here }
        // 连着点 5 下就是 5 页：往回慢慢点 5 下正好回到这里
        tapFast(0.9f, 0.5f, 5)
        SystemClock.sleep(1_500)
        assertNotEquals("连着点没翻页", here, page())
        repeat(5) { tapAt(0.1f); SystemClock.sleep(900) }
        check("连点 5 下翻 5 页") { page() == here }
        device.pressBack(); see(tag("folder"))
        tap(By.text("测试电子书"))
        see(By.res("novel-page").descContains("电子书的正文"))
        device.pressBack(); see(tag("folder"))
    }

    /** 眼前这页的字（两边的页也在界面里，只取在屏幕中间的） */
    private fun page(): String = device.findObjects(tag("novel-page")).firstOrNull { it.visibleBounds.contains(device.displayWidth / 2, device.displayHeight / 2) }?.contentDescription.orEmpty()

    /** 在同一个地方快速点 [times] 下，每下隔 120 毫秒：一般的点击要等界面停下，点不了这么快 */
    private fun tapFast(fx: Float, fy: Float, times: Int) {
        val x = device.displayWidth * fx
        val y = device.displayHeight * fy
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        repeat(times) {
            val at = SystemClock.uptimeMillis()
            for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val e = MotionEvent.obtain(at, SystemClock.uptimeMillis(), a, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                ui.injectInputEvent(e, true)
                e.recycle()
                SystemClock.sleep(if (a == MotionEvent.ACTION_DOWN) 40 else 80)
            }
        }
    }

    @Test
    fun t10_听书() {
        sh("settings put secure tts_default_synth app.remoteplayer.smoke")
        folder(MEDIA, "小说")
        tap(By.text("测试长篇")); see(tag("novel-page"))
        tapAt(0.5f); tap(tag("novel-listen"))
        waitPlaying("测试长篇", "novel-speech")
        val first = until("念出第一句") { device.findObject(tag("speech-text"))?.text?.takeIf { it.length > 3 && "准备" !in it } }
        check("念到下一句", 30_000) { device.findObject(tag("speech-text"))?.text?.let { it.isNotEmpty() && it != first } == true }
        // 听着的时候开关「接上折断的行」，要从念到的地方接着，不能从这一页开头重念
        var at = paragraph()
        repeat(2) {
            device.pressBack(); gone(tag("speech-text"))
            tapAt(0.5f); tap(tag("novel-more")); tap(tag("novel-join")); device.pressBack(); gone(tag("novel-join"))
            tapAt(0.5f); tap(tag("novel-listen"))
            val now = paragraph()
            assertTrue("开关接行后从第 $at 段退回到第 $now 段", now >= at)
            at = now
        }
        device.pressHome()
        SystemClock.sleep(3_000)
        waitPlaying("测试长篇", "novel-speech")
        open()
        tap(tag("speech-toggle"))
        check("暂停") { playing("novel-speech")?.on != true }
    }

    /** 正在念第几段（测试长篇每段第一句都写着「第几章的第几段」） */
    private fun paragraph(): Int = until("念到一段的第一句", 30_000) { device.findObject(tag("speech-text"))?.text?.let { Regex("章的第(\\d+)段").find(it) } }.groupValues[1].toInt()

    /** 看过私密的东西之后设为私密、锁上：首页、搜索、下载、通知、锁屏都不能再露出名字 */
    @Test
    fun t11_私密库锁上不露内容() {
        folder(SECRET)
        scrollTo(tag("folder"), video("机密视频")) // 上面有一排「新加的」，它在屏幕外
        tap(video("机密视频")); waitPlaying("机密视频")
        check("记下进度") { (playing()?.positionMs ?: 0) > 7_000 }
        device.pressBack(); see(tag("folder"))
        home(); scrollTo(tag("home"), By.text("机密视频"))

        scrollTo(tag("home"), library(SECRET)); longTap(library(SECRET)); tap(tag("library-private"))
        type(PIN, tag("pin-new")); type(PIN, tag("pin-again")); tap(tag("pin-save"))
        tap(tag("private-keep"))
        gone(tag("private-keep"))
        noSecret("刚设为私密")

        // 放着私密的歌时锁上
        go("private"); see(tag("private"))
        check("私密页防截屏") { "SECURE" in sh("dumpsys window windows").substringAfter("$PKG/$PKG.MainActivity", "").take(3000) }
        scrollTo(tag("private"), By.text(SECRET)); tap(By.text(SECRET)); tap(By.text("机密歌曲")); tap(By.text("机密一"))
        until("放私密的歌，系统里只写「私密内容」") { playing()?.takeIf { it.on && "机密" !in it.title && "私密内容" in it.title } }
        go("private"); tap(tag("private-lock"))
        see(tag("home"))
        noSecret("锁上以后")
        go("search"); type("机密", tag("search")); SystemClock.sleep(2_500)
        assertFalse("搜得到私密库的东西", Regex("机密(视频|歌曲|书)").containsMatchIn(words()))
        go("downloads"); see(tag("downloads")); assertFalse("机密" in words())
        assertFalse("通知里有私密库的名字", "机密" in sh("dumpsys notification --noredact").lines().filterNot { "smoke" in it }.joinToString("\n"))

        home(); scrollTo(tag("home"), tag("private-entry")); tap(tag("private-entry"))
        type("1357", tag("pin-enter")); tap(tag("pin-go"))
        see(By.textStartsWith("密码不对")); assertFalse(has(tag("private")))
        type(PIN, tag("pin-enter")); tap(tag("pin-go"))
        see(tag("private")); see(By.text("机密视频"))
        // 三个标签一次只显示一个列表
        tap(By.text("最近")); see(By.text("机密歌曲")); see(By.text("机密视频"))
        tap(By.text("书架")); gone(By.text("机密视频"))
        tap(By.text("继续")); see(By.text("机密视频"))
        tap(tag("private-lock")); see(tag("home"))
        sh("cmd media_session dispatch pause")
    }

    private fun noSecret(at: String) {
        home(); toTop() // 首页会停在上次翻到的地方，要从头看到尾
        repeat(6) {
            val w = words()
            assertFalse("$at，首页上还有私密库的东西", "机密" in w || SECRET in w)
            swipeUp()
        }
        assertFalse("$at，系统里还写着私密库的名字", "机密" in playing()?.title.orEmpty())
    }

    /** 下到一半暂停再继续，然后断网、进程被杀，网络回来后不打开 App 也接着下完，内容一点不差 */
    @Test
    fun t12_下载断网续传() {
        folder(MEDIA, "大文件")
        tap(tag("folder-download")); tap(tag("download-go"))
        until("开始下") { size(".part").takeIf { it > 1_000_000 } }
        go("downloads"); tap(tag("downloads-pause")); see(tag("downloads-resume"))
        val paused = size(".part")
        assertTrue("暂停时已经下完了；把大文件再做大一点", paused in 1..<arg("bigSize").toLong())
        SystemClock.sleep(1_500)
        assertEquals("暂停后还在下", paused, size(".part"))
        tap(tag("downloads-resume"))
        check("继续后接着下") { size(".part") > paused }
        // App 攒 0.8 秒才写盘；这之前强杀，重开后还是「暂停」，测不出续传
        check("「继续」写进磁盘") { sh("su 0 cat /data/data/$PKG/no_backup/downloads.json").let { "大文件.wav" in it && "PAUSED" !in it } }
        airplane(true)
        val half = size(".part")
        assertTrue("断网时已经下完了，测不出续传；把大文件再做大一点", half in 1..<arg("bigSize").toLong())
        device.pressHome()
        sh("su 0 kill -9 ${Phone.pid()}")
        SystemClock.sleep(1_000)
        airplane(false)
        until("自己接着下完", 90_000) { size("").takeIf { it == arg("bigSize").toLong() } }
        assertEquals(arg("bigMd5"), sh("su 0 md5sum ${path("")}").substringBefore(' '))
        folder(MEDIA, "大文件"); see(tag("download-done"))
    }

    private fun path(end: String) = sh("su 0 find /data/data/$PKG/no_backup/downloads -size +900k -name *.wav$end").trim().lineSequence().first()
    private fun size(end: String): Long = path(end).takeIf { it.isNotEmpty() }?.let { sh("su 0 stat -c %s $it").trim().toLongOrNull() } ?: 0

    @Test
    fun t13_断网和重新连上() {
        folder(MEDIA)
        airplane(true)
        try {
            go("home"); see(tag("home"))
            folder(MEDIA, "歌曲"); see(tag("folder-offline"))
            tap(By.text("第一首")); waitPlaying("第一首")
            sh("cmd media_session dispatch pause")
        } finally { airplane(false) }
        gone(tag("folder-offline"), 45_000)
        folder(MEDIA); see(By.text("视频")); see(By.text("漫画"))
    }

    /** 下载到一半全部删除：文件要删干净，过一会儿也不能又冒出来 */
    @Test
    fun t14_下载中删除() {
        if (files().isNotEmpty()) clearDownloads() // 连跑时上一遍已经删光了
        folder(MEDIA, "大文件")
        tap(tag("folder-download")); tap(tag("download-go"))
        // 刚开始下就进「已下载」：按钮一出来就在原位，不能过一会儿又被挤下去，不然会点空
        go("downloads")
        fun clearAt() = see(tag("downloads-clear")).visibleBounds.top
        val at = clearAt()
        SystemClock.sleep(1_500)
        assertEquals("「删除全部下载」自己挪了位置", at, clearAt())
        until("开始下") { size(".part").takeIf { it > 1_000_000 } }
        clearDownloads()
        SystemClock.sleep(3_000)
        assertEquals("删掉以后又有文件了", "", files())
        assertFalse(has(tag("downloads-clear")))
        folder(MEDIA, "大文件"); see(tag("folder-download")); assertFalse(has(tag("download-done")))
    }

    private fun clearDownloads() {
        go("downloads")
        scrollTo(tag("downloads"), tag("downloads-clear")); tap(tag("downloads-clear")); tap(By.text("全部删除"))
        check("文件删干净") { files().isEmpty() }
    }

    /** 手机上下载的媒体文件，包括没下完的 */
    private fun files() = sh("su 0 find /data/data/$PKG/no_backup/downloads -type f -size +50k").trim()

    /** 3000 张图的文件夹，一路快速滑下去再停住，眼前的缩略图要马上出来，不用等前面滑过的；再连着翻 40 张 */
    @Test
    fun t15_图多时快速滑动() {
        folder(MEDIA, "很多图")
        check("第一屏的缩略图") { Phone.share(PINK) > 0.2 }
        repeat(12) { Phone.fling() }
        SystemClock.sleep(500)
        check("停下后眼前的缩略图", 5_000) { Phone.share(PINK) > 0.2 }
        tap(By.textContains(".jpg"), By.descContains(".jpg"))
        fun at() = see(tag("image-page")).text.toInt()
        val from = at()
        // 一张停稳就翻下一张；动画里再滑，两次会合成一次
        for (i in 1..40) { swipeNext(); still("%04d.jpg".format(from + i)) }
        check("翻到第 ${from + 40} 张") { at() == from + 40 }
        check("这张图出来了", 5_000) { Phone.share(PINK) > 0.2 }
    }

    /** 手机装好以后电脑才往库里放了一集：卡片上写着，放过就没有了 */
    @Test
    fun t16_新加的() {
        val card = library(RANDOM).hasDescendant(By.textContains("新加 1 个"))
        home(); scrollTo(tag("home"), library(RANDOM)); see(card)
        folder(RANDOM); see(tag("fresh"))
        tap(By.textContains("甲剧")); see(tag("video")); waitPlaying("第3集")
        device.pressBack(); see(tag("folder")); gone(tag("fresh"))
        home(); scrollTo(tag("home"), library(RANDOM)); gone(card)
    }

    /** 连同子文件夹随机：视频、音乐、图片都要真的放起来、打开 */
    @Test
    fun t17_跨文件夹随机() {
        folder(RANDOM, "专辑")
        val first = randomSong(); val second = randomSong()
        assertNotEquals("连点两次挑到同一张", first, second)
        // 全部打乱：一直点下一个，两张专辑的歌都会放到
        tap(tag("random-all")); SystemClock.sleep(1_500)
        val heard = mutableSetOf<String>()
        until("两张专辑都放到") {
            playing()?.takeIf { it.on }?.title?.let { t -> Regex("[甲乙]专辑").find(t)?.let { heard += it.value } }
            if (heard.size == 2) true else { sh("cmd media_session dispatch next"); SystemClock.sleep(700); null }
        }
        sh("cmd media_session dispatch pause")
        // 有好几类时先问放哪一类
        folder(RANDOM)
        tap(tag("random-series")); tap(By.text("视频"))
        see(tag("video")); waitPlaying("第1集"); assertFalse(has(tag("video-error")))
        device.pressBack(); see(tag("folder"))
        tap(By.text("漫画集")); see(By.text("甲本")); tap(tag("random-all"))
        assertEquals("1", see(tag("image-page")).text)
        device.pressBack(); see(tag("folder"))
    }

    /** 点「随机一个系列」，从那张专辑的第一首放起。返回是哪张 */
    private fun randomSong(): String {
        val was = playing()?.title.orEmpty()
        tap(tag("random-series"))
        val t = until("从一张专辑的第一首放起") { playing()?.takeIf { it.on && it.title != was && "专辑1" in it.title }?.title }
        return Regex("[甲乙]专辑").find(t)!!.value
    }

    @Test
    fun t18_排序() {
        folder(RANDOM, "专辑")
        order("一开始", "乙", "甲")
        sortBy("按拼音"); order("按拼音", "甲", "乙")
        folder(RANDOM, "专辑"); order("退出再进来还是按拼音", "甲", "乙")
        sortBy("按添加时间"); order("新的在前", "乙", "甲")
        tap(By.desc("排序和显示")); tap(By.text("旧的在前")); device.pressBack(); order("旧的在前", "甲", "乙")
        sortBy("按文件名"); order("换回文件名", "乙", "甲")
    }

    /** 模拟器的系统是英文，前面每一步都按中文找字，已经测到「更新后保持中文」。这里在 App 里换成英文，再从系统设置里换回来，歌照常在放 */
    @Test
    fun t19_换语言() {
        folder(MEDIA, "歌曲"); tap(By.text("第一首")); waitPlaying("第一首")
        go("settings"); scrollTo(By.pkg(PKG), By.text("语言 / Language")); tap(By.text("语言 / Language")); tap(By.text("English"))
        check("系统里记下英文") { "[en]" in locales() }
        home(); go("settings"); scrollTo(By.pkg(PKG), By.text("Language")); see(By.text("English"))
        // 播放条上的歌名本来就是中文
        val left = Regex("text=\"([^\"]*[\\u4e00-\\u9fff][^\"]*)\"").findAll(words()).map { it.groupValues[1] }.filterNot { "第一" in it }.toList()
        assertTrue("英文的设置页里还有中文：$left", left.isEmpty())
        waitPlaying("第一首")
        sh("cmd locale set-app-locales $PKG --locales zh-CN")
        home(); go("settings"); scrollTo(By.pkg(PKG), By.text("语言 / Language")); see(By.text("简体中文"))
        waitPlaying("第一首"); sh("cmd media_session dispatch pause")
    }

    private fun locales() = sh("cmd locale get-app-locales $PKG")

    private fun sortBy(name: String) { tap(By.desc("排序和显示")); tap(By.text(name)); gone(By.text("排序和显示")) }

    private fun order(what: String, a: String, b: String) = check("$what：$a 在 $b 前面") {
        fun top(s: String) = device.findObject(By.text("${s}专辑"))?.visibleBounds?.top
        val x = top(a); val y = top(b); x != null && y != null && x < y
    }

    private companion object { const val PINK = 0xFF00C0 }
}

/** 这张图已经停在屏幕正中，翻页动画放完了 */
private fun still(name: String) = check("$name 停稳") { device.findObject(By.desc(name))?.visibleBounds?.let { it.left == 0 && it.right == device.displayWidth } == true }
