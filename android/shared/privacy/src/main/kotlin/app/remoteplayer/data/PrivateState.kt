package app.remoteplayer.data

/**
 * 私密库默认限制、用户可以各自放开的项目。每端有哪些开关、默认放开哪些、存盘叫什么，由各端的 Privacy 定。
 */
enum class PrivateAllow {
    /** 视频续播位置、看图和看书看到哪。只在打开对应文件时用到，不进首页，不同步 */
    PROGRESS,
    /** 最近看过、听过的列表。另存在 [PrivateStore]，只显示在解锁后的私密页 */
    HISTORY,
    /** 私密页的列表里显示视频缩略图和封面 */
    RECENT_THUMBS,
    /** 桌面歌词 */
    DESKTOP_LYRICS,
    /** 手机的状态栏歌词（实时动态，锁屏也能看到） */
    STATUS_LYRICS,
    /** App 外面显示歌名和封面：手机的通知栏、锁屏、蓝牙，电脑的托盘和系统媒体控件 */
    MEDIA_INFO,
    /** 截屏、录屏能拍到画面 */
    CAPTURE,
    /** 手机视频的画中画小窗（浮在其他 App 上面，旁边的人看得到） */
    PIP,
}

/**
 * 此刻哪些库是私密的、锁没锁、放开了什么，以及由此得出的所有答案：能不能显示、能不能露名字、能不能记、能不能同步。
 * 只读：两端的 Privacy 负责存设置、密码、锁和防截屏，把现在的情况放在它的 state 里；界面订阅 state，别处用 now。
 *
 * 问的是一个文件时，要把路径一起给：不经过媒体库直接打开的文件记在另一个库名下，但它可能就在私密库的文件夹里。
 */
data class PrivateState(
    /** 私密库的 id 和它的文件夹。文件夹用来认出直接打开的文件，手机上不知道，是空的 */
    internal val folders: Map<String, String> = emptyMap(),
    val allowed: Set<PrivateAllow> = emptySet(),
    val unlocked: Boolean = false,
    val hasPin: Boolean = false,
    /** 藏起私密库：锁着时首页、设置里都不提私密库（连有没有都看不出来），长按首页标题才能解锁 */
    val hideEntry: Boolean = false,
    /** 直接打开的文件记在这个库名下，它们的路径是完整路径。认不出文件夹的（手机）留空 */
    val direct: String = "",
) {
    // 名单不给出去：「某个东西是不是私密的」只能问下面的函数，自己拿名单比会漏掉直接打开、但在私密库文件夹里的文件
    /** 有几个私密库 */
    val count: Int get() = folders.size
    /** 逐个处理私密库：清记录、存盘、列名字 */
    fun <T> eachLibrary(f: (id: String) -> T): List<T> = folders.keys.map(f)

    /** 把 [id] 设为私密（[on]）或取消以后的样子 */
    fun with(id: String, folder: String, on: Boolean) = copy(folders = if (on) folders + (id to folder) else folders - id)

    // ---- 是不是私密的 ----
    fun isPrivateLibrary(rootKey: String) = rootKey in folders

    /** 私密库里的，以及直接打开、但在私密库文件夹里的 */
    fun isPrivate(rootKey: String, path: String) = isPrivateLibrary(rootKey) || folders.keys.any { insideFolder(it, rootKey, path) }

    /** 直接打开的文件，在不在私密库 [library] 的文件夹里 */
    fun insideFolder(library: String, rootKey: String, path: String): Boolean {
        if (direct.isEmpty() || rootKey != direct) return false
        val dir = folders[library]?.replace('\\', '/')?.trimEnd('/').orEmpty()
        val p = path.replace('\\', '/').trimEnd('/')
        return dir.isNotEmpty() && (p.equals(dir, ignoreCase = true) || p.startsWith("$dir/", ignoreCase = true))
    }

    // ---- 显示 ----
    /** 现在不能打开，也不能露名字 */
    fun hidden(rootKey: String, path: String) = !unlocked && isPrivate(rootKey, path)

    fun allows(what: PrivateAllow) = what in allowed

    /** 这个文件的 [what] 要不要挡住：私密的，用户又没放开。和锁没锁无关 */
    fun blocks(rootKey: String, path: String, what: PrivateAllow) = !allows(what) && isPrivate(rootKey, path)

    /**
     * 此刻连「有私密库」这件事都不能露出来：开了「藏起」、有密码、锁着、确实有私密库。
     * 没有私密库时没什么可藏，隐私设置照常显示，不然密码和这个开关都找不到了。
     */
    val concealed: Boolean get() = hideEntry && hasPin && !unlocked && folders.isNotEmpty()

    // ---- 记录 ----
    /** 看到哪能不能记 */
    fun keepsProgress(rootKey: String, path: String) = !blocks(rootKey, path, PrivateAllow.PROGRESS)

    /** 能不能记进「最近」。直接打开的私密文件不记：私密页里只列库里的 */
    fun keepsRecent(rootKey: String, path: String) = !isPrivate(rootKey, path) || (isPrivateLibrary(rootKey) && allows(PrivateAllow.HISTORY))

    /** 能不能出现在私密页以外：首页、存下来的播放队列、和另一台设备同步的进度。解锁了也不能 */
    fun recordable(rootKey: String, path: String) = !isPrivate(rootKey, path)

    companion object {
        /** 只关心哪些库是私密的时候用 */
        fun of(libraries: Set<String>) = PrivateState(libraries.associateWith { "" })
    }
}
