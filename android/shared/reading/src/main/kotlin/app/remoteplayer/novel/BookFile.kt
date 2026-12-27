package app.remoteplayer.novel

import app.remoteplayer.text.*
import org.jsoup.nodes.Element
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** 量图片的宽高（像素），不是能显示的图片时返回 null。安卓和电脑各用自己的办法。 */
typealias ImageSizer = (InputStream) -> Pair<Int, Int>?

/** EPUB、DOCX 文件。它们都是压缩包，[book] 打开时就读好，插图要显示时才读。用完要关。 */
class BookFile private constructor(private val zip: BookZip, val book: ParsedBook) : Closeable by zip {
    /** 读一张插图；读不到时返回 null */
    fun image(path: String): ByteArray? = runCatching { zip.read(path, MAX_IMAGE) }.getOrNull()

    companion object {
        private const val MAX_IMAGE = 32 * 1024 * 1024

        /** @throws BookException 打不开 */
        fun open(file: File, sizer: ImageSizer): BookFile {
            val zip = BookZip.open(file)
            try {
                val book = when {
                    "META-INF/container.xml" in zip || zip.names.any { it.endsWith(".opf", true) } -> EpubReader(zip, sizer).read()
                    "[Content_Types].xml" in zip -> DocxReader(zip, sizer).read()
                    else -> throw BookException(say(Say.NO_BOOK_CONTENT_FOUND_IN_THIS_FILE))
                }
                if (book.size == 0) throw BookException(say(Say.THIS_BOOK_HAS_NO_TEXT))
                return BookFile(zip, book)
            } catch (e: Throwable) {
                zip.close()
                throw when (e) {
                    is BookException, is OutOfMemoryError -> e
                    is Exception -> BookException(say(Say.THIS_BOOK_IS_DAMAGED_AND_CANT_BE_OPENED)).apply { initCause(e) }
                    else -> e
                }
            }
        }
    }
}

internal class BookZip private constructor(private val zip: ZipFile) : Closeable by zip {
    val names: List<String> = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
    /** 有些书目录里写的大小写、斜杠和压缩包里的不一样 */
    private val loose by lazy { names.associateBy { it.replace('\\', '/').lowercase() } }

    private fun real(name: String): String? = if (zip.getEntry(name) != null) name else loose[name.lowercase()]
    operator fun contains(name: String) = real(name) != null

    /** 没有这个文件时返回 null。比 [limit] 大的不读，免得一个很小的压缩包撑爆内存。 */
    fun read(name: String, limit: Int = MAX_TEXT): ByteArray? {
        val out = ByteArrayOutputStream()
        (stream(name) ?: return null).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > limit) throw BookException(say(Say.THIS_BOOK_IS_TOO_LARGE_TO_OPEN))
                out.write(buffer, 0, n)
            }
        }
        return out.toByteArray()
    }

    fun stream(name: String): InputStream? = real(name)?.let { zip.getInputStream(zip.getEntry(it)) }

    companion object {
        private const val MAX_TEXT = 64 * 1024 * 1024

        fun open(file: File): BookZip {
            val head = file.inputStream().use { input -> ByteArray(4).also { input.read(it) } }
            // 老式 DOC 和加了密码的 DOCX 都是这个开头
            if (head.contentEquals(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())))
                throw BookException(say(Say.THIS_IS_AN_OLD_DOC_FILE_OR_IT_HAS_A))
            return BookZip(
                try {
                    ZipFile(file)
                } catch (e: ZipException) {
                    // 文件名不是 UTF-8 的压缩包
                    try { ZipFile(file, Charset.forName("GB18030")) } catch (_: ZipException) { throw BookException(say(Say.THIS_FILE_IS_DAMAGED_OR_WASNT_FULLY)) }
                } catch (e: IllegalArgumentException) {
                    throw BookException(say(Say.THIS_FILE_IS_DAMAGED_OR_WASNT_FULLY))
                },
            )
        }

        /** 从 [base] 这个文件出发，[href] 指的是哪个文件（不含 # 后面的） */
        fun resolve(base: String, href: String): String {
            val raw = href.substringBefore('#').substringBefore('?')
            val path = runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw).replace('\\', '/')
            if (path.isEmpty()) return base
            val parts = ArrayList<String>()
            if (!path.startsWith('/')) parts += base.split('/').dropLast(1)
            for (p in path.split('/')) when (p) {
                "", "." -> {}
                ".." -> parts.removeLastOrNull()
                else -> parts += p
            }
            return parts.joinToString("/")
        }
    }
}

/** 不管命名空间前缀，按名字找下面所有的元素 */
internal fun Element.named(name: String): List<Element> = allElements.filter { it.tagName().substringAfter(':').equals(name, true) }
