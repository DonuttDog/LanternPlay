package app.remoteplayer.data

/**
 * 看过什么、看到哪能不能记，两端同一套：设置里的总开关、私密库的设置，再加上各端认不认得这个文件。
 * 每次都现问，设置改了马上算数。
 */
class RecordRules(
    private val privacy: () -> PrivateState,
    /** 「记录最近听过」（true）、「记录最近看过和进度」（false）这两个总开关开着没有 */
    private val switch: (music: Boolean) -> Boolean,
    /** 下次还认得出这个文件（手机上从别的 App 打开的，路径每次不同，记了也没用） */
    private val remembers: (Root) -> Boolean = { true },
    /** 看图看到哪张要不要记 */
    private val remembersReading: (Root) -> Boolean = { true },
    /** 进度电脑服务那边也有的 */
    private val shared: (Root) -> Boolean = { true },
) {
    /** 这个文件或文件夹是不是私密的。只问库时 [path] 给空的 */
    fun isPrivate(rootKey: String, path: String) = privacy().isPrivate(rootKey, path)
    fun insideFolder(library: String, rootKey: String, path: String) = privacy().insideFolder(library, rootKey, path)

    /** 设置里没有关掉这一类的记录 */
    fun records(music: Boolean) = switch(music)

    /** 能不能记进最近看过、最近听过（[music]） */
    fun keepsRecent(root: Root, path: String, music: Boolean) = switch(music) && remembers(root) && privacy().keepsRecent(root.key, path)

    /** 视频续播位置、阅读方式 */
    fun keepsProgress(root: Root, path: String) = switch(false) && remembers(root) && privacy().keepsProgress(root.key, path)

    /** 看图看到第几张 */
    fun keepsReading(root: Root, path: String) = keepsProgress(root, path) && remembersReading(root)

    /** 长音频听到哪：「记录最近听过」关着、私密库没放开「记住进度」的都不记 */
    fun keepsListening(root: Root, path: String) = switch(true) && remembers(root) && privacy().keepsProgress(root.key, path)

    /** 进度要不要和另一台设备同步，两个方向都是。私密的即使允许记也只留在本机；以前同步过的也不要，不然清掉的又会回来 */
    fun syncsProgress(root: Root, path: String) = shared(root) && keepsProgress(root, path) && privacy().recordable(root.key, path)

    /** 能不能记进下次打开时恢复的播放队列。私密的始终不行：那时还没解锁，会直接出现在播放条上 */
    fun queueable(root: Root, path: String) = keepsRecent(root, path, music = true) && privacy().recordable(root.key, path)
}
