package id.zen.zenread.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Uji logika pindai murni. Struktur nama di bawah meniru contoh uji lokal
 * yang dibuat saat pengembangan v0.2:
 *   Komik/Pedang Fajar/Chapter 1/{1,2,10}.png (+ .hidden.png, catatan.txt)
 *   Komik/Pedang Fajar/Chapter 2.cbz (isi 10,2,1.png + __MACOSX + readme)
 *   Komik/Pedang Fajar/Chapter 10/001.png
 *   Komik/Kota Awan/{001,002}.png
 */
class ScanLogicTest {

    @Test
    fun naturalSortPuts2Before10() {
        val names = listOf("Chapter 10", "Chapter 2", "Chapter 1", "10.png", "2.png", "1.png")
        assertEquals(
            listOf("1.png", "2.png", "10.png", "Chapter 1", "Chapter 2", "Chapter 10"),
            names.sortedNaturallyBy { it },
        )
        assertTrue(naturalCompare("halaman 02", "halaman 10") < 0)
        assertTrue(naturalCompare("Chapter 10", "Chapter 2") > 0)
        assertEquals(0, naturalCompare("Sama 1", "sama 1"))
    }

    @Test
    fun recognizesImagesArchivesAndJunk() {
        assertTrue(isImageName("001.JPG"))
        assertTrue(isImageName("halaman.webp"))
        assertFalse(isImageName("catatan.txt"))
        assertTrue(isArchiveName("Chapter 2.CBZ"))
        assertTrue(isArchiveName("chapter.zip"))
        assertTrue(isJunkName(".hidden.png"))
        assertTrue(isJunkName("__MACOSX/._1.png"))
        assertFalse(isJunkName("Chapter 1"))
        assertEquals("Chapter 2", displayNameOf("Chapter 2.cbz"))
    }

    @Test
    fun groupsTitleFolderIntoChapters() {
        val children = listOf(
            RawEntry("Chapter 10", RawKind.DIR, "uri://ch10"),
            RawEntry("Chapter 2.cbz", RawKind.ARCHIVE, "uri://ch2"),
            RawEntry("Chapter 1", RawKind.DIR, "uri://ch1"),
            RawEntry("catatan.txt", RawKind.OTHER, "uri://txt"),
            RawEntry(".tersembunyi", RawKind.DIR, "uri://hidden"),
        )
        val chapters = groupTitleChildren(children)
        assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 10"), chapters.map { it.name })
        assertEquals(
            listOf(ChapterKind.DIR, ChapterKind.ARCHIVE, ChapterKind.DIR),
            chapters.map { it.kind },
        )
    }

    @Test
    fun looseImagesBecomeOneChapter() {
        val children = listOf(
            RawEntry("002.png", RawKind.IMAGE, "uri://2"),
            RawEntry("001.png", RawKind.IMAGE, "uri://1"),
            RawEntry("010.png", RawKind.IMAGE, "uri://10"),
        )
        val chapters = groupTitleChildren(children)
        assertEquals(1, chapters.size)
        assertEquals(ChapterKind.LOOSE_IMAGES, chapters[0].kind)
        assertEquals(
            listOf("001.png", "002.png", "010.png"),
            chapters[0].looseImages.map { it.name },
        )
    }

    @Test
    fun cbzEntriesFilteredAndSorted() {
        val entries = listOf("10.png", "2.png", "1.png", "__MACOSX/._1.png", "readme.txt")
        assertEquals(listOf("1.png", "2.png", "10.png"), imageEntriesOf(entries))
    }
}
