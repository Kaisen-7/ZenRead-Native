package id.zen.zenread.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pembersihan data 8 komik contoh lama: favorit/riwayat/terbaca/posisi
 * halaman/mode reader per judul/kategori/tautan AniList/judul tersimpan
 * yang menunjuk id contoh lama dibuang, data judul asli tidak disentuh,
 * dan backup lama tidak menghidupkannya lagi.
 */
class LegacyCleanupTest {

    @Test
    fun legacyIdsAndChapterKeys() {
        assertEquals(8, legacySampleComicIds.size)
        assertTrue(isLegacySampleComicId("pedang-fajar"))
        assertTrue(isLegacySampleComicId("labirin-bawah-tanah"))
        assertFalse(isLegacySampleComicId("online:mangadex:abc"))
        assertFalse(isLegacySampleComicId("pedang-fajar-extra"))
        assertTrue(isLegacySampleChapterKey("pedang-fajar:3"))
        assertTrue(isLegacySampleChapterKey("kota-di-atas-awan:18"))
        assertFalse(isLegacySampleChapterKey("pedang-fajar-extra:3"))
        assertFalse(isLegacySampleChapterKey("online:mangadex:abc|ch1"))
        assertFalse(isLegacySampleChapterKey("local:content://tree/pedang-fajar:3"))
    }

    @Test
    fun legacyPrefsKeys() {
        assertTrue(isLegacySamplePrefsKey("last_chapter_pedang-fajar"))
        assertTrue(isLegacySamplePrefsKey("last_chapter_key_kedai-kopi-terakhir"))
        assertTrue(isLegacySamplePrefsKey("reader_mode_arsip-larut-malam"))
        assertTrue(isLegacySamplePrefsKey("page_pos_tinju-jalanan-selatan:7"))
        // Kunci global dan judul asli tetap aman.
        assertFalse(isLegacySamplePrefsKey("reader_mode"))
        assertFalse(isLegacySamplePrefsKey("reader_mode_online:mangadex:abc"))
        assertFalse(isLegacySamplePrefsKey("page_pos_online:mangadex:abc|ch1"))
        assertFalse(isLegacySamplePrefsKey("local_sources"))
        assertFalse(isLegacySamplePrefsKey("favorites"))
    }

    @Test
    fun rawEntriesCleaned() {
        val cleaned = cleanLegacySampleRawEntries(
            mapOf(
                "favorites" to setOf("pedang-fajar", "online:mangadex:abc"),
                "read_chapters" to setOf("pedang-fajar:1", "online:mangadex:abc|ch1"),
                "history" to "pedang-fajar:2\nonline:mangadex:abc|ch1",
                "last_chapter_pedang-fajar" to 2,
                "last_chapter_key_pedang-fajar" to "pedang-fajar:2",
                "reader_mode_pedang-fajar" to "HORIZONTAL_RTL",
                "page_pos_pedang-fajar:2" to 5,
                "reader_mode" to "VERTICAL",
                "local_sources" to "FOLDER\tcontent://tree/x\tKomik",
            ),
        )
        assertEquals(setOf("online:mangadex:abc"), cleaned["favorites"])
        assertEquals(setOf("online:mangadex:abc|ch1"), cleaned["read_chapters"])
        assertEquals("online:mangadex:abc|ch1", cleaned["history"])
        assertFalse(cleaned.containsKey("last_chapter_pedang-fajar"))
        assertFalse(cleaned.containsKey("last_chapter_key_pedang-fajar"))
        assertFalse(cleaned.containsKey("reader_mode_pedang-fajar"))
        assertFalse(cleaned.containsKey("page_pos_pedang-fajar:2"))
        assertEquals("VERTICAL", cleaned["reader_mode"])
        assertEquals("FOLDER\tcontent://tree/x\tKomik", cleaned["local_sources"])
    }

    @Test
    fun appStateCleaned() {
        val state = AppState(
            categories = listOf(Category("cat-manhwa", "Manhwa")),
            assignments = mapOf(
                "pedang-fajar" to setOf("cat-manhwa"),
                "online:mangadex:abc" to setOf("cat-manhwa"),
            ),
            savedComics = listOf(
                SavedComic("pedang-fajar", ComicKind.ONLINE, "Pedang Fajar", "", "", ""),
                SavedComic("online:mangadex:abc", ComicKind.ONLINE, "Judul", "", "", ""),
            ),
            anilistLinks = mapOf(
                "pedang-fajar" to AniListLink("pedang-fajar", 1, "Pedang Fajar"),
                "online:mangadex:abc" to AniListLink("online:mangadex:abc", 2, "Judul"),
            ),
            knownLatestChapter = mapOf(
                "pedang-fajar" to "pedang-fajar:24",
                "online:mangadex:abc" to "online:mangadex:abc|ch9",
            ),
            newChapterBadges = setOf("pedang-fajar", "online:mangadex:abc"),
        )
        val cleaned = cleanLegacySampleState(state)
        assertEquals(setOf("online:mangadex:abc"), cleaned.assignments.keys)
        assertEquals(listOf("online:mangadex:abc"), cleaned.savedComics.map { it.id })
        assertEquals(setOf("online:mangadex:abc"), cleaned.anilistLinks.keys)
        assertEquals(setOf("online:mangadex:abc"), cleaned.knownLatestChapter.keys)
        assertEquals(setOf("online:mangadex:abc"), cleaned.newChapterBadges)
        // Kategori itu sendiri tidak ikut terhapus.
        assertEquals(1, cleaned.categories.size)
    }

    @Test
    fun oldBackupDoesNotReviveSamples() {
        val oldBackup = """
            {
              "format": "zenread-backup",
              "version": 1,
              "exportedAt": "2026-12-20",
              "favorites": ["pedang-fajar", "online:mangadex:abc"],
              "readChapters": ["pedang-fajar:1", "online:mangadex:abc|ch1"],
              "history": ["kota-di-atas-awan:2", "online:mangadex:abc|ch1"],
              "entries": {
                "last_chapter_pedang-fajar": 3,
                "reader_mode_pedang-fajar": "HORIZONTAL_RTL",
                "page_pos_pedang-fajar:3": 4,
                "reader_mode": "VERTICAL"
              },
              "state": {
                "categories": [{"id": "cat-manhwa", "name": "Manhwa"}],
                "assignments": {
                  "pedang-fajar": ["cat-manhwa"],
                  "online:mangadex:abc": ["cat-manhwa"]
                },
                "savedComics": [
                  {"id": "pedang-fajar", "kind": "SAMPLE", "title": "Pedang Fajar"},
                  {"id": "online:mangadex:abc", "kind": "ONLINE", "title": "Judul"}
                ],
                "anilistLinks": [
                  {"comicId": "pedang-fajar", "anilistId": 1, "title": "Pedang Fajar"}
                ],
                "newChapterBadges": ["pedang-fajar"]
              }
            }
        """.trimIndent()
        val parsed = parseBackupJson(oldBackup)
        assertEquals(setOf("online:mangadex:abc"), parsed.favorites)
        assertEquals(setOf("online:mangadex:abc|ch1"), parsed.readChapters)
        assertEquals(listOf("online:mangadex:abc|ch1"), parsed.history)
        assertFalse(parsed.rawEntries.containsKey("last_chapter_pedang-fajar"))
        assertFalse(parsed.rawEntries.containsKey("reader_mode_pedang-fajar"))
        assertFalse(parsed.rawEntries.containsKey("page_pos_pedang-fajar:3"))
        assertEquals("VERTICAL", parsed.rawEntries["reader_mode"])
        assertEquals(listOf("online:mangadex:abc"), parsed.state.savedComics.map { it.id })
        assertEquals(setOf("online:mangadex:abc"), parsed.state.assignments.keys)
        assertTrue(parsed.state.anilistLinks.isEmpty())
        assertTrue(parsed.state.newChapterBadges.isEmpty())

        // Mode gabung dengan state sekarang juga tidak menghidupkan contoh.
        val merged = mergeStates(AppState(), parsed.state)
        assertEquals(listOf("online:mangadex:abc"), merged.savedComics.map { it.id })
    }

    @Test
    fun exportNeverContainsSamples() {
        val json = buildBackupJson(
            favorites = setOf("pedang-fajar", "online:mangadex:abc"),
            readChapters = setOf("pedang-fajar:1"),
            history = listOf("pedang-fajar:1"),
            rawEntries = mapOf("page_pos_pedang-fajar:1" to 2),
            state = AppState(
                savedComics = listOf(
                    SavedComic("pedang-fajar", ComicKind.ONLINE, "Pedang Fajar", "", "", ""),
                ),
            ),
            exportedAt = "2026-12-25",
        )
        assertFalse(json.contains("pedang-fajar"))
        assertTrue(json.contains("online:mangadex:abc"))
    }
}
