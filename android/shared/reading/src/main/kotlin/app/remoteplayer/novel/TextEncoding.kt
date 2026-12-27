package app.remoteplayer.novel

import app.remoteplayer.text.*
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction
import kotlin.math.ln

/**
 * 小说文件的编码。只在中文小说会用到的几种里选，认错了用户可以手动换。
 *
 * GB18030 和 Big5 的打分方法与常用字表来自 ICU4J 的 CharsetRecog_mbcs（Unicode 许可证）。没有直接用整个
 * CharsetDetector：它还会答出日文、俄文等编码，只看开头 8000 字节，而且同分时排在后面的 Big5 会赢过 GB18030。
 */
enum class TextEncoding(private val say: Say?, val charsetName: String) {
    UTF8(null, "UTF-8"),
    GB18030(Say.GBK_GB18030_SIMPLIFIED_CHINESE, "GB18030"),
    BIG5(Say.BIG5_TRADITIONAL_CHINESE, "Big5"),
    UTF16LE(null, "UTF-16LE"),
    UTF16BE(null, "UTF-16BE");

    val label: String get() = say?.let { say(it) } ?: name.replace("UTF", "UTF-").replace("16", "16 ")
    val charset: Charset get() = Charset.forName(charsetName)
    val wide: Boolean get() = this == UTF16LE || this == UTF16BE

    /** 坏字节显示成 �，不影响后面的字。 */
    fun decode(bytes: ByteArray, from: Int, until: Int, decoder: CharsetDecoder = decoder()): String =
        decoder.decode(ByteBuffer.wrap(bytes, from, until - from)).toString()

    /** 解码很多小段时重复用一个：安卓上每次新建都要进系统底层，比解码一行字还慢。不能几个线程同时用 */
    fun decoder(): CharsetDecoder =
        charset.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)

    companion object {
        /** 每处取样的字节数；从头、中、尾各取一段，免得被大段英文或网址开头带偏。 */
        private const val SAMPLE = 32 * 1024

        fun bomLength(bytes: ByteArray, encoding: TextEncoding): Int = when {
            encoding == UTF8 && bytes.startsWith(0xEF, 0xBB, 0xBF) -> 3
            encoding == UTF16LE && bytes.startsWith(0xFF, 0xFE) -> 2
            encoding == UTF16BE && bytes.startsWith(0xFE, 0xFF) -> 2
            else -> 0
        }

        fun detect(bytes: ByteArray): TextEncoding {
            if (bytes.startsWith(0xEF, 0xBB, 0xBF)) return UTF8
            if (bytes.startsWith(0xFF, 0xFE)) return UTF16LE
            if (bytes.startsWith(0xFE, 0xFF)) return UTF16BE
            guessUtf16(bytes)?.let { return it }
            val samples = samples(bytes)
            var valid = 0
            var invalid = 0
            samples.forEach { range -> utf8Score(bytes, range).let { valid += it.first; invalid += it.second } }
            // 个别坏字节不该让整本 UTF-8 变成乱码
            if (invalid == 0 || valid > invalid * 10) return UTF8
            val gb = samples.sumOf { score(bytes, it, GB_COMMON, ::gbNext) }
            val big5 = samples.sumOf { score(bytes, it, BIG5_COMMON, ::big5Next) }
            return if (big5 > gb) BIG5 else GB18030
        }

        /**
         * 没有 BOM 的 UTF-16：GBK、Big5、UTF-8 的正常文字里没有 0 字节，UTF-16 的换行和英文里有。
         * 高低位谁在前不能只比 0 落在哪边，全角空格 U+3000 的 0 在低位，要看拼出来的像不像中英文。
         */
        private fun guessUtf16(bytes: ByteArray): TextEncoding? {
            val size = minOf(bytes.size, SAMPLE) and 1.inv()
            if (size < 4) return null
            if ((0 until size).count { bytes[it].toInt() == 0 } < maxOf(2, size / 1000)) return null
            fun plausible(high: Int): Int {
                var n = 0
                for (i in 0 until size step 2) {
                    val c = ((bytes[i + high].toInt() and 0xFF) shl 8) or (bytes[i + 1 - high].toInt() and 0xFF)
                    if (c == 0x0A || c == 0x0D || c in 0x20..0x7E || c in 0x2010..0x2030 || c in 0x3000..0x303F ||
                        c in 0x4E00..0x9FFF || c in 0xFF00..0xFF60
                    ) n++
                }
                return n
            }
            val little = plausible(1)
            val big = plausible(0)
            if (maxOf(little, big) < size / 2 * 0.7) return null
            return if (little >= big) UTF16LE else UTF16BE
        }

        /** 取样从换行后开始，不会从半个字中间切入。 */
        private fun samples(bytes: ByteArray): List<IntRange> {
            if (bytes.size <= SAMPLE * 3) return listOf(bytes.indices)
            return listOf(0, bytes.size / 2, bytes.size - SAMPLE).map { at ->
                var from = at
                if (at > 0) {
                    val limit = minOf(bytes.size, at + SAMPLE / 2)
                    while (from < limit && bytes[from - 1] != LF) from++
                }
                from until minOf(bytes.size, from + SAMPLE)
            }
        }

        /** 合法和不合法的多字节序列各有多少；取样末尾被切断的那个字不算错。 */
        private fun utf8Score(bytes: ByteArray, range: IntRange): Pair<Int, Int> {
            var valid = 0
            var invalid = 0
            var i = range.first
            while (i <= range.last) {
                val b = bytes[i].toInt() and 0xFF
                val trail = when {
                    b < 0x80 -> { i++; continue }
                    b in 0xC2..0xDF -> 1
                    b in 0xE0..0xEF -> 2
                    b in 0xF0..0xF4 -> 3
                    else -> { invalid++; i++; continue }
                }
                if (i + trail > range.last && range.last < bytes.lastIndex) break
                val ok = (1..trail).all { i + it <= range.last && bytes[i + it].toInt() and 0xC0 == 0x80 }
                if (ok) { valid++; i += trail + 1 } else { invalid++; i++ }
            }
            return valid to invalid
        }

        /** ICU 的打分：常用字越多越像，0 到 100。 */
        internal fun score(bytes: ByteArray, range: IntRange, common: IntArray, next: (ByteArray, Int, Int) -> Long): Double {
            var i = range.first
            var double = 0
            var bad = 0
            var hits = 0
            while (i <= range.last) {
                val r = next(bytes, i, range.last)
                val value = (r shr 8).toInt()
                val length = (r and 0x7F).toInt()
                if (r and 0x80 != 0L) bad++ else if (length > 1) {
                    double++
                    if (length == 2 && common.binarySearch(value) >= 0) hits++
                }
                i += length
            }
            if (double < 20 * bad) return 0.0
            if (double <= 4) return if (bad == 0) 10.0 else 0.0
            return minOf(100.0, ln(hits + 1.0) * 90 / ln(double / 4.0) + 10)
        }

        // 返回值：高位是字的编码值，0x80 位表示出错，低 7 位是长度
        private fun pack(value: Int, length: Int, bad: Boolean = false) =
            (value.toLong() shl 8) or length.toLong() or (if (bad) 0x80L else 0L)

        internal fun gbNext(bytes: ByteArray, at: Int, last: Int): Long {
            fun byte(i: Int) = if (i <= last) bytes[i].toInt() and 0xFF else -1
            val a = byte(at)
            if (a <= 0x80) return pack(a, 1)
            val b = byte(at + 1)
            if (b < 0) return pack(a, 1)
            if (a == 0xFF) return pack(a, 1, bad = true)
            if (b in 0x40..0x7E || b in 0x80..0xFE) return pack(a shl 8 or b, 2)
            if (b in 0x30..0x39 && byte(at + 2) in 0x81..0xFE && byte(at + 3) in 0x30..0x39) return pack(0, 4)
            return pack(a, 1, bad = true)
        }

        internal fun big5Next(bytes: ByteArray, at: Int, last: Int): Long {
            fun byte(i: Int) = if (i <= last) bytes[i].toInt() and 0xFF else -1
            val a = byte(at)
            if (a <= 0x7F) return pack(a, 1)
            val b = byte(at + 1)
            if (b < 0) return pack(a, 1)
            // 比 ICU 严：Big5 的第二个字节没有 0x7F..0xA0，GBK 的字却常落在这里
            if (a !in 0x81..0xFE || !(b in 0x40..0x7E || b in 0xA1..0xFE)) return pack(a, 1, bad = true)
            return pack(a shl 8 or b, 2)
        }

        private const val LF: Byte = 0x0A

        private fun ByteArray.startsWith(vararg head: Int) =
            size >= head.size && head.indices.all { this[it].toInt() and 0xFF == head[it] }

        internal val GB_COMMON = intArrayOf(
        0xa1a1, 0xa1a2, 0xa1a3, 0xa1a4, 0xa1b0, 0xa1b1, 0xa1f1, 0xa1f3, 0xa3a1, 0xa3ac,
        0xa3ba, 0xb1a8, 0xb1b8, 0xb1be, 0xb2bb, 0xb3c9, 0xb3f6, 0xb4f3, 0xb5bd, 0xb5c4,
        0xb5e3, 0xb6af, 0xb6d4, 0xb6e0, 0xb7a2, 0xb7a8, 0xb7bd, 0xb7d6, 0xb7dd, 0xb8b4,
        0xb8df, 0xb8f6, 0xb9ab, 0xb9c9, 0xb9d8, 0xb9fa, 0xb9fd, 0xbacd, 0xbba7, 0xbbd6,
        0xbbe1, 0xbbfa, 0xbcbc, 0xbcdb, 0xbcfe, 0xbdcc, 0xbecd, 0xbedd, 0xbfb4, 0xbfc6,
        0xbfc9, 0xc0b4, 0xc0ed, 0xc1cb, 0xc2db, 0xc3c7, 0xc4dc, 0xc4ea, 0xc5cc, 0xc6f7,
        0xc7f8, 0xc8ab, 0xc8cb, 0xc8d5, 0xc8e7, 0xc9cf, 0xc9fa, 0xcab1, 0xcab5, 0xcac7,
        0xcad0, 0xcad6, 0xcaf5, 0xcafd, 0xccec, 0xcdf8, 0xceaa, 0xcec4, 0xced2, 0xcee5,
        0xcfb5, 0xcfc2, 0xcfd6, 0xd0c2, 0xd0c5, 0xd0d0, 0xd0d4, 0xd1a7, 0xd2aa, 0xd2b2,
        0xd2b5, 0xd2bb, 0xd2d4, 0xd3c3, 0xd3d0, 0xd3fd, 0xd4c2, 0xd4da, 0xd5e2, 0xd6d0,
        )

        internal val BIG5_COMMON = intArrayOf(
        0xa140, 0xa141, 0xa142, 0xa143, 0xa147, 0xa149, 0xa175, 0xa176, 0xa440, 0xa446,
        0xa447, 0xa448, 0xa451, 0xa454, 0xa457, 0xa464, 0xa46a, 0xa46c, 0xa477, 0xa4a3,
        0xa4a4, 0xa4a7, 0xa4c1, 0xa4ce, 0xa4d1, 0xa4df, 0xa4e8, 0xa4fd, 0xa540, 0xa548,
        0xa558, 0xa569, 0xa5cd, 0xa5e7, 0xa657, 0xa661, 0xa662, 0xa668, 0xa670, 0xa6a8,
        0xa6b3, 0xa6b9, 0xa6d3, 0xa6db, 0xa6e6, 0xa6f2, 0xa740, 0xa751, 0xa759, 0xa7da,
        0xa8a3, 0xa8a5, 0xa8ad, 0xa8d1, 0xa8d3, 0xa8e4, 0xa8fc, 0xa9c0, 0xa9d2, 0xa9f3,
        0xaa6b, 0xaaba, 0xaabe, 0xaacc, 0xaafc, 0xac47, 0xac4f, 0xacb0, 0xacd2, 0xad59,
        0xaec9, 0xafe0, 0xb0ea, 0xb16f, 0xb2b3, 0xb2c4, 0xb36f, 0xb44c, 0xb44e, 0xb54c,
        0xb5a5, 0xb5bd, 0xb5d0, 0xb5d8, 0xb671, 0xb7ed, 0xb867, 0xb944, 0xbad8, 0xbb44,
        0xbba1, 0xbdd1, 0xc2c4, 0xc3b9, 0xc440, 0xc45f,
        )
    }
}
