import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import app.remoteplayer.ui.freshState
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 卡片、大图换成另一样东西时，不能还显示上一样的画面。0.21.0 里把库设为私密，它的画面会留在首页，挂在补位的库名下 */
@OptIn(ExperimentalComposeUiApi::class)
class FreshPictureTest {
    @Test fun nothingOfTheOldOneStays() {
        var lib by mutableStateOf("私密")
        val shown = mutableListOf<Pair<String, String?>>()
        val s = ImageComposeScene(10, 10) {
            // 第二个库一直读不到：最容易露出旧画面的情况
            val picture by freshState<String?>(null, lib) { if (lib == "私密") value = "私密的画面" else awaitCancellation() }
            shown += lib to picture
        }
        fun frames() = repeat(20) { Snapshot.sendApplyNotifications(); s.render(it * 16_000_000L); Thread.sleep(5) }
        frames()
        assertEquals("私密" to "私密的画面", shown.last())
        lib = "普通"
        frames()
        s.close()
        assertEquals("普通" to null, shown.last())
        assertFalse("一帧都不能露", shown.any { it.first == "普通" && it.second != null })
    }
}
