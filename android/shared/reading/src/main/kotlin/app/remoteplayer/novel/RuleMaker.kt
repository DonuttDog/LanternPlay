package app.remoteplayer.novel

private const val DIGITS = "0-9０-９零〇○一二两三四五六七八九十百千万"
private val number = Regex("[$DIGITS]+")

/**
 * 照一行标题的样子写一条章节规则：号码换成任意数字，号码前面和紧跟着的一个字照原样，后面的标题随意。
 * 没有号码的（楔子、尾声）就只认这一行。
 */
fun ruleLike(line: String): String {
    val title = line.trim { it.isWhitespace() || Character.isSpaceChar(it) }
    val n = number.find(title)
    // 号码离开头太远，多半是标题里碰巧有数字
    if (n == null || n.range.first > 10) return "^[ \\t　]*${escape(title)}[ \\t　]*$"
    val before = title.substring(0, n.range.first)
    val after = title.substring(n.range.last + 1)
    val unit = after.trimStart(' ', '　').take(1)
    val gap = if (after.length > after.trimStart(' ', '　').length) "[ 　]*" else ""
    // 「第1章」「1.」的单位是标志；「12 夜雨」里空格后面就是标题了，不能写死
    val mark = if (gap.isEmpty() || before.isNotEmpty() && unit.isNotEmpty() && unit in UNITS) gap + escape(unit) else "[ 　]+"
    return "^[ \\t　]*${escape(before)}[$DIGITS]{1,12}$mark.{0,40}$"
}

private const val UNITS = "章节回话卷集部篇"

private fun escape(s: String) = buildString { s.forEach { if (it in "\\^$.|?*+()[]{}") append('\\'); append(it) } }
