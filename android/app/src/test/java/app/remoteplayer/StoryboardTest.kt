package app.remoteplayer

import app.remoteplayer.storage.withOffset
import app.remoteplayer.video.StoryboardInfo
import app.remoteplayer.video.StoryboardMath
import app.remoteplayer.video.Tile
import org.junit.Assert.assertEquals
import org.junit.Test

class StoryboardTest {
    // 每 10 秒一帧，5×5 一张图，共 60 帧（3 张图）
    private val info = StoryboardInfo(interval = 10.0, cols = 5, rows = 5, tileW = 160, tileH = 90, count = 60, images = 3)

    @Test fun firstFrame() = assertEquals(Tile(0, 0, 0, 0), StoryboardMath.locate(info, 0))

    @Test fun negativeClampsToStart() = assertEquals(Tile(0, 0, 0, 0), StoryboardMath.locate(info, -5000))

    @Test fun middleOfFirstImage() = assertEquals(Tile(7, 0, 2, 1), StoryboardMath.locate(info, 75_000))

    @Test fun lastTileOfFirstImage() = assertEquals(Tile(24, 0, 4, 4), StoryboardMath.locate(info, 249_999))

    @Test fun crossesToNextImage() = assertEquals(Tile(25, 1, 0, 0), StoryboardMath.locate(info, 250_000))

    @Test fun lastFrame() = assertEquals(Tile(59, 2, 4, 1), StoryboardMath.locate(info, 599_000))

    @Test fun pastEndClampsToLastFrame() = assertEquals(Tile(59, 2, 4, 1), StoryboardMath.locate(info, 10_000_000))

    @Test fun fractionalInterval() {
        val i = info.copy(interval = 2.5)
        assertEquals(4, StoryboardMath.locate(i, 10_000).frame)
        assertEquals(3, StoryboardMath.locate(i, 9_999).frame)
    }

    @Test fun subOffsetZeroRemovesEntry() {
        val m = withOffset(mapOf("a.mkv" to 500L), "a.mkv", 0)
        assertEquals(emptyMap<String, Long>(), m)
    }

    @Test fun subOffsetStoresPerVideo() {
        val m = withOffset(withOffset(emptyMap(), "a.mkv", 500), "b.mp4", -200)
        assertEquals(mapOf("a.mkv" to 500L, "b.mp4" to -200L), m)
    }
}
