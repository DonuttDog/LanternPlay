package app.remoteplayer

import app.remoteplayer.novel.Papers
import app.remoteplayer.novel.coverName
import app.remoteplayer.novel.coverText
import app.remoteplayer.novel.isVertical
import app.remoteplayer.novel.percent
import app.remoteplayer.novel.ruleLike
import app.remoteplayer.novel.snap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelUiTest {
    @Test fun 每种配色的正文都看得清() {
        (Papers.day + Papers.night).forEach { p ->
            assertTrue(p.title, Papers.contrast(p.seeds.bg, p.seeds.fg) >= 6.0)
        }
    }

    @Test fun 自定义配色按底色分深浅() {
        assertTrue(Papers.custom(0xFF102030, 0xFFCCCCCC).dark)
        assertTrue(!Papers.custom(0xFFEEDDCC, 0xFF222222).dark)
    }

    @Test fun 没看完不显示百分之百() {
        assertEquals("0%", percent(0f))
        assertEquals("2.6%", percent(0.0262f))
        assertEquals("99.9%", percent(0.99999f))
        assertEquals("100%", percent(1f))
    }

    @Test fun 滑块的值对齐到档位() {
        assertEquals(1.8f, snap(1.8123f, 1f..3f, 0.1f))
        assertEquals(3f, snap(9f, 1f..3f, 0.1f))
    }

    @Test fun 封面只取书名() {
        assertEquals("红楼梦", coverText("《红楼梦》作者：曹雪芹").joinToString(""))
        assertEquals("三国演义", coverText("三国演义（校对版）").joinToString(""))
        assertEquals("红楼梦", coverText("01 红楼梦").joinToString(""))
        assertEquals("红楼梦", coverText("01红楼梦").joinToString(""))
        assertEquals("3体", coverText("3体").joinToString(""))
        assertEquals("V字仇杀队", coverText("V字仇杀队").joinToString(""))
        assertEquals("81号农场", coverText("81号农场").joinToString(""))
        assertEquals("2001太", coverText("2001太空漫游").joinToString("").take(5))
        assertEquals("电子书", coverText("电子书EPUB样本").joinToString("").take(3))
        assertEquals("第2章", coverText("第2章").joinToString(""))
        assertEquals("1984", coverText("1984").joinToString(""))
        assertEquals("书", coverText("……").joinToString(""))
    }

    /** 夹着英文单词的横着印，一个字都不能少 */
    @Test fun mixedTitlesPrintAcross() {
        assertEquals("C++ Primer 中文版", coverName("C++ Primer 中文版"))
        assertFalse(isVertical("C++ Primer 中文版"))
        assertTrue(isVertical("V字仇杀队"))
        assertEquals("The Great Gatsby", coverName("The_Great_Gatsby"))
        assertEquals("【汉】", coverName("【汉】"))
    }

    @Test fun 照标题生成的规则能认出同类标题() {
        fun hits(like: String, line: String) = Regex(ruleLike(like)).containsMatchIn(line)
        assertTrue(hits("第十二章 夜雨", "　　第一百零三章 归来"))
        assertTrue(!hits("第十二章 夜雨", "第十二回 夜雨"))
        assertTrue(hits("12. 夜雨", "103. 归来"))
        assertTrue(!hits("12. 夜雨", "103、归来"))
        assertTrue(hits("12 夜雨", "103 归来"))
        assertTrue(hits("Chapter 3", "Chapter 12"))
        assertTrue(hits("楔子", "楔子"))
        assertTrue(!hits("楔子", "楔子里说过"))
    }
}
