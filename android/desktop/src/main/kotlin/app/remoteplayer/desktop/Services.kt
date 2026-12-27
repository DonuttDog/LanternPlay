package app.remoteplayer.desktop

import app.remoteplayer.data.Folders
import app.remoteplayer.data.FreshFeed
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.PrivateActions
import app.remoteplayer.desktop.net.LocalApi
import app.remoteplayer.desktop.net.isExternal
import app.remoteplayer.desktop.playback.Playback
import app.remoteplayer.desktop.playback.desktopEvents
import app.remoteplayer.desktop.storage.DesktopPrivateHost
import app.remoteplayer.desktop.storage.DesktopStore
import app.remoteplayer.i18n.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.Locale

/**
 * 装配：把连服务、存盘、播放、私密操作接起来，不碰界面，和手机的 App 一样。
 * 播放器要知道的三件事由界面给：播放页开着没有，能不能打开它看画面，打开它。
 */
class Services(pageOpen: () -> Boolean, canShowPicture: () -> Boolean, showPicture: () -> Unit, val store: DesktopStore = DesktopStore()) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val api = LocalApi()

    init { applyLanguage() }

    /** 按存的选择换界面语言 */
    fun applyLanguage() {
        Lang.tag = Lang.resolve(store.data.value.language, Locale.getDefault(Locale.Category.DISPLAY).toLanguageTag())
    }
    val privacy get() = store.privacy
    /** 「新加的」。不在库里的文件没有；私密库的不问，打开了什么也不告诉服务 */
    val fresh = FreshFeed(api, { store.rules.records(music = it == MediaType.AUDIO) }) { !it.isExternal && !store.privacy.isPrivate(it.key) }
    /** 列出文件夹，照用户选的排序 */
    val folders = Folders({ store.data.value.sortOf(it) }, read = api::list)
    /** 「打开了」「放完了」都告诉它 */
    val events = desktopEvents(folders, store, scope, fresh::opened)
    val playback = Playback(api, store, scope, events, pageOpen, canShowPicture, showPicture)
    /** 设为私密、取消、改私密库的开关、移除库 */
    val privateActions = PrivateActions(privacy, store.records, DesktopPrivateHost(playback::saveQueue, playback::dropLibrary, playback::stopRecording))

    fun shutdown() {
        playback.release()
        store.flush()
    }
}
