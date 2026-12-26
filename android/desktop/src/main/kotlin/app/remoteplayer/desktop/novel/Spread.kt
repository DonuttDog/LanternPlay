package app.remoteplayer.desktop.novel

import app.remoteplayer.novel.ReaderPage

/** 同时显示的一页或两页。两页时左边总是一章里的第 1、3、5…页，新的一章从左边开始 */
data class Spread(val left: ReaderPage, val right: ReaderPage?) {
    val last: ReaderPage get() = right ?: left
    val pages: List<ReaderPage> get() = listOfNotNull(left, right)

    companion object {
        /** [page] 所在的那一面 */
        fun of(pages: List<ReaderPage>, page: ReaderPage, two: Boolean): Spread {
            if (!two) return Spread(page, null)
            fun at(index: Int) = pages.firstOrNull { it.section == page.section && it.index == index }
            val first = page.index - page.index % 2
            return Spread(at(first) ?: page, at(first + 1))
        }

        /** 往后（[step] = 1）或往前（-1）的一面；已经排好的几页里没有时返回 null */
        fun next(pages: List<ReaderPage>, now: Spread, step: Int, two: Boolean): Spread? {
            val edge = if (step > 0) now.last else now.left
            val i = pages.indexOfFirst { it.key == edge.key }
            return if (i < 0) null else pages.getOrNull(i + step)?.let { of(pages, it, two) }
        }
    }
}
