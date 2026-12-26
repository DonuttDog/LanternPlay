package app.remoteplayer.playback

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.Root
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicLong

/** 队列里的一项。同一个文件可以加入多次，用 [uid] 区分 */
data class QueueItem(val root: Root, val file: FileEntry, val uid: Long = counter.incrementAndGet()) {
    val isVideo: Boolean get() = file.isVideo
    val title: String get() = file.title
    /** 歌词偏移、字幕延迟等按文件记的设置用的键 */
    val itemKey: String get() = root.itemKey(file.path)

    private companion object { val counter = AtomicLong() }
}

/** 上次的播放队列里的一项，存盘用 */
@Serializable
data class SavedItem(val root: Root, val file: FileEntry)
