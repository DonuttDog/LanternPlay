package app.remoteplayer.util

import app.remoteplayer.data.MediaType
import app.remoteplayer.text.*
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 与服务端 index 包一致的扩展名和文件规则（小写，带点）。三端共用的样例在仓库根目录 testdata/rules.json，见 RulesTest。 */
object MediaExts {
    val video = setOf(".mp4", ".mkv", ".mov", ".avi", ".webm", ".wmv", ".flv", ".ts", ".m2ts", ".m4v", ".mpg", ".mpeg", ".3gp", ".rmvb", ".rm", ".vob")
    val music = setOf(".mp3", ".flac", ".wav", ".m4a", ".aac", ".ogg", ".oga", ".opus", ".ape", ".wma", ".alac", ".aiff", ".aif", ".dsf", ".wv")
    val image = setOf(".jpg", ".jpeg", ".jfif", ".png", ".gif", ".webp", ".bmp", ".heic", ".heif", ".avif", ".tif", ".tiff")
    val book = setOf(".txt", ".epub", ".docx")
    val subs = setOf(".srt", ".ass", ".ssa", ".vtt")
    /** 电脑播放器（mpv）还能直接加载的图形字幕：拖进播放器、播放电脑本地文件时用；列媒体库仍按 [subs] */
    val playerSubs = subs + setOf(".sub", ".sup")

    fun ext(name: String): String = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it".lowercase() }
    fun stem(name: String): String = name.substringBeforeLast('.').lowercase()

    /** 不是媒体文件时返回 null */
    fun typeOf(name: String): MediaType? = when (ext(name)) {
        in video -> MediaType.VIDEO
        in music -> MediaType.AUDIO
        in image -> MediaType.IMAGE
        in book -> MediaType.BOOK
        else -> null
    }

    /**
     * 说明、网址、解压密码之类的小文本，不当小说列出来（折叠在文件夹最下面）：不到 3 KB 的，或名字像说明、又不到 50 KB 的。
     * 只看 TXT，以后别的电子书格式不受影响。与服务端 index.IsNote 一致，电脑上数小说本数时也不算它们。
     */
    fun isNote(name: String, size: Long): Boolean =
        ext(name) == ".txt" && (size < 3 * 1024 || size < 50 * 1024 && stem(name).let { s -> noteWords.any { it in s } })
    private val noteWords = listOf("说明", "必读", "须知", "更新日志", "解压密码", "下载地址", "网址", "免责声明", "使用方法", "安装方法", "readme", "read me", "changelog", "license")

    private val coverStems = setOf("cover", "folder", "front", "back", "album", "albumart", "albumartsmall", "封面")

    /** 有歌曲的文件夹里，一张图片是不是专辑封面（固定名字，或与某首歌同名）。它们不当成图片列出来。[songs] 是歌曲的 [stem] */
    fun isCover(name: String, songs: Set<String>): Boolean = songs.isNotEmpty() && stem(name).let { it in coverStems || it in songs || it.startsWith("albumart_") }

    /** 系统隐藏、回收站、群晖缩略图之类的名字不扫描 */
    fun skip(name: String) = name.startsWith(".") || name.startsWith("$") || name.lowercase() in skipNames
    private val skipNames = setOf("system volume information", "@eadir", "#recycle", "thumbs.db", "desktop.ini")

    /** 字幕 [sub] 是不是视频 [video] 的：同名，或「同名.语言」（电影.zh.srt），不区分大小写。「电影2.srt」不属于「电影.mkv」 */
    fun subtitleFor(video: String, sub: String): Boolean {
        val base = stem(video); val s = stem(sub)
        return s == base || s.startsWith("$base.")
    }

    /** [subs] 里属于视频 [video] 的字幕，保持原顺序 */
    fun subsFor(video: String, subs: List<String>): List<String> = subs.filter { subtitleFor(video, it) }

    /** 文件夹封面图片的名字和格式，越靠前越优先 */
    val FOLDER_COVER_NAMES = listOf("cover", "folder", "front", "封面", "album", "albumart", "albumartsmall")
    val COVER_EXTS = listOf(".jpg", ".jpeg", ".png", ".webp")

    /** 从文件名里挑出文件夹封面图片（不区分大小写）；没有时返回 null */
    fun pickFolderCover(names: List<String>): String? = names
        .map { n -> n to (FOLDER_COVER_NAMES.indexOf(stem(n)) to COVER_EXTS.indexOf(ext(n))) }
        .filter { (_, r) -> r.first >= 0 && r.second >= 0 }
        .minByOrNull { (_, r) -> r.first * COVER_EXTS.size + r.second }?.first
}

/** 自然排序：“第2集” 排在 “第10集” 前面，不区分大小写；数值相同时前导零少的在前（与服务端 NaturalLess 一致）。 */
object NaturalOrder : Comparator<String> {
    private fun Char.ascii() = this in '0'..'9'

    override fun compare(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.ascii() && cb.ascii()) {
                var ei = i; while (ei < a.length && a[ei].ascii()) ei++
                var ej = j; while (ej < b.length && b[ej].ascii()) ej++
                val ra = a.substring(i, ei); val rb = b.substring(j, ej)
                val na = ra.trimStart('0'); val nb = rb.trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb); if (c != 0) return c
                if (ra.length != rb.length) return ra.length - rb.length // 数值相同：前导零少的在前
                i = ei; j = ej
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar()); if (c != 0) return c
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}

/** 文本解码：带 BOM 的 UTF-8/UTF-16、合法 UTF-8，否则按 GB18030（兼容 GBK）。 */
object TextDecode {
    fun decode(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        return strictUtf8(b) ?: String(b, Charset.forName("GB18030"))
    }

    class CannotEncode(message: String) : Exception(message), Said

    /**
     * 把 [original] 改成 [text] 后要写回的内容，编码和文件头（BOM）都照原样。
     * 认不准原来的编码（写回会弄坏没改的行），或这种编码写不出新的字时，抛出 [CannotEncode]，不能写。
     */
    fun encodeLike(original: ByteArray, text: String): ByteArray {
        fun encode(s: String): ByteArray? {
            val cs = charsetOf(original)
            val bom = when {
                cs == Charsets.UTF_16LE || cs == Charsets.UTF_16BE -> 2
                original.size >= 3 && original[0] == 0xEF.toByte() && original[1] == 0xBB.toByte() && original[2] == 0xBF.toByte() -> 3
                else -> 0
            }
            val out = try {
                cs.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(s))
            } catch (_: CharacterCodingException) { return null }
            return original.copyOf(bom) + ByteArray(out.remaining()).also(out::get)
        }
        if (encode(decode(original))?.contentEquals(original) != true) throw CannotEncode(say(Say.CANT_TELL_THIS_LYRICS_FILES_ENCODING))
        return encode(text) ?: throw CannotEncode(say(Say.THIS_LYRICS_FILES_ENCODING_CANT_STORE))
    }

    /** 原文件的编码，写回时沿用 */
    fun charsetOf(b: ByteArray): Charset = when {
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> Charsets.UTF_16LE
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> Charsets.UTF_16BE
        strictUtf8(b) != null || (b.size >= 3 && b[0] == 0xEF.toByte()) -> Charsets.UTF_8
        else -> Charset.forName("GB18030")
    }

    private fun strictUtf8(b: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: CharacterCodingException) { null }
}

/** 字幕整体平移（与服务端 subshift 一致）：offsetMs 为正表示推后出现。支持 srt / vtt / ass / ssa。 */
object SubShift {
    private val srt = Regex("""(\d{1,2}):(\d{2}):(\d{2})([,.])(\d{3})""")
    private val ass = Regex("""^(Dialogue:\s*[^,]*,)(\d+):(\d{2}):(\d{2})\.(\d{2}),(\d+):(\d{2}):(\d{2})\.(\d{2}),""", RegexOption.MULTILINE)

    fun shift(text: String, ext: String, offsetMs: Long): String {
        if (offsetMs == 0L) return text
        return when (ext.lowercase().removePrefix(".")) {
            "ass", "ssa" -> ass.replace(text) { m ->
                val g = m.groupValues
                fun cs(h: String, mi: String, s: String, c: String) = ((h.toLong() * 3600 + mi.toLong() * 60 + s.toLong()) * 100 + c.toLong()) * 10
                val a = (cs(g[2], g[3], g[4], g[5]) + offsetMs).coerceAtLeast(0)
                val b = (cs(g[6], g[7], g[8], g[9]) + offsetMs).coerceAtLeast(0)
                g[1] + assTime(a) + "," + assTime(b) + ","
            }
            else -> text.lineSequence().joinToString("\n") { line ->
                if (!line.contains("-->")) line
                else srt.replace(line) { m ->
                    val g = m.groupValues
                    val ms = ((g[1].toLong() * 3600 + g[2].toLong() * 60 + g[3].toLong()) * 1000 + g[5].toLong() + offsetMs).coerceAtLeast(0)
                    "%02d:%02d:%02d%s%03d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, g[4], ms % 1000)
                }
            }
        }
    }

    private fun assTime(ms: Long) = "%d:%02d:%02d.%02d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms / 10 % 100)
}

/** 修改 .lrc 中某个时间点那一行的文字（手机本机歌词用；电脑上的由服务端改）。 */
object LrcEdit {
    private val tag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    class NotFound : Exception(say(Say.COULDNT_FIND_THIS_LINE_IN_THE_LYRICS)), Said

    /** [timeMs] 是已扣除 [offset:] 的时间（与服务端约定一致）。返回修改后的全文。 */
    fun edit(text: String, timeMs: Long, oldText: String, newText: String): String {
        // 同一时间点的多行（原文 + 翻译）：逐行替换，行数必须一致
        if (oldText.contains('\n') || newText.contains('\n')) {
            val olds = oldText.split('\n')
            val news = newText.replace("\r", "").split('\n')
            require(olds.size == news.size) { say(Say.KEEP_THE_SAME_NUMBER_OF_LINES) }
            return olds.indices.fold(text) { acc, k -> if (olds[k].trim() == news[k].trim()) acc else editOne(acc, timeMs, olds[k], news[k]) }
        }
        return editOne(text, timeMs, oldText, newText)
    }

    private fun editOne(text: String, timeMs: Long, oldText: String, newText: String): String {
        require(!newText.contains('\n') && !newText.contains('\r')) { say(Say.LYRICS_CANT_CONTAIN_LINE_BREAKS) }
        val offset = offsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val nl = if (text.contains("\r\n")) "\r\n" else "\n"
        val lines = text.split(Regex("\r?\n")).toMutableList()
        for ((i, line) in lines.withIndex()) {
            val tags = tag.findAll(line).toList()
            if (tags.isEmpty() || tags.first().range.first != 0) continue
            // 连续的时间标签之后才是文字
            var end = 0
            for (t in tags) { if (t.range.first == end) end = t.range.last + 1 else break }
            val body = line.substring(end)
            if (body.trim() != oldText.trim()) continue
            val hit = tags.takeWhile { it.range.last < end }.any { t ->
                val g = t.groupValues
                val frac = g[3].let { if (it.isEmpty()) 0L else (it + "00").take(3).toLong() }
                val ms = (g[1].toLong() * 60 + g[2].toLong()) * 1000 + frac - offset
                kotlin.math.abs(ms - timeMs) <= 10
            }
            if (hit) {
                lines[i] = line.substring(0, end) + newText.trim()
                return lines.joinToString(nl)
            }
        }
        throw NotFound()
    }
}
