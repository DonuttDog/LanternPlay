package app.remoteplayer

import app.remoteplayer.data.Library
import app.remoteplayer.data.Root
import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.MediaType
import app.remoteplayer.data.grouped
import app.remoteplayer.data.types
import app.remoteplayer.util.LrcEdit
import app.remoteplayer.util.MediaExts
import app.remoteplayer.util.NaturalOrder
import app.remoteplayer.util.SubShift
import app.remoteplayer.util.TextDecode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFilesTest {
    @Test fun naturalOrder() {
        val xs = listOf("第10集.mp4", "第2集.mp4", "第1集.mp4", "a.mp4", "B.mp4")
        assertEquals(listOf("a.mp4", "B.mp4", "第1集.mp4", "第2集.mp4", "第10集.mp4"), xs.sortedWith(NaturalOrder))
        assertEquals(listOf("风景01", "风景02", "风景10"), listOf("风景10", "风景02", "风景01").sortedWith(NaturalOrder))
    }

    @Test fun exts() {
        assertEquals(MediaType.VIDEO, MediaExts.typeOf("A.MKV"))
        assertEquals(MediaType.AUDIO, MediaExts.typeOf("a.flac"))
        assertEquals(MediaType.IMAGE, MediaExts.typeOf("a.JPG"))
        assertEquals(MediaType.BOOK, MediaExts.typeOf("a.txt"))
        assertEquals(null, MediaExts.typeOf("a.zip"))
        val songs = setOf("歌")
        assertTrue(MediaExts.isCover("Cover.JPG", songs)); assertTrue(MediaExts.isCover("歌.png", songs))
        assertFalse(MediaExts.isCover("风景.jpg", songs)); assertFalse(MediaExts.isCover("cover.jpg", emptySet()))
        assertEquals("", MediaExts.ext("noext"))
        assertTrue(MediaExts.skip(".hidden"))
    }

    @Test fun decode() {
        val gbk = "中文歌词".toByteArray(charset("GBK"))
        assertEquals("中文歌词", TextDecode.decode(gbk))
        assertEquals("GB18030", TextDecode.charsetOf(gbk).name())
        assertEquals("中文", TextDecode.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "中文".toByteArray()))
        assertEquals("UTF-8", TextDecode.charsetOf("中文".toByteArray()).name())
    }

    @Test fun `改歌词写回时编码照旧，会弄坏别的行就不写`() {
        val text = "[00:01.00]第一句\n[00:02.00]第二句"
        val bom8 = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        fun all(s: String) = listOf(
            s.toByteArray(), bom8 + s.toByteArray(), le + s.toByteArray(Charsets.UTF_16LE),
            be + s.toByteArray(Charsets.UTF_16BE), s.toByteArray(charset("GB18030")),
        )
        val edited = LrcEdit.edit(text, 1000, "第一句", "改了")
        all(text).zip(all(edited)).forEach { (old, new) -> assertArrayEquals(new, TextDecode.encodeLike(old, LrcEdit.edit(TextDecode.decode(old), 1000, "第一句", "改了"))) }
        // 日文 Shift-JIS 和残缺的 UTF-16 解不全，写回会变样
        val sjis = "[00:01.00]hello\n[00:02.00]ｱｲｳ 涙 愛してる".toByteArray(charset("Shift_JIS"))
        for (bad in listOf(sjis, le + text.toByteArray(Charsets.UTF_16LE) + 0x41)) {
            assertThrows(TextDecode.CannotEncode::class.java) { TextDecode.encodeLike(bad, TextDecode.decode(bad) + "x") }
        }
    }

    @Test fun subShift() {
        val srt = "1\n00:00:01,000 --> 00:00:02,500\nhi\n"
        assertEquals("1\n00:00:01,500 --> 00:00:03,000\nhi\n", SubShift.shift(srt, ".srt", 500))
        assertEquals("1\n00:00:00,000 --> 00:00:00,500\nhi\n", SubShift.shift(srt, "srt", -2000))
        val ass = "Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,hi"
        assertEquals("Dialogue: 0,0:00:01.50,0:00:03.00,Default,,0,0,0,,hi", SubShift.shift(ass, ".ass", 500))
    }

    @Test fun lrcEdit() {
        val lrc = "[ti:t]\r\n[offset:100]\r\n[00:01.00]第一句\r\n[00:02.50][00:10.00]副歌"
        val out = LrcEdit.edit(lrc, 900, "第一句", "改了")
        assertEquals("[ti:t]\r\n[offset:100]\r\n[00:01.00]改了\r\n[00:02.50][00:10.00]副歌", out)
        assertTrue(LrcEdit.edit(lrc, 9900, "副歌", "新").endsWith("[00:02.50][00:10.00]新"))
        assertThrows(LrcEdit.NotFound::class.java) { LrcEdit.edit(lrc, 900, "不对", "x") }
    }

    @Test fun rootsAndGroups() {
        val r = Root.of(Library("lib-1", "动画"))
        assertEquals(r, Root.of("lib-1"))
        assertEquals("lib-1:a/b", r.itemKey("a/b"))
        assertTrue(Root("local-1", "x").isLocal)
        val l = listOf("5.txt", "2.mp3", "1.mp4", "3.jpg", "4.mp4").map { FileEntry(it, it) }
        assertEquals(listOf("1.mp4", "4.mp4", "2.mp3", "3.jpg", "5.txt"), l.grouped().map { it.name })
        assertEquals(MediaType.entries.toList(), l.types())
        assertEquals(MediaType.AUDIO, Library("a", "a", videos = 1, songs = 5).mainType)
    }
}
