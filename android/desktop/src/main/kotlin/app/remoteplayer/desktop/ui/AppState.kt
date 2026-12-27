package app.remoteplayer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.remoteplayer.data.FileEntry
import app.remoteplayer.desktop.Services
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.Root
import app.remoteplayer.data.only
import app.remoteplayer.desktop.net.ApiException
import app.remoteplayer.desktop.net.External
import app.remoteplayer.desktop.net.isExternal
import app.remoteplayer.desktop.ui.components.Images
import app.remoteplayer.desktop.ui.settings.relativeTo
import app.remoteplayer.desktop.ui.video.PictureControl
import app.remoteplayer.desktop.win.HotAction
import app.remoteplayer.desktop.win.Shell
import app.remoteplayer.i18n.*
import app.remoteplayer.util.Format
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.Notice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 界面上各处共用的：打开东西、问密码、提示、桌面歌词开关。页面切换在 [nav]，不画界面的部分在 [Services] 里接好 */
class AppState(val nav: Navigator, private val services: Services) {
    val scope get() = services.scope
    val api get() = services.api
    val store get() = services.store
    val privacy get() = services.privacy
    val fresh get() = services.fresh
    val folders get() = services.folders
    val events get() = services.events
    val playback get() = services.playback
    val privateActions get() = services.privateActions
    /** 看画面时的快捷操作和提示 */
    val picture = PictureControl(this)

    /** 正在问「关闭窗口时怎么办」 */
    var askClose by mutableStateOf(false)
    /** 正在要求输入密码；解锁后做里面的事 */
    var unlockThen by mutableStateOf<(() -> Unit)?>(null)
    var showShortcuts by mutableStateOf(false)
    /** 拖进来的文件夹，等设置页弹出「添加媒体库」 */
    var folderToAdd by mutableStateOf<java.io.File?>(null)
    /** 桌面歌词此刻是否真的在显示；全屏时用户用快捷键要求显示 */
    var lyricsShowing by mutableStateOf(false)
    var lyricsForced by mutableStateOf(false)

    /** 本次打开播放器是否已经试过启动服务、是否正在等它起来 */
    var triedServer = false
    var serverStarting by mutableStateOf(false)

    /** 当前页面的快捷键处理（视频页设置），返回 true 表示已处理 */
    var keyHandler: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null

    val hotkeys = app.remoteplayer.desktop.win.Hotkeys { a ->
        when (a) {
            HotAction.LYRICS -> toggleLyrics()
            HotAction.LYRICS_LOCK -> toggleLyricsLock()
            HotAction.PLAY -> playback.togglePause()
            HotAction.PREV -> playback.previous()
            HotAction.NEXT -> playback.next()
            HotAction.VOL_UP -> volumeBy(5)
            HotAction.VOL_DOWN -> volumeBy(-5)
            HotAction.SHOW -> showRequests++
            HotAction.PANIC -> panic()
        }
    }
    init {
        // 「打开方式」登记过的，新版本支持了更多类型时自动补上
        scope.launch(Dispatchers.IO) {
            if (store.data.value.openWith < Shell.OPEN_WITH_VERSION && Shell.openWithRegistered() && Shell.registerOpenWith()) store.update { it.copy(openWith = Shell.OPEN_WITH_VERSION) }
        }
        // 新版本已经放在旁边：提醒一下关掉再开就是新版
        scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(3000)
            Shell.stagedVersion()?.let { toast(tr(MR.strings.player_is_ready_close_the_player_and, it)) }
        }
    }

    val hotkeyFailures get() = hotkeys.failed
    /** +1 = 请把窗口放到最前 */
    var showRequests by mutableStateOf(0)

    private val _toasts = MutableSharedFlow<Notice>(extraBufferCapacity = 8)
    val toasts: SharedFlow<Notice> = _toasts.asSharedFlow()

    init {
        scope.launch { playback.messages.collect { toast(it) } }
    }

    /** 视频页上底部提示会挡住控制栏，改显示在画面左上角 */
    fun toast(msg: String) = toast(Notice(msg))
    fun toast(n: Notice) { if (showingPicture) picture.flash(n) else _toasts.tryEmit(n) }

    /** 播放页上正显示着视频画面 */
    private val showingPicture: Boolean get() = nav.screen == Screen.Player && playback.current?.isVideo == true

    fun volumeBy(d: Int) = if (showingPicture) picture.volumeBy(d) else playback.setVolume(store.data.value.volume + d)

    /** 快捷键 / 按钮：显示或隐藏桌面歌词。因全屏而藏起来时，按一下是「现在就要看」 */
    fun toggleLyrics() {
        val on = store.data.value.desk.enabled
        if (on && !lyricsShowing && !lyricsForced && playback.isPlaying) { lyricsForced = true; return }
        lyricsForced = !on
        store.update { it.copy(desk = it.desk.copy(enabled = !on, locked = true)) }
        if (!on && playback.current?.isVideo == true) toast(tr(MR.strings.desktop_lyrics_show_when_a_song_is))
    }

    /** 换界面语言（见 Lang.choices）。右键「打开方式」里的名字跟着改 */
    fun setLanguage(choice: String) {
        store.update { it.copy(language = choice) }
        services.applyLanguage()
        if (Shell.openWithRegistered()) scope.launch(Dispatchers.IO) { Shell.registerOpenWith() }
    }

    /** 解锁桌面歌词来移动它，或锁回去 */
    fun toggleLyricsLock() = store.update {
        it.copy(desk = if (!it.desk.enabled) it.desk.copy(enabled = true, locked = false) else it.desk.copy(locked = !it.desk.locked))
    }

    /** 需要看到私密库时：没锁直接做，锁着先问密码 */
    fun requireUnlock(then: () -> Unit) { if (privacy.now.unlocked) then() else unlockThen = then }

    /**
     * 打开这个东西之前要不要先输密码：私密库里的，以及从资源管理器、拖放、命令行打开但位于私密库文件夹里的。
     * 所有打开入口（单个文件、多个文件、--play、本机服务连不上时的兜底）都要经过这里。
     */
    fun needsUnlock(root: Root, path: String = "") = privacy.now.hidden(root.key, path)

    /** 这个页面显示的是不是私密的：锁着时不能看，截屏时要挡住 */
    fun isPrivate(s: Screen): Boolean = when (s) {
        Screen.Private -> true
        is Screen.Novel -> privacy.isPrivateItem(s.root, s.path)
        is Screen.Image -> privacy.isPrivate(s.root.key) || s.files.any { privacy.isPrivateItem(s.root, it.path) } // 拖进来的图片也可能在私密库的文件夹里
        else -> s.library?.let { privacy.isPrivate(it.key) } == true
    }

    /** 进私密库专页：锁着先问密码。首页的卡片和长按标题都走这里 */
    fun openPrivate() = requireUnlock { nav.open(Screen.Private) }

    /** 打开前把关：需要就先问密码，通过后再做 */
    fun guardOpen(root: Root, path: String = "", then: () -> Unit) = if (needsUnlock(root, path)) requireUnlock(then) else then()

    /** 正在放私密库里的音乐或视频 */
    val playingPrivate: Boolean get() = playback.isPlaying && !playback.recordable

    /** 「老板键」：暂停、锁上私密库并把窗口收到后台 */
    fun panic() {
        if (playback.isPlaying) playback.togglePause()
        if (privacy.hasPin) lockPrivate()
        nav.fullscreen = false; nav.mini = false
        nav.windowVisible = false
    }

    /** 锁上私密库：关掉它们的页面，停掉它们的歌，忘掉缩略图 */
    fun lockPrivate() {
        if (nav.entries.any { isPrivate(it.screen) } || (nav.screen == Screen.Player && !playback.recordable)) nav.home()
        playback.dropPrivate()
        privacy.lock()
        Images.clear()
    }

    /** 在资源管理器里显示 */
    fun reveal(root: Root, path: String) = scope.launch {
        runCatching { Shell.reveal(java.io.File(api.localPath(root, path))) }.onFailure { toast(tr(MR.strings.file_not_found_4)) }
    }

    /** 用系统对话框选文件来播放 */
    fun chooseAndOpen() {
        val d = java.awt.FileDialog(null as java.awt.Frame?, tr(MR.strings.choose_videos_music_pictures_or_books), java.awt.FileDialog.LOAD).apply { isMultipleMode = true; isVisible = true }
        openFiles(d.files.toList())
    }

    /**
     * 打开拖进来的、「打开方式」传来的或对话框选的文件。
     * 文件在某个媒体库里就按库来放（进度能同步），否则直接放。
     */
    fun openFiles(files: List<java.io.File>) {
        if (files.isEmpty()) return
        // 锁着时，私密库文件夹里的文件不管一次拖进来几个，都要先输密码
        if (files.any { needsUnlock(External.root, it.absolutePath.replace('\\', '/')) }) { requireUnlock { openFiles(files) }; return }
        scope.launch {
            files.firstOrNull { it.isDirectory }?.let { dir -> folderToAdd = dir; nav.open(Screen.Settings()); return@launch }
            fun of(t: MediaType) = files.filter { MediaExts.typeOf(it.name) == t }
            val media = files.filter { f -> MediaExts.typeOf(f.name).let { it == MediaType.VIDEO || it == MediaType.AUDIO } }
            val images = of(MediaType.IMAGE)
            val books = of(MediaType.BOOK)
            val subs = files.filter { MediaExts.ext(it.name) in MediaExts.playerSubs }
            when {
                media.size > 1 -> play(External.root, media.map(::entry), null, tr(MR.strings.opened_files), shuffle = false)
                media.size == 1 -> openOne(media.first())
                images.size > 1 -> nav.open(Screen.Image(External.root, images.map(::entry), 0))
                images.size == 1 -> openOne(images.first())
                books.isNotEmpty() -> openOne(books.first())
                subs.isNotEmpty() -> if (showingPicture) subs.forEach(picture::addSub) else toast(tr(MR.strings.play_a_video_first_then_drop_the))
                else -> toast(tr(MR.strings.this_kind_of_file_isnt_supported, files.first().name))
            }
        }
    }

    private fun entry(f: java.io.File) = FileEntry(f.name, f.absolutePath.replace('\\', '/'), f.length(), f.lastModified())

    /** 打开一个文件，并带上同一文件夹里同一类的其他文件，方便看下一个 */
    private suspend fun openOne(f: java.io.File) {
        val abs = f.absoluteFile
        val lib = runCatching { api.adminState().libraries }.getOrDefault(emptyList())
            .mapNotNull { l -> relativeTo(abs, java.io.File(l.path))?.let { l to it } }.minByOrNull { it.second.length }
        val (root, path) = if (lib != null) Root(lib.first.id, lib.first.name) to lib.second else External.root to abs.path.replace('\\', '/')
        // 本机服务连不上时 root 会退成「外部文件」，按文件夹位置照样能认出私密的
        if (needsUnlock(root, path)) { requireUnlock { scope.launch { openOne(f) } }; return }
        // 库里还没扫描到的新文件、不单独列出来的封面图，按普通文件打开
        val known = root.isExternal || runCatching { folders.byName(root, Format.parentOf(path)).items.any { it.path == path } }.getOrDefault(false)
        // 小说在不在列表里都能看；按库来记，位置和书签才对得上
        if (MediaExts.typeOf(path) == MediaType.BOOK) openBook(root, path, MediaExts.isNote(abs.name, abs.length()))
        else if (known) openIn(root, path, abs.parentFile?.name ?: root.title) else openIn(External.root, abs.path.replace('\\', '/'), abs.parentFile?.name)
    }

    /** 打开库里的一个文件：图片进看图页，视频和歌曲开始播放。列表是同一文件夹里同一类的文件 */
    suspend fun openIn(root: Root, path: String, folderName: String? = null) {
        val type = MediaExts.typeOf(path) ?: return
        if (type == MediaType.BOOK) { openBook(root, path); return }
        val listing = runCatching { folders.list(root, Format.parentOf(path)) }.getOrNull()
        val list = listing?.items.orEmpty().only(type).takeIf { l -> l.any { it.path == path } } ?: listOf(FileEntry(path.substringAfterLast('/'), path))
        val i = list.indexOfFirst { it.path == path }
        if (type == MediaType.IMAGE) showImages(root, list, i) else play(root, list, list[i], folderName ?: listing?.name?.ifEmpty { null } ?: root.title)
    }

    /** [note]：从「说明类文本」里点开的，看了也不算看过的书 */
    fun openBook(root: Root, path: String, note: Boolean = false) {
        if (note) store.novels.markNote(root, path)
        guardOpen(root, path) { nav.open(Screen.Novel(root, path)) }
    }

    /** 从上次看到的那张接着看一个图片文件夹；没看过就打开文件夹 */
    fun openComic(root: Root, folder: String) {
        val spot = store.history.reading[store.key(root, folder)]
        if (spot == null) nav.open(Screen.Browse(root, folder)) else scope.launch { openIn(root, spot.path) }
    }

    /** 文件确实不在了；连不上服务时不算 */
    suspend fun isGone(root: Root, path: String): Boolean =
        if (root.isExternal) withContext(Dispatchers.IO) { !java.io.File(path).exists() }
        else try { folders.list(root, Format.parentOf(path)).let { l -> (l.items + l.notes).none { it.path == path } } } catch (e: java.io.IOException) { (e as? ApiException)?.code == 404 }

    suspend fun isFolderGone(root: Root, path: String): Boolean = try { folders.list(root, path); false } catch (e: java.io.IOException) { (e as? ApiException)?.code == 404 }

    /** 接着听一个文件夹：播放条上就是它的话接着放，否则从上次听的那首开始 */
    suspend fun continueMusic(root: Root, folder: String) {
        val cur = playback.current
        val last = store.data.value.recents.firstOrNull { it.root == root.key && it.type == MediaType.AUDIO && Format.parentOf(it.path) == folder }?.path
        when {
            cur != null && !cur.isVideo && cur.root.key == root.key && Format.parentOf(cur.file.path) == folder -> if (playback.isPlaying) nav.open(Screen.Player) else playback.resume()
            last == null || isGone(root, last) -> nav.open(Screen.Browse(root, folder))
            else -> openIn(root, last)
        }
    }

    /** 播放一份列表；第一个是视频就打开播放页。读列表的时候锁上了私密库就不放，返回 false */
    fun play(root: Root, files: List<FileEntry>, start: FileEntry?, folderName: String, shuffle: Boolean? = null): Boolean {
        if (files.any { needsUnlock(root, it.path) }) return false
        playback.play(root, files, start, folderName, shuffle)
        if (playback.current?.isVideo == true) nav.open(Screen.Player)
        return true
    }

    /** 看一组图片，从第 [index] 张开始。同样，锁上了就不打开，返回 false */
    fun showImages(root: Root, files: List<FileEntry>, index: Int): Boolean {
        if (files.any { needsUnlock(root, it.path) }) return false
        nav.open(Screen.Image(root, files, index))
        return true
    }

    /** 播放条上的播放键：视频因为离开画面而停着时，回到画面接着看 */
    fun togglePlay() {
        val toPicture = !playback.isPlaying && playback.current?.isVideo == true && nav.screen != Screen.Player && nav.windowVisible && !store.data.value.videoBackground
        playback.togglePause()
        if (toPicture) nav.open(Screen.Player)
    }

    fun shutdown() = services.shutdown()
}
