package app.remoteplayer.novel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import app.remoteplayer.data.Root
import app.remoteplayer.text.*
import app.remoteplayer.util.MediaExts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.regex.PatternSyntaxException

/** 一页。[key] 在重新排版前不变，可以直接给 HorizontalPager 用。 */
class ReaderPage internal constructor(
    val key: String,
    /** 排版时的第几节；翻窗口、换章都按它对齐 */
    val section: Int,
    /** 在 [NovelReader.chapters] 里的序号；第一章之前为 -1 */
    val chapter: Int,
    val chapterTitle: String,
    /** 章内第几页（从 0 开始）、共几页 */
    val index: Int,
    val count: Int,
    /** 看完这一页时的全书进度，0~1 */
    val progress: Float,
    val lines: List<PageLine>,
) {
    val start: TextSpot get() = lines.first().start
    /** 念给读屏软件听的 */
    val text: String get() = lines.joinToString("") { if (it.image != null) say(Say.PICTURE) else it.clusters.joinToString("") }
}

/** 版心里的坐标落在哪个字上；点在行间时取最近的一行，整页是空的才返回 null */
fun ReaderPage.spotAt(x: Float, y: Float): TextSpot? {
    val line = lines.minByOrNull { if (y in it.top..it.bottom) 0f else minOf(kotlin.math.abs(y - it.top), kotlin.math.abs(y - it.bottom)) } ?: return null
    val i = line.x.indexOfLast { it <= x }.coerceAtLeast(0)
    return TextSpot(line.start.paragraph, line.offsets[i])
}

/** 目录的一项。[hidden] 是手动去掉的误选，目录里可以放回来。 */
data class ReaderChapter(val paragraph: Int, val title: String, val progress: Float, val hidden: Boolean = false, val added: Boolean = false)

/** 试一条章节规则的结果；[error] 不为 null 时没有结果。[name] 是自动选中的规则，没认出章节、或试的是自己写的规则时为 null */
data class RulePreview(val chapters: List<ReaderChapter>, val error: String? = null, val name: String? = null)

/** 试一条替换规则的结果：全书换了几处，和前面若干处换之前、换之后的样子 */
data class ReplacePreview(val count: Int, val samples: List<ReplaceSample>, val error: String? = null)
data class ReplaceSample(val before: String, val after: String)

/** 搜索结果；[from]、[until] 是命中在原文段落里的范围，[before] + [match] + [after] 是显示出来的文字 */
data class SearchHit(val paragraph: Int, val from: Int, val until: Int, val chapter: String, val before: String, val match: String, val after: String) {
    val spot get() = TextSpot(paragraph, from)
}

/** 按 [style] 准备好的字体：排版要用它量字宽，页面要用它画字。手机和电脑各有一份实现。 */
interface NovelType {
    val style: NovelStyle

    /** 正文的字号（像素） */
    val sizePx: Float

    /** 一个 dp 几个像素 */
    val density: Float

    fun page(widthPx: Int, heightPx: Int) = PageStyle(
        widthPx = widthPx.toFloat(),
        heightPx = heightPx.toFloat(),
        lineSpacing = style.lineSpacing,
        paragraphSpacingPx = style.paragraphSpacing * sizePx,
        letterSpacingPx = style.letterSpacing * sizePx,
        indentChars = style.indent,
        justify = style.justify,
        titleSpacingPx = sizePx * 1.2f,
        imageScale = density,
    )

    /** 每次都给一份新的，只在一个线程里用 */
    fun measurer(title: Boolean): GlyphMeasurer
}

/** 阅读器要向手机、电脑要的东西 */
interface NovelHost {
    val novels: NovelStore
    val style: StateFlow<NovelStyle>
    fun setStyle(style: NovelStyle)

    /** 对所有书都生效的文本替换 */
    val rules: StateFlow<List<TextRule>>
    fun setRules(rules: List<TextRule>)
    suspend fun read(root: Root, path: String): ByteArray

    /** 带后缀的文件名 */
    fun nameOf(root: Root, path: String): String = path.substringAfterLast('/')
    fun type(style: NovelStyle): NovelType

    /** 只读图片开头，量出宽高 */
    fun imageSize(input: InputStream): Pair<Int, Int>?

    /** 没读到文件时给用户看的话 */
    fun explain(e: Exception): String
}

/**
 * 一本小说的阅读状态，界面直接观察这里的属性。所有方法都在界面线程调用，费时的活自己放到后台。
 *
 * 只排当前这一节和前后各一节：[pages] 随着翻页换窗口，页的 key 不变，翻页器能自己对上位置。
 * 跳转、重新排版后 [target] 是要显示的页，界面滚过去后调 [arrived]。
 */
class NovelReader(val root: Root, val path: String, private val scope: CoroutineScope, private val host: NovelHost) {
    sealed interface Phase {
        data object Loading : Phase
        data class Failed(val reason: String) : Phase
        data object Ready : Phase
    }

    private var record = host.novels.of(root, path)
    init { host.novels.latest = java.lang.ref.WeakReference(this) }
    private val latest get() = host.novels.latest.get() ?: this
    /** 又打开了一次同一本书时是新的那个 */
    private val again get() = latest.takeIf { it.root.key == root.key && it.path == path } ?: this

    val title: String = NovelStore.titleOf(host.nameOf(root, path))

    var phase by mutableStateOf<Phase>(Phase.Loading); private set
    var pages by mutableStateOf<List<ReaderPage>>(emptyList()); private set
    /** 要滚到的页的 key；没有要滚的时为 null */
    var target by mutableStateOf<String?>(null); private set
    /** 现在看的这一页 */
    var page by mutableStateOf<ReaderPage?>(null); private set
    /** 画 [pages] 用的画笔，跟它们一起换 */
    var type by mutableStateOf(host.type(host.style.value)); private set
    /** 正在重新排版或重新认章节 */
    var busy by mutableStateOf(false); private set

    var chapters by mutableStateOf<List<ReaderChapter>>(emptyList()); private set
    val chapter: Int get() = page?.chapter ?: -1

    var encoding by mutableStateOf(TextEncoding.UTF8); private set
    var encodingAuto by mutableStateOf(true); private set
    /** 是 TXT：能换编码、能接行。EPUB 和 DOCX 自己写明了这些 */
    var plain by mutableStateOf(true); private set
    /** 正在把硬换行的行接起来；[joinAuto] 是自动认出来的结果 */
    var join by mutableStateOf(false); private set
    var joinAuto by mutableStateOf(false); private set

    /** 用户写的规则；自动时为 null */
    var rule by mutableStateOf(record.rule); private set
    /** 自动选中的规则；没认出章节、或用了自己的规则时为 null */
    var autoRule by mutableStateOf<TocRule?>(null); private set
    /** 现在的章节来自书自带的目录 */
    var ownContents by mutableStateOf(false); private set
    val presetRules: List<TocRule> get() = TocRules.defaults

    /** 文本替换：只对这本书的、对所有书的。同一个词两边都有时用这本书的 */
    var bookRules by mutableStateOf(record.rules); private set
    var allRules by mutableStateOf(host.rules.value); private set
    /** 有规则太慢被关掉了：界面提示一次，然后调 [ruleNoticeShown] */
    var ruleNotice by mutableStateOf<String?>(null); private set
    var bookmarks by mutableStateOf(record.marks); private set

    private var bytes: ByteArray? = null
    private var file: BookFile? = null
    /** 打开着、还没能删掉的临时文件 */
    private var opened: File? = null
    /** 文件里原样的文字：章节在这上面认 */
    private var raw: Book? = null
    /** 拿来看的文字：接行时是 [JoinedText]，否则就是 [raw]。两边段的编号是一样的 */
    private var book: Book? = null
    private var wrap: HardWrap? = null
    private var found: List<Chapter> = emptyList()
    private var replacer = newReplacer()
    private var width = 0
    private var height = 0

    /** 一次排版的单位：一章；没有章节或一章太长时按长度切 */
    private class Section(val chapter: Int, val from: Int, val until: Int)
    private var sections: List<Section> = emptyList()

    private var generation = 0
    private val laid = HashMap<Int, List<ReaderPage>>()
    private var layoutJob: Job? = null
    private var windowJob: Job? = null
    private var textJob: Job? = null
    /** 一直指着原文里的位置；重新排版、换设置后回到这里 */
    private var spot = TextSpot(record.paragraph, record.offset)

    /** 上次在 UTF-16 和别的编码之间换时：换之前的位置，和换过去后落在哪 */
    private class Left(val wide: Boolean, val spot: TextSpot, val landed: TextSpot)
    private var left: Left? = null

    init {
        load()
        scope.coroutineContext[Job]?.invokeOnCompletion { closeFile() }
        scope.launch {
            host.style.collect { if (it != type.style) relayout() }
        }
    }

    // ---- 打开 ----

    fun retry() = load()

    private fun load() {
        phase = Phase.Loading
        textJob?.cancel()
        textJob = scope.launch {
            try {
                val data = host.read(root, path)
                if (packed(data)) openPacked(data)
                else {
                    bytes = data
                    reread()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                phase = Phase.Failed(say(Say.THE_FILE_IS_TOO_LARGE_AND_THERE_ISNT))
            } catch (e: BookException) {
                phase = Phase.Failed(e.message.orEmpty())
            } catch (e: Exception) {
                phase = Phase.Failed(host.explain(e))
            }
        }
    }

    /** 是 EPUB、DOCX（压缩包），或者改了后缀的老式 DOC。别的 App 传来的文件不一定有后缀，所以也看开头几个字节 */
    private fun packed(data: ByteArray): Boolean {
        val name = host.nameOf(root, path)
        val head = data.take(4)
        return MediaExts.ext(name).let { it in MediaExts.book && it != ".txt" } ||
            head == listOf<Byte>(0x50, 0x4B, 3, 4) || head == listOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())
    }

    private fun closeFile() {
        file?.close()
        file = null
        opened?.delete()
        opened = null
    }

    private suspend fun openPacked(data: ByteArray) {
        val opened = withContext(Dispatchers.IO) {
            closeFile()
            val tmp = File.createTempFile(NovelStore.OPENING, null, host.novels.temp)
            try {
                tmp.writeBytes(data)
                BookFile.open(tmp, host::imageSize).also { file = it }
            } finally {
                // 安卓上打开着的文件删掉后照样能读，关了就真的没了，不会留下一份；Windows 上删不掉，等关了再删
                if (!tmp.delete()) opened = tmp
            }
        }
        plain = false
        findChapters(opened.book)
        relayout()
    }

    /** 按现在的编码重新切段、认章节、排版 */
    private suspend fun reread() {
        val data = bytes ?: return
        busy = true
        val chosen = record.encoding
        val text = withContext(Dispatchers.Default) { BookText(data, chosen ?: TextEncoding.detect(data)) }
        // 两件事都要把全书读一遍，同时做
        coroutineScope { findChapters(text, launch { findWrap(text) }) }
        encodingAuto = chosen == null
        relayout()
    }

    private suspend fun findWrap(text: BookText) {
        val chosen = record.join
        val (auto, found) = withContext(Dispatchers.Default) {
            val auto = HardWrap.detect(text)
            auto to if (chosen ?: auto) HardWrap.of(text) else null
        }
        wrap = found
        joinAuto = auto
        join = found != null
    }

    /** [wrapping] 是正在认折行的活，等它做完才能接着排 */
    private suspend fun findChapters(text: Book, wrapping: Job? = null) {
        val mine = rule
        val (picked, list) = withContext(Dispatchers.Default) {
            val own = mine?.let { r -> runCatching { TocRules.chapters(text, r) }.getOrNull() }
            if (own != null) null to own
            else TocRules.auto(text).let { it.rule to it.chapters }
        }
        autoRule = picked
        ownContents = list === text.contents && list.isNotEmpty()
        found = list
        wrapping?.join()
        applyChapters(text)
    }

    private suspend fun applyChapters(text: Book) {
        val list = found
        val now = record.editsFor(wide(text))
        val replacer = replacer
        val wrap = wrap
        val first = book == null
        var before: JoinedText? = null
        var view: Book = text
        val (heads, parts) = withContext(Dispatchers.Default) {
            val auto = list.map { ReaderChapter(it.paragraph, it.title, text.fraction(it.paragraph), hidden = it.paragraph in now.removed) }
            val own = auto.mapTo(HashSet()) { it.paragraph }
            val mine = now.added.filter { it !in own && it < text.size }
                .map { ReaderChapter(it, text[it].trim().take(60), text.fraction(it), added = true) }
            val heads = shown((auto + mine).sortedBy { it.paragraph }, replacer)
            val lines = heads.filter { !it.hidden }.mapTo(HashSet()) { it.paragraph }
            if (text is BookText) {
                if (wrap != null) view = JoinedText(text, wrap, lines)
                // 上次是接行看的，这次不接：位置要靠当时的接法换算
                else if (first && record.joined) before = JoinedText(text, HardWrap.of(text), lines)
            }
            heads to split(text, heads)
        }
        adopt(text, view, before)
        chapters = heads
        sections = parts
        edition++
    }

    private fun wide(text: Book?) = (text as? BookText)?.encoding?.wide == true

    /** 换成新的文字，阅读位置和书签跟着换算过去。[before] 是上次关掉这本书时的样子 */
    private fun adopt(text: Book, view: Book, before: JoinedText?) {
        val old = book ?: before
        val oldRaw = raw
        if (old is JoinedText) move(old::toRaw)
        // UTF-16 和别的编码切出来的段不一样，编号对不上，只能按比例找
        if (oldRaw != null && wide(oldRaw) != wide(text)) {
            val back = left
            // 选错了马上换回来：没翻过页就回到原来的位置
            val to = if (back != null && back.wide == wide(text) && back.landed == spot) back.spot else TextSpot(text.paragraphAt(oldRaw.fraction(spot.paragraph)), 0)
            left = Left(wide(oldRaw), spot, to)
            spot = to
        }
        // 存下来的位置本来就是接行后的也要过一遍：接行的规则改过以后，以前的段首可能已经接到上一段里了
        if (view is JoinedText) move(view::fromRaw)
        raw = text
        book = view
        if (text is BookText) encoding = text.encoding
        // 位置和它是哪一套必须一起存
        if (record.joined != view is JoinedText) remember { it.copy(joined = view is JoinedText, paragraph = spot.paragraph, offset = spot.offset, marks = bookmarks) }
    }

    private fun move(to: (TextSpot) -> TextSpot) {
        spot = to(spot)
        bookmarks = bookmarks.map { m -> to(TextSpot(m.paragraph, m.offset)).let { m.copy(paragraph = it.paragraph, offset = it.offset) } }
    }

    /** 要不要接行；和自动认的一样时算自动 */
    fun chooseJoin(on: Boolean) {
        remember { it.copy(join = if (on == joinAuto) null else on) }
        restart {
            val text = raw as? BookText ?: return@restart
            findWrap(text)
            applyChapters(text)
            relayout()
        }
    }

    /** 章节标题也按替换后的显示 */
    private fun shown(list: List<ReaderChapter>, by: TextReplacer): List<ReaderChapter> =
        by.apply(list.map { it.title }).mapIndexed { i, r -> list[i].copy(title = r.text.replace(spaces, "$1")) }

    private fun split(text: Book, chapters: List<ReaderChapter>): List<Section> {
        val out = mutableListOf<Section>()
        fun cut(chapter: Int, from: Int, until: Int) {
            var at = from
            while (at < until) {
                var end = at + 1
                while (end < until && text.byteLength(at, end) < MAX_SECTION) end++
                out += Section(chapter, at, end)
                at = end
            }
        }
        val heads = chapters.withIndex().filter { !it.value.hidden }
        cut(-1, 0, heads.firstOrNull()?.value?.paragraph ?: text.size)
        heads.forEachIndexed { i, (index, c) -> cut(index, c.paragraph, heads.getOrNull(i + 1)?.value?.paragraph ?: text.size) }
        return out
    }

    // ---- 排版 ----

    /** 版心的大小（像素），页边距和页眉页脚由界面先扣掉 */
    fun resize(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0 || widthPx == width && heightPx == height) return
        width = widthPx
        height = heightPx
        relayout()
    }

    fun setStyle(style: NovelStyle) = host.setStyle(style)

    private fun relayout() = show(spot, fresh = true)

    /** 显示 [to] 所在的页。[fresh] 时丢掉排好的页（字号、文字、章节变了） */
    private fun show(to: TextSpot, fresh: Boolean) {
        val text = book ?: return
        spot = to
        if (width == 0) return
        if (fresh) { generation++; laid.clear() }
        layoutJob?.cancel()
        windowJob?.cancel()
        busy = true
        val gen = generation
        val newType = if (type.style == host.style.value) type else host.type(host.style.value)
        layoutJob = scope.launch {
            val at = sections.indexOfLast { it.from <= to.paragraph }.coerceAtLeast(0)
            val center = nearest(text, newType, gen, at)
            if (center == null) {
                busy = false
                phase = Phase.Failed(say(Say.THIS_FILE_IS_EMPTY))
                return@launch
            }
            val list = window(text, newType, gen, center)
            val mine = list.filter { it.section == center }
            val shown = mine.lastOrNull { it.start <= to } ?: mine.first()
            Snapshot.withMutableSnapshot {
                type = newType
                pages = list
                page = shown
                target = shown.key
                phase = Phase.Ready
                busy = false
            }
            remember(shown)
        }
    }

    /** [at] 这一节没有字时，往后、再往前找有字的 */
    private suspend fun nearest(text: Book, type: NovelType, gen: Int, at: Int): Int? =
        (at..sections.lastIndex).firstOrNull { layout(text, type, gen, it).isNotEmpty() }
            ?: (at - 1 downTo 0).firstOrNull { layout(text, type, gen, it).isNotEmpty() }

    private suspend fun window(text: Book, type: NovelType, gen: Int, center: Int): List<ReaderPage> {
        val before = (center - 1 downTo 0).firstOrNull { layout(text, type, gen, it).isNotEmpty() }
        val after = (center + 1..sections.lastIndex).firstOrNull { layout(text, type, gen, it).isNotEmpty() }
        laid.keys.retainAll { it in (before ?: center) - 2..(after ?: center) + 2 }
        return listOfNotNull(before, center, after).flatMap { layout(text, type, gen, it) }
    }

    private suspend fun layout(text: Book, type: NovelType, gen: Int, index: Int): List<ReaderPage> {
        laid[index]?.let { return it }
        val s = sections[index]
        val chapter = chapters.getOrNull(s.chapter)
        // 书自带的目录有时指着正文或插图，这时只放大书里标明是标题的
        val heads = chapters.filter { !it.hidden && (!ownContents || it.added) }.mapTo(HashSet()) { it.paragraph }
        val not = chapters.filter { it.hidden }.mapTo(HashSet()) { it.paragraph }
        val replacer = replacer
        val style = type.page(width, height)
        val out = withContext(Dispatchers.Default) {
            val paragraphs = replacer.apply((s.from until s.until).map { text[it] }).mapIndexed { n, r ->
                val at = s.from + n
                LayoutParagraph(at, r.text, title = at in heads || text.isTitle(at) && at !in not, origin = r.origin, image = text.image(at))
            }
            ensureActive()
            val laidOut = PageLayout.layout(paragraphs, style, type.measurer(title = false), type.measurer(title = true))
            laidOut.mapIndexed { i, p ->
                val end = laidOut.getOrNull(i + 1)?.start?.paragraph ?: s.until
                ReaderPage(
                    "$gen:$index:$i", index, s.chapter, chapter?.title.orEmpty(), i, laidOut.size, text.fraction(end), p.lines,
                )
            }
        }
        if (gen == generation) laid[index] = out
        return out
    }

    /** 翻页停下来时调 */
    fun settled(now: ReaderPage) {
        // 正要跳到别处，翻页器还停在旧的地方
        if (target != null && now.key != target || now.key.substringBefore(':') != "$generation") return
        // 跳转后停在 target 上也会到这里：位置可能在这一页中间，不能改成页首，否则改几次字号就往前漂
        if (now.key == page?.key) return
        val text = book ?: return
        val moved = page?.section != now.section
        page = now
        spot = now.start
        remember(now)
        if (!moved) return
        windowJob?.cancel()
        val gen = generation
        windowJob = scope.launch {
            val list = window(text, type, gen, now.section)
            if (gen == generation) pages = list
        }
    }

    /** 一次显示两页时，后面那页 [last] 也看到了：进度算到它那里 */
    fun seen(last: ReaderPage) {
        if (last.key.substringBefore(':') == "$generation" && last.progress > record.progress) remember { it.copy(progress = last.progress) }
    }

    /** 已经滚到 [target] 了 */
    fun arrived() { target = null }

    private fun remember(now: ReaderPage) = remember {
        it.copy(paragraph = spot.paragraph, offset = spot.offset, progress = now.progress, chapter = now.chapterTitle, updated = System.currentTimeMillis(), unlisted = false)
    }

    private fun remember(f: (NovelRecord) -> NovelRecord) {
        record = f(record)
        val saved = record
        host.novels.update(root, path) { saved }
    }

    // ---- 跳转 ----

    fun go(to: TextSpot) = show(to, fresh = false)

    fun goChapter(index: Int) { chapters.getOrNull(index)?.let { go(TextSpot(it.paragraph, 0)) } }

    /** 上一章、下一章；到头了返回 false */
    fun stepChapter(step: Int): Boolean {
        var i = chapter + step
        while (i in chapters.indices && chapters[i].hidden) i += step
        if (i !in chapters.indices) return false
        goChapter(i)
        return true
    }

    fun goFraction(fraction: Float) { book?.let { go(TextSpot(it.paragraphAt(fraction.coerceIn(0f, 1f)), 0)) } }

    /** 全书进度 [fraction] 处的章名，拖动进度条时显示 */
    fun chapterAt(fraction: Float): String = chapters.lastOrNull { !it.hidden && it.progress <= fraction }?.title.orEmpty()

    // ---- 编码 ----

    /** null 为自动 */
    fun chooseEncoding(e: TextEncoding?) {
        remember { it.copy(encoding = e) }
        textJob?.cancel()
        restart { reread() }
    }

    /** 用 [e] 解码现在看的地方，约 60 个字 */
    suspend fun previewEncoding(e: TextEncoding): String {
        val data = bytes ?: return ""
        val now = raw ?: return ""
        val at = spot.paragraph
        return withContext(Dispatchers.Default) {
            val text = BookText(data, e)
            var i = if (e.wide == wide(now)) at else text.paragraphAt(now.fraction(at))
            val out = StringBuilder()
            while (i < text.size && out.length < 60) out.append(text[i++].trim().take(60)).append(' ')
            out.toString().trim().take(60)
        }
    }

    // ---- 章节 ----

    /** null 为自动。换规则时之前的单条修正作废 */
    fun chooseRule(regex: String?) {
        rule = regex
        remember { it.copy(rule = regex, removed = emptySet(), added = emptySet()) }
        restart { raw?.let { findChapters(it) }; relayout() }
    }

    /** null 为看自动的结果 */
    suspend fun previewRule(regex: String?): RulePreview {
        val text = raw ?: return RulePreview(emptyList(), say(Say.THE_BOOK_ISNT_OPEN_YET))
        if (regex != null && regex.isBlank()) return RulePreview(emptyList(), say(Say.THE_RULE_IS_EMPTY))
        return withContext(Dispatchers.Default) {
            try {
                val auto = if (regex == null) TocRules.auto(text) else null
                val list = auto?.chapters ?: TocRules.chapters(text, regex!!)
                val own = auto != null && auto.rule == null && list.isNotEmpty()
                RulePreview(shown(list.map { ReaderChapter(it.paragraph, it.title, text.fraction(it.paragraph)) }, replacer), name = if (own) OWN_CONTENTS else auto?.rule?.title)
            } catch (e: PatternSyntaxException) {
                RulePreview(emptyList(), TextRules.explain(e))
            } catch (e: RegexTimeout) {
                RulePreview(emptyList(), e.message)
            }
        }
    }

    /** 去掉一条误选；手动加的直接删掉 */
    fun removeChapter(paragraph: Int) = editChapters { it.copy(removed = if (paragraph in it.added) it.removed else it.removed + paragraph, added = it.added - paragraph) }

    /** 把这一段设为章节，或放回去掉的那条 */
    fun addChapter(paragraph: Int) = editChapters { r ->
        if (paragraph in r.removed) r.copy(removed = r.removed - paragraph)
        else if (found.any { it.paragraph == paragraph }) r
        else r.copy(added = r.added + paragraph)
    }

    private fun editChapters(f: (NovelRecord) -> NovelRecord) {
        val text = raw ?: return
        remember { f(it.editsFor(wide(text))) }
        restart { applyChapters(text); relayout() }
    }

    // ---- 文本替换 ----

    private fun newReplacer() = TextReplacer(bookRules + allRules) { slow -> scope.launch { disable(slow) } }

    /** 空的规则不存；写错的照样存着但不起作用，界面用 [TextRules.check] 提示 */
    fun saveRules(book: List<TextRule>, all: List<TextRule>) {
        bookRules = book.filter { it.from.isNotEmpty() }
        allRules = all.filter { it.from.isNotEmpty() }
        host.setRules(allRules)
        remember { it.copy(rules = bookRules) }
        replacer = newReplacer()
        val text = raw ?: return
        restart { applyChapters(text); relayout() }
    }

    /** 删一条替换规则（[everywhere]：对所有书的那份里的）；返回的是「撤销」，放回原来的位置 */
    fun removeRule(rule: TextRule, everywhere: Boolean): () -> Unit {
        val at = (if (everywhere) allRules else bookRules).indexOf(rule).takeIf { it >= 0 } ?: return {}
        editRules(everywhere) { it - rule }
        return {
            (if (everywhere) latest else again).editRules(everywhere) { l -> if (l.any { it.from == rule.from && it.regex == rule.regex }) l else l.toMutableList().apply { add(at.coerceAtMost(size), rule) } }
        }
    }

    private fun editRules(everywhere: Boolean, change: (List<TextRule>) -> List<TextRule>) =
        if (everywhere) saveRules(bookRules, change(allRules)) else saveRules(change(bookRules), allRules)

    /** 太慢的规则关掉，免得每一章都卡一下 */
    private fun disable(slow: TextRule) {
        if (slow !in bookRules && slow !in allRules) return
        fun off(list: List<TextRule>) = list.map { if (it == slow) it.copy(enabled = false) else it }
        saveRules(off(bookRules), off(allRules))
        ruleNotice = say(Say.THE_REPLACEMENT_RULE_IS_TOO_SLOW_AND, slow.from.take(20))
    }

    fun ruleNoticeShown() { ruleNotice = null }

    /** 只截第一处不一样的前后几个字 */
    private fun sample(before: String, after: String): ReplaceSample {
        val at = before.commonPrefixWith(after).length
        fun cut(s: String) = s.substring(minOf(maxOf(0, at - 10), s.length), minOf(at + 20, s.length)).trim()
        return ReplaceSample(cut(before), cut(after))
    }

    /** 在原文里单独试一条规则（不管它有没有启用）；可以取消 */
    suspend fun previewReplace(rule: TextRule): ReplacePreview {
        val text = book ?: return ReplacePreview(0, emptyList(), say(Say.THE_BOOK_ISNT_OPEN_YET))
        TextRules.check(rule)?.let { return ReplacePreview(0, emptyList(), it) }
        return withContext(Dispatchers.Default) {
            val on = rule.copy(enabled = true)
            val samples = mutableListOf<ReplaceSample>()
            var n = 0
            var slow = false
            val all = TextReplacer(listOf(on)) { slow = true }
            for (at in 0 until text.size step BATCH) {
                ensureActive()
                val before = (at until minOf(at + BATCH, text.size)).map { text[it] }
                val after = all.apply(before)
                if (slow) return@withContext ReplacePreview(0, emptyList(), say(Say.THIS_RULE_IS_TOO_COMPLEX_AND_TIMED_OUT))
                after.forEachIndexed { i, r ->
                    n += r.hits
                    if (r.hits > 0 && samples.size < 20) samples += sample(before[i], r.text)
                }
            }
            ReplacePreview(n, samples)
        }
    }

    // ---- 听书 ----

    /** 文字、替换或章节每换一次加一；正在听这本书时要告诉它 */
    var edition by mutableIntStateOf(0); private set
    /** 现在的阅读位置；跳转后可能在一页中间 */
    val position: TextSpot get() = spot

    /** 给听书用的一份，关掉这一页后还能接着念。书还没打开时为 null */
    fun speech(): SpeechSource? {
        val text = book ?: return null
        val rules = bookRules + allRules
        val numbering = listOf(encoding.wide, text.size)
        val feed = SpeechFeed(text, rules, chapters.filter { !it.hidden }.map { Chapter(it.paragraph, it.title) })
        return SpeechSource(root, path, title, feed, listOf(encoding, numbering, text is JoinedText, rules.filter { it.enabled }), numbering)
    }

    /** 某一段的原文，长按时用 */
    fun textOf(paragraph: Int): String = book?.takeIf { paragraph in 0 until it.size }?.get(paragraph).orEmpty()

    // ---- 搜索和书签 ----

    /** 从头往后找显示出来的文字（替换过的按替换后的找），不分大小写，边找边出结果 */
    fun search(query: String): Flow<SearchHit> {
        val text = book
        val replacer = replacer
        val heads = chapters.filter { !it.hidden }
        return flow {
            if (text == null || query.isBlank()) return@flow
            var head = -1
            var batch = emptyList<Replaced>()
            for (i in 0 until text.size) {
                if (i % BATCH == 0) {
                    currentCoroutineContext().ensureActive()
                    batch = replacer.apply((i until minOf(i + BATCH, text.size)).map { text[it] })
                }
                while (head + 1 < heads.size && heads[head + 1].paragraph <= i) head++
                val shown = batch[i % BATCH]
                val p = LayoutParagraph(i, shown.text, origin = shown.origin)
                var at = shown.text.indexOf(query, ignoreCase = true)
                while (at >= 0) {
                    val end = at + query.length
                    val from = p.originOf(at)
                    emit(
                        SearchHit(
                            i, from, maxOf(p.originOf(end), from + 1), heads.getOrNull(head)?.title.orEmpty(),
                            shown.text.substring(wordStart(shown.text, maxOf(0, at - 14), at), at).trimStart(), shown.text.substring(at, end),
                            shown.text.substring(end, minOf(shown.text.length, end + 30)),
                        ),
                    )
                    at = shown.text.indexOf(query, end, ignoreCase = true)
                }
            }
        }.flowOn(Dispatchers.Default)
    }

    /** 落在这一页里的书签 */
    fun marksOn(p: ReaderPage): List<NovelMark> {
        val end = p.lines.last().let { TextSpot(it.start.paragraph, it.offsets.last()) }
        return bookmarks.filter { TextSpot(it.paragraph, it.offset).let { s -> s >= p.start && s < end } }
    }

    /** 给现在这一页加书签；已经有了就去掉 */
    fun toggleBookmark() {
        val p = page ?: return
        val here = marksOn(p)
        setMarks(
            if (here.isNotEmpty()) bookmarks - here.toSet()
            else bookmarks + NovelMark(
                p.start.paragraph, p.start.offset, p.lines.take(3).joinToString("") { it.clusters.joinToString("") }.take(60).ifEmpty { say(Say.PICTURE) },
                p.chapterTitle, p.progress, System.currentTimeMillis(),
            ),
        )
    }

    fun removeBookmark(mark: NovelMark) = setMarks(bookmarks - mark)
    /** 撤销 [removeBookmark] */
    fun restoreBookmark(mark: NovelMark) = again.run { if (bookmarks.none { it.paragraph == mark.paragraph && it.offset == mark.offset }) setMarks(bookmarks + mark) }

    private fun setMarks(list: List<NovelMark>) {
        bookmarks = list.sortedWith(compareBy({ it.paragraph }, { it.offset }))
        remember { it.copy(marks = bookmarks) }
    }

    // ---- 插图 ----

    /** 插图文件的内容，读不到时返回 null */
    suspend fun imageBytes(path: String): ByteArray? = file?.let { f -> withContext(Dispatchers.IO) { f.image(path) } }

    /** 版心的宽高（像素）：插图解码到这么大就够了 */
    val pageWidth: Int get() = width
    val pageHeight: Int get() = height

    private fun restart(block: suspend () -> Unit) {
        busy = true
        // 排着队做：后来的改动不能把前面还没做完的顶掉
        val before = textJob
        textJob = scope.launch { before?.join(); block() }
    }

    companion object {
        val OWN_CONTENTS get() = say(Say.THE_BOOKS_OWN_CONTENTS)
        /** 一节最多这么多字节，免得没有章节的书一次排几百万字 */
        private const val MAX_SECTION = 120_000
        /** 标题里连着的几个空格只留一个，古登堡的书有五六个全角空格 */
        private val spaces = Regex("([\\s\\u3000\\u00A0])[\\s\\u3000\\u00A0]+")
        /** 搜索和试规则时一批处理多少段 */
        private const val BATCH = 400
    }
}

/** 摘录从 [from] 开始，正好落在一个英文单词中间时挪到下一个词；[at] 前面没有别的词就不挪 */
internal fun wordStart(text: String, from: Int, at: Int): Int {
    fun word(i: Int) = text[i].isLetterOrDigit() && text[i].code < 0x2E80 // 往后是汉字、假名这些，从哪个字开始都行
    if (from == 0 || !word(from - 1)) return from
    var i = from
    while (i < at && word(i)) i++
    return if (i < at) i else from
}
