package app.remoteplayer.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Format {
    fun time(ms: Long): String {
        if (ms < 0) return "--:--"
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
    fun date(ms: Long): String = dateFmt.format(Date(ms))

    fun stripExt(name: String): String {
        val i = name.lastIndexOf('.')
        return if (i > 0) name.substring(0, i) else name
    }

    fun ext(name: String): String {
        val i = name.lastIndexOf('.')
        return if (i >= 0) name.substring(i + 1).lowercase() else ""
    }

    fun parentOf(path: String): String {
        val i = path.lastIndexOf('/')
        return if (i >= 0) path.substring(0, i) else ""
    }

    /** "3 个视频 · 12 首歌 · 2 个文件夹"，没有的部分不写；全是 0 时写 "空文件夹" */
    /** [books]：把小说也算上（手机上关掉了「显示小说」的库不算）；不算时只有小说的文件夹也不写成空的 */
    fun counts(c: app.remoteplayer.data.Counted, books: Boolean = false): String =
        if (!books && c.books > 0 && c.videos + c.songs + c.images + c.folders == 0) "${c.books} 本小说（没有显示）"
        else if (books && c.notes > 0 && c.videos + c.songs + c.images + c.folders + c.books == 0) "${c.notes} 个说明类文本"
        else counts(c.videos, c.songs, c.images, c.folders, if (books) c.books else 0)

    fun counts(videos: Int, songs: Int, images: Int, folders: Int, books: Int = 0): String = listOfNotNull(
        videos.takeIf { it > 0 }?.let { "$it 个视频" },
        songs.takeIf { it > 0 }?.let { "$it 首歌" },
        images.takeIf { it > 0 }?.let { "$it 张图片" },
        books.takeIf { it > 0 }?.let { "$it 本小说" },
        folders.takeIf { it > 0 }?.let { "$it 个文件夹" },
    ).joinToString(" · ").ifEmpty { "空文件夹" }

    /** 视频还剩多久：不到一分钟的，看过九成才说「快看完了」，短片刚开头就不这么写 */
    fun remaining(posMs: Long, durMs: Long): String {
        val left = (durMs - posMs).coerceAtLeast(0)
        return if (left >= 60_000) "剩余 ${left / 60_000} 分钟" else if (posMs >= durMs * 0.9) "快看完了" else "剩余 ${left / 1000} 秒"
    }

    /** 库卡片上的一行：只写数量最多的两类，窄卡片里才放得下；还有别的就在后面加「等」，免得以为没扫到 */
    fun brief(c: app.remoteplayer.data.Counted, books: Boolean = true): String {
        val all = listOf(c.videos to "个视频", c.songs to "首歌", c.images to "张图片", (if (books) c.books else 0) to "本小说").filter { it.first > 0 }.sortedByDescending { it.first }
        return all.take(2).joinToString(" · ") { "${it.first} ${it.second}" }.ifEmpty { return counts(c, books) } + if (all.size > 2) " 等" else ""
    }

    private val release = Regex("(?i)(?<![a-z0-9])(2160p|1080[pi]|720p|480p|4k|uhd|hdr(10)?|web[- .]?(dl|rip)|blu-?ray|bdrip|brrip|dvdrip|hdtv|remux|x26[45]|h\\.?26[45]|hevc|avc|aac|flac|dts|ddp?5\\.1)(?![a-z0-9]).*")
    private val tagged = Regex("[\\[【](?=[^\\]】]*(字幕|中字|双语|国语|粤语|(?i:1080|720|2160|x26|hevc|web|bd|gb|big5)))[^\\]】]*[\\]】]")

    private val episode = Regex("(?i)第\\s*[0-9零一二三四五六七八九十百]+\\s*[季部集话話回期]|(?<![a-z0-9])(s\\d{1,2}[ ._]?e\\d{1,4}|ep?\\d{1,4})(?![a-z0-9])|[\\[【]\\d{1,3}[]】]")

    /** 大标题里的视频名：去掉「1080p.WEB-DL.x264」这类片源信息，点和下划线换成空格；写在片源信息后面的第几集留着。去完不剩什么时用原名 */
    fun videoTitle(name: String): String {
        val clean = name.replace(tagged, " ")
        val cut = clean.replace(release, "")
        val words = if (' ' in cut.trim()) cut else cut.replace('.', ' ').replace('_', ' ')
        val tail = release.find(clean)?.value.orEmpty().let { t -> episode.findAll(t).joinToString("") { " " + it.value.trim('[', ']', '【', '】') } }
        if (words.isBlank()) return name
        return (words.trimEnd(' ', '-', '.', '_', '(', '[') + tail).replace(Regex("\\s+"), " ").trim(' ', '-', '.', '_').trimEnd(' ', '(', '[').ifEmpty { name }
    }

    /**
     * 一列视频的名字：都去掉片源信息。去完有重名的（同一部的 1080p 和 4K）就还用原名，不然分不出是哪个。
     * 键是传进来的名字（不带扩展名）
     */
    fun videoTitles(names: List<String>): Map<String, String> {
        val clean = names.associateWith(::videoTitle)
        val times = names.distinct().groupingBy { clean.getValue(it) }.eachCount()
        return clean.mapValues { (name, title) -> if (times.getValue(title) > 1) name else title }
    }

    fun nameOf(path: String): String = path.substringAfterLast('/')
}
