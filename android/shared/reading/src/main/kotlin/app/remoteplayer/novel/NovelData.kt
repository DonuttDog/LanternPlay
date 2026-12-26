package app.remoteplayer.novel

import app.remoteplayer.data.Records
import app.remoteplayer.data.Root
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** 影响排版的设置，所有书共用。改了要重新分页。 */
@Serializable
data class NovelStyle(
    val fontSp: Float = 20f,
    /** 行高是字高的几倍 */
    val lineSpacing: Float = 1.5f,
    /** 段落之间另外空出字号的几倍 */
    val paragraphSpacing: Float = 0.4f,
    /** 字与字之间另外空出字号的几倍 */
    val letterSpacing: Float = 0f,
    val marginHorizontalDp: Int = 22,
    val marginVerticalDp: Int = 16,
    /** 首行缩进几个字：0、1、2 */
    val indent: Int = 2,
    val justify: Boolean = true,
    /** [SANS]、[SERIF]，或导入的字体文件名（见 [NovelFonts]） */
    val font: String = SERIF,
    val bold: Boolean = false,
    /** 章节标题的字号是正文的几倍 */
    val titleScale: Float = 1.3f,
) {
    companion object {
        const val SANS = "sans"
        const val SERIF = "serif"
    }
}

/** CURL 是仿真，只有手机有，电脑播放器当成滑动 */
enum class NovelTurn { CURL, SLIDE, COVER, NONE }
enum class NovelTap { SIDES, NEXT }

/** 不影响排版的外观和操作，所有书共用。主题的颜色由界面定，这里只存名字。 */
@Serializable
data class NovelLook(
    val dayTheme: String = "",
    val nightTheme: String = "",
    val night: Boolean = false,
    /** 夜间跟着 App 的深浅走 */
    val followApp: Boolean = true,
    val customBack: Int = 0xFFF5EFE0.toInt(),
    val customText: Int = 0xFF2B2620.toInt(),
    /** 0~1；-1 跟随系统 */
    val brightness: Float = -1f,
    val turn: NovelTurn = NovelTurn.CURL,
    val tap: NovelTap = NovelTap.SIDES,
    val volumeKeys: Boolean = true,
    val edgeBrightness: Boolean = true,
    val header: String = "",
    val footer: String = "",
    val keepAwake: Boolean = true,
)

@Serializable
data class NovelMark(val paragraph: Int, val offset: Int, val text: String, val chapter: String, val progress: Float, val time: Long)

/** 一本书的记录：看到哪，以及只对这本书生效的设置 */
@Serializable
data class NovelRecord(
    val paragraph: Int = 0,
    val offset: Int = 0,
    val progress: Float = 0f,
    val chapter: String = "",
    /** 上次看的时间；0 表示没有阅读记录（清除过） */
    val updated: Long = 0,
    /** 0.20 及以前从首页「接着看」里移除了（现在记在首页自己的记录里）；再打开这本书会回来 */
    val unlisted: Boolean = false,
    /** null 为自动识别 */
    val encoding: TextEncoding? = null,
    /** 章节正则；null 为自动选 */
    val rule: String? = null,
    /** 手动去掉的误选、手动加的章节（段落编号） */
    val removed: Set<Int> = emptySet(),
    val added: Set<Int> = emptySet(),
    /** 上面两项的编号是按 UTF-16 切的段：和别的编码切出来的不一样，不能混用 */
    val editsWide: Boolean = false,
    /** 硬换行的 TXT 要不要接行；null 为自动认 */
    val join: Boolean? = null,
    /** 阅读位置和书签是按接行后的文字记的 */
    val joined: Boolean = false,
    val rules: List<TextRule> = emptyList(),
    val marks: List<NovelMark> = emptyList(),
) {
    /** 按现在的编码能用的单条修正；不能用的先不删，换回编码还在，等真的改了才丢 */
    fun editsFor(wide: Boolean) = if (editsWide == wide) this else copy(removed = emptySet(), added = emptySet(), editsWide = wide)

    val customized: Boolean get() = encoding != null || rule != null || join != null || removed.isNotEmpty() || added.isNotEmpty() || rules.isNotEmpty() || marks.isNotEmpty()
}

/**
 * 每本书的记录，存在 [file]（novels.json）里，用 [write] 写盘。[temp] 是放临时文件的文件夹。
 * [keeps]：能不能留这本书的记录，和视频、看图的进度同一套规则。
 */
class NovelStore(private val file: File, val temp: File, private val keeps: (Root, String) -> Boolean) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var job: Job? = null

    init {
        // 上次正在打开 EPUB 时被系统杀掉，会剩下临时文件
        val started = System.currentTimeMillis()
        scope.launch {
            temp.listFiles().orEmpty().filter { it.name.startsWith(OPENING) && it.lastModified() < started }.forEach { it.delete() }
        }
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private val _data = MutableStateFlow(Records.load(file) { json.decodeFromString<Map<String, NovelRecord>>(it) } ?: emptyMap())
    val data: StateFlow<Map<String, NovelRecord>> = _data.asStateFlow()

    fun of(root: Root, path: String): NovelRecord = _data.value[root.itemKey(path)] ?: NovelRecord()

    /** 最近打开的那个阅读器：离开书后才点的「撤销」要交给它，不然两边各拿一份旧的互相盖掉 */
    internal var latest = java.lang.ref.WeakReference<NovelReader>(null)

    /** 从「说明类文本」里点开的：能看、能设编码，但不算看过的书，不进「继续」、书架和「最近」 */
    private val notes = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun markNote(root: Root, path: String) { notes += root.itemKey(path) }
    fun isNote(root: Root, path: String) = root.itemKey(path) in notes

    fun update(root: Root, path: String, f: (NovelRecord) -> NovelRecord) {
        if (keeps(root, path)) change { m ->
            val k = root.itemKey(path)
            m + (k to f(m[k] ?: NovelRecord()).let { if (k in notes) it.copy(updated = 0) else it })
        }
    }

    /** 清除阅读位置；书签和每本书的设置留着。[which] 说清哪些 */
    fun clearHistory(which: (rootKey: String, path: String) -> Boolean = { _, _ -> true }) {
        Records.dropBroken(file)
        change { m ->
            m.mapValues { (k, r) ->
                if (!which(k.substringBefore(':'), k.substringAfter(':'))) r
                else r.copy(paragraph = 0, offset = 0, progress = 0f, chapter = "", updated = 0)
            }.filterValues { it.updated > 0 || it.customized }
        }
    }

    /** 不再管理这个库时，连书签和设置一起删 */
    fun forget(rootKey: String) { Records.dropBroken(file); change { m -> m.filterKeys { !it.startsWith("$rootKey:") } } }

    private fun change(f: (Map<String, NovelRecord>) -> Map<String, NovelRecord>) {
        _data.update { old ->
            val m = f(old)
            // 只看过、没改过设置的最多留 1000 本
            if (m.size <= 1000) m
            else m.filterValues { it.customized } + m.filterValues { !it.customized }.entries.sortedByDescending { it.value.updated }.take(1000).associate { it.toPair() }
        }
        synchronized(this) {
            job?.cancel()
            job = scope.launch {
                delay(700)
                save()
            }
        }
    }

    private fun save() = Records.save(file, json.encodeToString(_data.value))

    /** 退出前把还没写的写完 */
    fun flush() {
        synchronized(this) { (job ?: return).cancel(); job = null }
        save()
    }

    companion object {
        /** 打开 EPUB、DOCX 时的临时文件 */
        internal const val OPENING = "novel-open"

        fun titleOf(path: String) = path.substringAfterLast('/').substringBeforeLast('.')
    }
}
