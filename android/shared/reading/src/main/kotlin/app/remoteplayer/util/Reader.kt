package app.remoteplayer.util

import app.remoteplayer.data.ReadSpot
import app.remoteplayer.text.*

/** 看图的阅读方式，按文件夹记住 */
enum class ReadMode(private val say: Say, private val used: Say) {
    LTR(Say.SWIPE_SIDEWAYS, Say.PICTURES_WESTERN_COMICS),
    RTL(Say.RIGHT_TO_LEFT, Say.MANGA),
    VERTICAL(Say.SCROLL_DOWN, Say.WEBTOONS);

    val title get() = say(say)
    /** 哪种书用 */
    val hint get() = say(used)
}

object Reader {
    /**
     * 点在屏幕哪里（[fx]、[fy] 是 0..1 的相对位置）：-1 上一张，1 下一张，0 中间（显示/隐藏按钮）。
     * 左右各 30% 翻页，从右往左时反过来；竖向滚动时上面 30% 也是往回、下面 30% 往后（L 形）。
     */
    fun zone(fx: Float, fy: Float, mode: ReadMode): Int {
        if (mode == ReadMode.VERTICAL) {
            if (fy < 0.3f) return -1
            if (fy > 0.7f) return 1
        }
        val d = when { fx < 0.3f -> -1; fx > 0.7f -> 1; else -> 0 }
        return if (mode == ReadMode.RTL) -d else d
    }

    /** 从点开的那张算起翻过这么多张，就当作真的在这里看了，不再留着「回到第 N 张」 */
    const val SETTLED = 4

    /** 点开第 [at] 张时，原来看到哪张（能回去的），没有就是 -1。连着误点几次，回到的仍是最早那张 */
    fun before(old: ReadSpot?, at: Int): Int {
        if (old == null) return -1
        val from = if (old.before >= 0) old.before else old.index
        // 才看第一张、已经看完了、或者点的就是那张：没什么好回去的
        return if (from <= 0 || from >= old.count - 1 || from == at) -1 else from
    }

    /** 上级文件夹的默认方式的键：在一话里选了日漫，同一部的其它话也跟着用 */
    fun childrenKey(parentKey: String) = "$parentKey/*"

    /** 这个文件夹用哪种方式：自己选过的 > 同级文件夹选过的 > 左右翻页 */
    fun modeOf(modes: Map<String, String>, folderKey: String, parentKey: String): ReadMode =
        (modes[folderKey] ?: modes[childrenKey(parentKey)])?.let { n -> ReadMode.entries.firstOrNull { it.name == n } } ?: ReadMode.LTR

    private val photo = Regex("(?i)^(img|dsc|dscn|dscf|pxl|mvimg|vid|screenshot|screen shot|wechat|wx_camera|mmexport|微信|截图|屏幕截图|照片|photo|p_?\\d{8})")
    private val page = Regex("^(?:\\D*|.*[\\s_.\\-(\\[第p])0*(\\d{1,4})(?:[\\s_-]+\\d{1,4})?\\s*[页頁)\\]]?$")
    private val dated = Regex("^(19|20)\\d{2}([\\s年.\\-_/]|$)")

    /**
     * 这个图片文件夹是不是漫画：首页大图只放漫画，不放照片。
     * 选过日漫或条漫的一定是；否则看文件名，漫画的页是从头编号的（003.jpg），照片是相机起的名字，或放在按日期命名的文件夹里。
     * 认不准时当作不是。[path] 是看到的那张，[count] 是一共几张
     */
    fun isComic(path: String, count: Int, mode: ReadMode = ReadMode.LTR): Boolean {
        if (mode != ReadMode.LTR) return true
        val name = Format.stripExt(Format.nameOf(path))
        if (photo.containsMatchIn(name) || dated.containsMatchIn(Format.nameOf(Format.parentOf(path)))) return false
        // 编号不会比张数大多少（跨页、封面另算几张）
        return (page.find(name)?.groupValues?.get(1)?.toInt() ?: return false) <= count + count / 10 + 3
    }

    /** 记录太多时只留最近的 [max] 个 */
    fun <T> trim(m: Map<String, T>, max: Int, updated: (T) -> Long): Map<String, T> =
        if (m.size <= max) m else m.entries.sortedByDescending { updated(it.value) }.take(max).associate { it.key to it.value }
}
