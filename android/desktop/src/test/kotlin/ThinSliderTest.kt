import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.remoteplayer.desktop.ui.components.SeekSlider
import app.remoteplayer.desktop.ui.components.VolumeSlider
import app.remoteplayer.ui.ThinSlider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真的把鼠标和手指按到滑块上。滑块画得出来不等于接得住：0.22.0 里它看着有 44dp 高，
 * 能点的高度却是 0，鼠标点不动，手机上点到的是后面的画面。手机和电脑用的是同一个滑块。
 */
class ThinSliderTest {
    private val got = mutableListOf<Float>()
    private var done = 0
    private var behind = 0

    /** 宽 200、贴着顶边的滑块，后面垫一层会接点击和横滑的画面，和视频页一样 */
    private fun scene(body: @Composable () -> Unit = { ThinSlider(0f, { got += it }, onValueChangeFinished = { done++ }) }, act: ImageComposeScene.() -> Unit) {
        val s = ImageComposeScene(200, 100) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { behind++ } }
                        .pointerInput(Unit) { detectHorizontalDragGestures { _, _ -> behind++ } },
                )
                body()
            }
        }
        try { s.render(0); s.act() } finally { s.close() }
    }

    private var clock = 0L
    private fun ImageComposeScene.send(type: PointerEventType, x: Float, y: Float, by: PointerType, down: Boolean) {
        clock += 20
        sendPointerEvent(
            type, Offset(x, y), timeMillis = clock, type = by, buttons = PointerButtons(isPrimaryPressed = down),
            button = if (type == PointerEventType.Move) null else PointerButton.Primary,
        )
        render(clock * 1_000_000)
    }

    /** 从 [from] 按下，拖到 [to]（不给就是点一下），再松开 */
    private fun ImageComposeScene.press(by: PointerType, y: Float, from: Float, to: Float = from) {
        if (by == PointerType.Mouse) send(PointerEventType.Move, from, y, by, false)
        send(PointerEventType.Press, from, y, by, true)
        if (to != from) for (i in 1..10) send(PointerEventType.Move, from + (to - from) * i / 10, y, by, true)
        send(PointerEventType.Release, to, y, by, false)
    }

    private fun check(by: PointerType, y: Float, from: Float, to: Float = from) {
        got.clear(); done = 0; behind = 0
        scene { press(by, y, from, to) }
        assertTrue("$by 在高 $y 处从 $from 到 $to，滑块没反应", got.isNotEmpty())
        assertEquals((to - 6) / 188f, got.last(), 0.01f)
        assertEquals("松手要收尾一次", 1, done)
        assertEquals("不能落到后面的画面上", 0, behind)
    }

    @Test fun clickAnywhereInItsHeight() {
        for (by in listOf(PointerType.Mouse, PointerType.Touch)) for (y in listOf(2f, 12f, 22f, 32f, 42f)) check(by, y, 150f)
    }

    @Test fun dragFollows() {
        for (by in listOf(PointerType.Mouse, PointerType.Touch)) for (y in listOf(4f, 22f, 40f)) {
            check(by, y, 40f, 160f)
            check(by, y, 160f, 40f)
        }
    }

    /** 电脑上的每种用法：音量条不给高度，进度条给了 14 或 28 */
    @Test fun desktopBarsAnswerTheMouse() {
        var volume = -1
        scene({ VolumeSlider(0, Modifier.width(100.dp)) { volume = it } }) { press(PointerType.Mouse, 10f, 50f) }
        assertEquals(65, volume)
        scene({ VolumeSlider(0, Modifier.width(100.dp).padding(end = 8.dp)) { volume = it } }) { press(PointerType.Mouse, 30f, 10f, 86f) }
        assertEquals(130, volume)
        for (h in listOf(14, 28)) {
            var at = -1L
            scene({ SeekSlider(0, 1000, Modifier.fillMaxWidth().height(h.dp)) { at = it } }) { press(PointerType.Mouse, h - 2f, 100f) }
            assertEquals("高 $h 的进度条", 500L, at)
        }
    }

    /** 给了更高或更矮的地方时按给的来，不撑开别的东西 */
    @Test fun keepsTheHeightItIsGiven() {
        scene({ Column { ThinSlider(0f, { got += it }, Modifier.height(20.dp)); Box(Modifier.fillMaxWidth().height(20.dp).pointerInput(Unit) { detectTapGestures { done++ } }) } }) {
            press(PointerType.Mouse, 30f, 100f)
        }
        assertEquals(0, got.size)
        assertEquals(1, done)
    }
}
