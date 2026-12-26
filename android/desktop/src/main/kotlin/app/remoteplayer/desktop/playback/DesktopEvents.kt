package app.remoteplayer.desktop.playback

import app.remoteplayer.data.Folders
import app.remoteplayer.data.MediaEvents
import app.remoteplayer.data.MediaEventsHost
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.NextEpisode
import app.remoteplayer.data.Root
import app.remoteplayer.desktop.net.isExternal
import app.remoteplayer.desktop.storage.DesktopStore
import kotlinx.coroutines.CoroutineScope

/** 电脑上的「打开了」「放完了」。[notFresh]：这个文件不再是「新加的」 */
fun desktopEvents(folders: Folders, store: DesktopStore, scope: CoroutineScope, notFresh: (Root, String) -> Unit = { _, _ -> }): MediaEvents {
    val next = NextEpisode(scope, store.records) { root, folder ->
        // 不经过媒体库直接打开的，不知道旁边还有什么
        if (root.isExternal) null else runCatching { folders.list(root, folder) }.getOrNull()
    }
    val host = object : MediaEventsHost {
        override fun addRecent(root: Root, path: String, name: String, type: MediaType) = store.addRecent(root, path, name)
    }
    return MediaEvents(store.records, store.rules, next, host, notFresh)
}
