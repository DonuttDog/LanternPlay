package app.remoteplayer

import app.remoteplayer.data.FileEntry
import app.remoteplayer.data.FolderEntry
import app.remoteplayer.data.Folders
import app.remoteplayer.data.Listing
import app.remoteplayer.data.Root
import app.remoteplayer.data.SortBy
import app.remoteplayer.data.SortOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class FoldersTest {
    private val books = Root.of("lib-a")
    private val noBooks = Root.of("lib-b")
    private val raw = Listing(
        "", "", "", folders = listOf(FolderEntry("旧", "旧", 1), FolderEntry("新", "新", 9)),
        items = listOf(FileEntry("1.mkv", "1.mkv", 50, 1), FileEntry("2.mkv", "2.mkv", 90, 9), FileEntry("说明.txt", "说明.txt", 10, 5), FileEntry("长篇.txt", "长篇.txt", 900_000, 6)),
    )
    private var order = SortOrder()
    private val folders = Folders({ order }, showsBooks = { it == books }) { _, _ -> raw }
    private fun names(l: Listing) = l.items.map { it.name }

    @Test fun usesTheChosenOrder() = runBlocking {
        assertEquals("默认按读来的顺序", listOf("1.mkv", "2.mkv", "长篇.txt"), names(folders.list(books, "")))
        order = SortOrder(SortBy.MTIME, desc = true)
        val l = folders.list(books, "")
        assertEquals(listOf("2.mkv", "长篇.txt", "1.mkv"), names(l)); assertEquals(listOf("新", "旧"), l.folders.map { it.name })
        assertEquals(names(l), names(folders.arrange(books, raw)))
        assertEquals("不管用户选的", listOf("1.mkv", "2.mkv", "长篇.txt"), names(folders.byName(books, "")))
        assertEquals(names(folders.byName(books, "")), names(folders.arrange(books, raw, byName = true)))
    }

    @Test fun notesApartAndBooksHidden() = runBlocking {
        val l = folders.list(books, "")
        assertEquals(listOf("说明.txt"), l.notes.map { it.name }); assertEquals(0, l.hiddenBooks)
        val none = folders.list(noBooks, "")
        assertEquals(listOf("1.mkv", "2.mkv"), names(none)); assertEquals(1, none.hiddenBooks); assertEquals(emptyList<FileEntry>(), none.notes)
    }
}
