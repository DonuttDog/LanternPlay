package app.remoteplayer.util

import com.github.promeg.pinyinhelper.Pinyin as Tiny

/** 按拼音排序，两端用同一份读音表（TinyPinyin），顺序才一样 */
object Pinyin {
    /**
     * 排序用的键，直接比较大小就是拼音顺序：
     * 数字在最前（按数值，「第2集」在「第10集」前），然后英文和汉字混在一起按 A 到 Z，同一个字母里英文在前；
     * 读音相同的字，相同的字排在一起。多音字只取最常用的读音。
     */
    fun key(name: String): String = buildString(name.length * 6) {
        var i = 0
        while (i < name.length) {
            val c = name[i]
            if (c in '0'..'9') {
                var e = i
                while (e < name.length && name[e] in '0'..'9') e++
                val digits = name.substring(i, e)
                val n = digits.trimStart('0')
                // 位数少的数小；数值一样时前导零少的在前
                append('0').append((n.length + 1).toChar()).append(n).append(END).append((digits.length - n.length + 1).toChar())
                i = e
                continue
            }
            val low = c.lowercaseChar()
            if (Tiny.isChinese(c)) append(Tiny.toPinyin(c).lowercase()) else append(low)
            append(END).append(low)
            i++
        }
    }

    private const val END = '\u0000'
}
