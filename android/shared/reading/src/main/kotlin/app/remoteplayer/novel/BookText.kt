package app.remoteplayer.novel

/**
 * 一本 TXT。先按换行字节切成段，看到哪段才解码哪段。
 *
 * GB18030、Big5、UTF-8 的多字节字里都不会出现换行字节，所以在它们之间换编码，段的编号不变，
 * 阅读位置也就不会丢。UTF-16 的换行是两个字节，要另外切。
 */
class BookText(private val bytes: ByteArray, val encoding: TextEncoding) : Book {
    /** 认章节和认折行会同时读 */
    private val decoders = object : ThreadLocal<java.nio.charset.CharsetDecoder>() {
        override fun initialValue() = encoding.decoder()
    }

    /** 段落结尾的字符，[split] 里定 */
    private var mark = '\n'

    /** 每段的起始字节，最后多一个文件末尾。 */
    private val starts: IntArray = split()

    override val size: Int get() = starts.size - 1
    override val byteCount: Int get() = bytes.size

    /** 某段在全书里的位置，0 到 1。 */
    override fun fraction(paragraph: Int): Float =
        if (bytes.isEmpty()) 0f else starts[paragraph.coerceIn(0, size)].toFloat() / bytes.size

    override fun paragraphAt(fraction: Float): Int {
        val at = starts.binarySearch((bytes.size * fraction.toDouble()).toInt())
        return (if (at >= 0) at else -at - 2).coerceIn(0, maxOf(0, size - 1))
    }

    override fun byteLength(from: Int, until: Int): Int = starts[until] - starts[from]

    /** 不含换行符。 */
    override operator fun get(paragraph: Int): String =
        encoding.decode(bytes, starts[paragraph], starts[paragraph + 1], decoders.get()!!).trimEnd('\n', '\r')

    /** 一次解码一大块再切开。坏字节让切出来的段数对不上时，还是一段一段来 */
    override fun lines(from: Int, until: Int): List<String> {
        if (from >= until) return emptyList()
        val text = encoding.decode(bytes, starts[from], starts[until], decoders.get()!!)
        val out = ArrayList<String>(until - from)
        var at = 0
        while (at < text.length) {
            val end = text.indexOf(mark, at).let { if (it < 0) text.length else it }
            out += text.substring(at, end).trimEnd('\n', '\r')
            at = end + 1
        }
        return if (out.size == until - from) out else super.lines(from, until)
    }

    private fun split(): IntArray {
        val first = TextEncoding.bomLength(bytes, encoding)
        var out = IntArray(1024)
        var n = 0
        fun add(at: Int) {
            if (n == out.size) out = out.copyOf(n * 2)
            out[n++] = at
        }
        add(first)
        if (encoding.wide) {
            val low = if (encoding == TextEncoding.UTF16LE) 0 else 1
            var i = first
            while (i + 1 < bytes.size) {
                if (bytes[i + low] == LF && bytes[i + 1 - low].toInt() == 0) add(i + 2)
                i += 2
            }
        } else {
            // 只有回车没有换行的老式文件按回车切
            val end = if (LF in bytes) LF else CR
            mark = end.toInt().toChar()
            for (i in first until bytes.size) if (bytes[i] == end) add(i + 1)
        }
        if (out[n - 1] < bytes.size) add(bytes.size)
        if (n == 1) add(bytes.size)
        return out.copyOf(n)
    }

    private companion object {
        const val LF: Byte = 0x0A
        const val CR: Byte = 0x0D
    }
}
