package app.remoteplayer.smoke

import android.os.SystemClock
import androidx.test.uiautomator.By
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
import app.remoteplayer.smoke.Phone.swipeNext
import app.remoteplayer.smoke.Phone.swipeUp
import app.remoteplayer.smoke.Phone.tag
import app.remoteplayer.smoke.Phone.tap
import app.remoteplayer.smoke.Phone.toTop
import app.remoteplayer.smoke.Phone.type
import app.remoteplayer.smoke.Phone.until
import app.remoteplayer.smoke.Phone.video
import app.remoteplayer.smoke.Phone.waitPlaying
import app.remoteplayer.smoke.Phone.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.junit.runners.MethodSorters

// smoke.ps1 -Rollback 用：旧版留下数据 → 升级 → 退回旧代码，每一步都用 [RollbackLook] 看一遍界面，数据文件由脚本逐项比

private const val PIN = "2468"
private const val PRIVACY = "settings?page=privacy"
private const val CAPTURE = "截屏和录屏"
private const val THUMBS = "私密页里显示缩略图和封面"

/** 接在 [OldVersion] 后面，仍在旧版上：收藏、看完、排序、私密库和它的开关 */
@RunWith(JUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RollbackOld {
    @get:Rule val stop: TestRule = StopOnFailure()

    @Test
    fun t21_旧版收藏和看完() {
        open()
        favorite("测试影音", "歌曲")
        folder("测试影音", "视频")
        tap(video("短片二")); waitPlaying("短片二")
        // 跳到快放完的地方，让它自己放完：列表里要写「看过」
        val bar = By.clazz("android.widget.SeekBar")
        val r = until("视频的进度条") { device.findObject(bar)?.visibleBounds ?: run { Phone.tapAt(0.5f, 0.3f); SystemClock.sleep(600); null } }
        device.click(r.left + r.width() * 92 / 100, r.centerY())
        check("放完") { playing()?.on != true }
        SystemClock.sleep(1_000)
        go("home"); folder("测试影音", "视频"); see(By.textContains("看过"))
        folder("测试随机", "专辑")
        tap(By.desc("排序和显示")); tap(By.text("按拼音")); gone(By.text("排序和显示"))
    }

    @Test
    fun t22_旧版设私密库() {
        favorite("测试私密", "机密歌曲")
        folder("测试私密")
        tap(video("机密视频")); waitPlaying("机密视频")
        check("记下进度") { (playing()?.positionMs ?: 0) > 8_000 }
        device.pressBack(); see(tag("folder"))
        home(); scrollTo(tag("home"), library("测试私密")); longTap(library("测试私密")); tap(tag("library-private"))
        type(PIN, tag("pin-new")); type(PIN, tag("pin-again")); tap(tag("pin-save"))
        tap(tag("private-keep")); gone(tag("private-keep"))
        // 开关各改一个：默认关的打开，默认开的关掉
        go(PRIVACY)
        assertFalse(switch(CAPTURE).isChecked); tapSwitch(CAPTURE)
        assertTrue(switch(THUMBS).isChecked); tapSwitch(THUMBS)
        SystemClock.sleep(2_500) // 等它把数据写进磁盘
    }

    private fun favorite(lib: String, name: String) {
        folder(lib, name)
        tap(By.desc("收藏文件夹")); see(By.desc("取消收藏"))
    }
}

/** 只看不改：旧版、升级后、退回旧代码后各跑一遍，三遍要看到一样的 */
@RunWith(JUnit4::class)
class RollbackLook {
    @get:Rule val stop: TestRule = StopOnFailure()

    @Test
    fun t31_数据都在() {
        open(fresh = true)
        home(); see(tag("hero-go"))
        for (name in listOf("短片一", "漫画", "测试长篇", "歌曲")) scrollTo(tag("home"), By.text(name))
        toTop()
        repeat(6) { val w = words(); assertFalse("锁着，首页上却有私密库的东西", "机密" in w || "测试私密" in w); swipeUp() }

        folder("测试影音", "歌曲"); see(By.desc("取消收藏"))
        until("下载还在") { device.findObjects(tag("download-done")).takeIf { it.size == 2 } }
        folder("测试影音", "视频"); see(By.textContains("看过"))
        folder("测试影音", "漫画"); see(tag("folder-continue"))
        folder("测试影音", "小说"); see(By.textContains("看到 "))
        folder("测试随机", "专辑")
        check("还是按拼音排") { top("甲专辑") < top("乙专辑") }

        home(); scrollTo(tag("home"), tag("private-entry")); tap(tag("private-entry"))
        type(PIN, tag("pin-enter")); tap(tag("pin-go"))
        see(tag("private")); see(By.text("机密视频"))
        scrollTo(tag("private"), By.text("收藏")); scrollTo(tag("private"), By.text("机密歌曲"))
        go(PRIVACY)
        assertTrue("「$CAPTURE」原来是开的", switch(CAPTURE).isChecked)
        assertFalse("「$THUMBS」原来是关的", switch(THUMBS).isChecked)
        go("private"); tap(tag("private-lock")); see(tag("home"))
        SystemClock.sleep(2_500)
    }

    private fun top(s: String) = until(s) { device.findObject(By.text(s))?.visibleBounds?.top }
}

/** 升级以后在新版里再记一些：数据文件由新版重写过，退回旧代码才算真的测到 */
@RunWith(JUnit4::class)
class RollbackNew {
    @get:Rule val stop: TestRule = StopOnFailure()

    @Test
    fun t41_新版再记一些() {
        open(fresh = true)
        folder("测试影音", "小说"); tap(By.desc("收藏文件夹")); see(By.desc("取消收藏"))
        folder("测试影音", "视频")
        tap(video("短片一")); see(tag("video"))
        val from = waitPlaying("短片一").positionMs
        assertTrue("升级后从 $from 毫秒开始放，应该接着上次的", from > 6_000)
        check("又放了 8 秒") { (playing()?.positionMs ?: 0) > from + 8_000 }
        device.pressBack(); see(tag("folder"))
        folder("测试影音", "漫画"); tap(tag("folder-continue"))
        assertEquals("3", see(tag("image-page")).text)
        swipeNext(); see(By.res("image-page").text("4"))
        device.pressBack(); see(tag("folder"))
        SystemClock.sleep(2_500)
    }
}

/** 设置里写着 [title] 的那一行的开关；不在眼前就往下翻 */
private fun switch(title: String) = until("「$title」的开关", 30_000) {
    val y = device.findObject(By.text(title))?.visibleBounds?.centerY()
    device.findObjects(By.checkable(true)).firstOrNull { y != null && y in it.visibleBounds.top - 60..it.visibleBounds.bottom + 60 }
        ?: run { swipeUp(); null }
}

private fun tapSwitch(title: String) {
    val was = switch(title).isChecked
    tap(By.text(title))
    if (has(tag("pin-enter"))) { type(PIN, tag("pin-enter")); tap(tag("pin-go")) }
    check("「$title」变了") { switch(title).isChecked != was }
}
