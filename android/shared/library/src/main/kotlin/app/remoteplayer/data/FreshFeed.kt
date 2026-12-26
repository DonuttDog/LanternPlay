package app.remoteplayer.data

import app.remoteplayer.util.MediaExts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** 一个直接放着图片的文件夹：第一张和总张数 */
@Serializable
data class FreshImages(val path: String, val count: Int)

/** 新加的一样东西：一个文件，或一起加进来的几集、一张专辑、一整个文件夹。怎么合并、什么时候消失由电脑服务定 */
@Serializable
data class FreshGroup(
    /** 只有一个文件时是文件，否则是文件夹 */
    val path: String,
    val name: String,
    val folder: Boolean = false,
    /** 什么时候加进来的（毫秒） */
    val added: Long = 0,
    /** 第一个文件：拿它的画面当封面 */
    val first: String = "",
    val type: MediaType = MediaType.VIDEO,
    val videos: Int = 0,
    val songs: Int = 0,
    val books: Int = 0,
    val images: List<FreshImages> = emptyList(),
    /** 里面的视频是一集一集的剧，不是几部电影 */
    val episodes: Boolean = false,
)

/** /api/fresh：每个库新加的；没有的库不列 */
@Serializable
data class FreshLibraries(val libs: Map<String, List<FreshGroup>> = emptyMap())

/** /api/fresh/in：一个文件夹里新加的 */
@Serializable
data class FreshItems(val items: List<FreshGroup> = emptyList())

/** 向电脑要「新加的」，两端各自实现 */
interface FreshSource {
    suspend fun freshIn(roots: List<Root>): FreshLibraries
    suspend fun freshIn(root: Root, path: String): FreshItems
    /** [all] 为 false 时 [path] 是打开了的文件，为 true 时把这个文件夹里新加的都去掉；再给了 [first] 就只去掉有它的那一张 */
    suspend fun freshSeen(root: Root, path: String, all: Boolean, first: String = "")
}

/**
 * 「新加的」现在有哪些。[has] 说一个库有没有这回事：私密库、手机上的文件夹没有，它们的事一样都不问、不报给电脑。
 * 连不上电脑时还用上次的；旧版电脑端不认识这个接口，当作没有新加的。
 * [records] 说这个文件看过、听过要不要记：设置里关掉了记录，打开过什么也不告诉电脑，它就一直列着，直到手动去掉或过期。
 */
class FreshFeed(private val source: FreshSource, private val records: (MediaType) -> Boolean = { true }, private val has: (Root) -> Boolean) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _libs = MutableStateFlow<Map<String, List<FreshGroup>>>(emptyMap())
    /** 每个库新加的，没有整理过（见 [Fresh.tidy]） */
    val libs: StateFlow<Map<String, List<FreshGroup>>> = _libs.asStateFlow()
    private val _changes = MutableStateFlow(0)
    /** 打开过、清空过一次就加一：首页据此重新要一遍 */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    suspend fun refresh(roots: List<Root>) {
        val mine = roots.filter(has)
        quietly { if (mine.isEmpty()) FreshLibraries() else source.freshIn(mine) }?.let { _libs.value = it.libs }
    }

    /** 一个文件夹里新加的；没问到时为 null。等着的人可以随时不等（网络请求自己停不下来，所以放在一边跑） */
    suspend fun inFolder(root: Root, path: String): List<FreshGroup>? =
        if (!has(root)) emptyList() else scope.async { quietly { source.freshIn(root, path).items } }.await()

    /** 打开了一个文件（放起来了、看起图来了、翻开书了） */
    fun opened(root: Root, path: String) {
        if (has(root) && records(MediaExts.typeOf(path) ?: MediaType.VIDEO)) scope.launch { report(root, path, all = false) }
    }

    /** 把 [path] 这个文件夹里新加的都去掉；没报到电脑上返回 false */
    suspend fun clear(root: Root, path: String): Boolean = has(root) && report(root, path, all = true)

    /** 不想再看到这一张 */
    suspend fun dismiss(root: Root, g: FreshGroup): Boolean = has(root) && report(root, g.path, all = g.folder, first = if (g.folder) g.first else "")

    private suspend fun report(root: Root, path: String, all: Boolean, first: String = ""): Boolean {
        val ok = quietly { source.freshSeen(root, path, all, first); true } == true
        if (ok) _changes.update { it + 1 }
        return ok
    }

    private suspend fun <T> quietly(f: suspend () -> T): T? = try { f() } catch (e: Exception) { if (e is CancellationException) throw e; null }
}
