package app.remoteplayer.novel

import app.remoteplayer.ui.Palette

// 界面上要用的几个小计算，手机和电脑一样

/** 全书进度：一位小数；没看完不显示 100% */
fun percent(fraction: Float): String {
    val tenths = (fraction.coerceIn(0f, 1f) * 1000).toInt().let { if (fraction < 1f) it.coerceAtMost(999) else it }
    return if (tenths % 10 == 0) "${tenths / 10}%" else "${tenths / 10}.${tenths % 10}%"
}

/** 滑块的值对齐到 [step] 的整数倍 */
fun snap(v: Float, range: ClosedFloatingPointRange<Float>, step: Float): Float {
    val n = Math.round((v - range.start) / step)
    // 先放大再取整，免得 1.8 变成 1.8000001，存进去的值就不相等了
    return (Math.round((range.start + n * step) * 1000) / 1000f).coerceIn(range)
}

/** 有没有汉字：没有的书名在封面上横排 */
fun hasHan(s: String) = s.codePoints().anyMatch(Character::isIdeographic)

/**
 * 印在封面上的书名：书名号、作者名、括号里的说明和开头的编号不算。
 * 紧挨着书名的数字分不清是不是编号，只去掉 01 这种。没有汉字的原样用
 */
fun coverName(title: String): String {
    if (!hasHan(title)) return title.replace('_', ' ')
    return Regex("《([^》]+)》").find(title)?.groupValues?.get(1)
        ?: title.replace(Regex("[(（\\[【].*?[)）\\]】]"), "").replace(Regex("^\\s*(\\d+[\\s.、_-]+(?=\\D)|0\\d(?=\\p{IsHan}))"), "").split(Regex("作者|_|—| by ")).first().trim().ifEmpty { title }
}

/** 书名要不要竖着印：没有汉字的、夹着英文单词的（C++ Primer 中文版）横着印才读得通。单个字母不算（V字仇杀队） */
fun isVertical(name: String) = hasHan(name) && !Regex("[A-Za-z]{2,}").containsMatchIn(name)

/** 竖着印时放得下的八个字，标点不算 */
fun coverText(title: String): List<String> {
    val name = coverName(title)
    val out = mutableListOf<String>()
    var i = 0
    while (i < name.length && out.size < 8) {
        val n = Character.charCount(name.codePointAt(i))
        if (Character.isLetterOrDigit(name.codePointAt(i))) out += name.substring(i, i + n)
        i += n
    }
    return out.ifEmpty { listOf("书") }
}
