package id.zen.zenread.app

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class V1LogicTest {

    // ---- Backup JSON roundtrip ----

    @Test
    fun backupRoundtrip() {
        var state = AppState()
        state = addCategory(state, "Manhwa")
        val catId = state.categories.first().id
        state = setComicCategories(state, "online:mangadex:abc", setOf(catId))
        state = state.copy(
            savedComics = listOf(
                SavedComic(
                    id = "online:mangadex:abc",
                    kind = ComicKind.ONLINE,
                    title = "Judul Uji",
                    author = "Penulis",
                    genre = "Aksi",
                    synopsis = "Sinopsis",
                    sourceId = "mangadex",
                    remoteId = "abc",
                    coverUrl = "https://uploads.mangadex.org/covers/abc/x.512.jpg",
                    chapters = listOf(
                        SavedChapter("ch1", "Chapter 1 [ID]", "1", "id", 20),
                    ),
                ),
            ),
            anilistLinks = mapOf(
                "online:mangadex:abc" to AniListLink(
                    "online:mangadex:abc", 123, "Judul Uji", 8.5, "RELEASING",
                ),
            ),
            notificationsEnabled = true,
        )
        val json = buildBackupJson(
            favorites = setOf("online:mangadex:abc", "pedang-fajar"),
            readChapters = setOf("online:mangadex:abc|ch1"),
            history = listOf("online:mangadex:abc|ch1"),
            rawEntries = mapOf(
                "reader_mode" to "HORIZONTAL_RTL",
                "page_pos_online:mangadex:abc|ch1" to 7,
                "local_sources" to "FOLDER\tcontent://tree/x\tKomik",
            ),
            state = state,
            exportedAt = "2026-12-25",
        )
        assertTrue(json.contains("\"format\": \"zenread-backup\""))
        val parsed = parseBackupJson(json)
        // Favorit komik contoh lama ("pedang-fajar") dibersihkan saat
        // backup diekspor/diimpor, tidak hidup lagi.
        assertEquals(setOf("online:mangadex:abc"), parsed.favorites)
        assertEquals(setOf("online:mangadex:abc|ch1"), parsed.readChapters)
        assertEquals(listOf("online:mangadex:abc|ch1"), parsed.history)
        assertEquals("HORIZONTAL_RTL", parsed.rawEntries["reader_mode"])
        assertEquals(7, parsed.rawEntries["page_pos_online:mangadex:abc|ch1"])
        assertEquals(1, parsed.state.categories.size)
        assertEquals("Manhwa", parsed.state.categories.first().name)
        assertEquals(
            setOf(catId),
            parsed.state.assignments["online:mangadex:abc"],
        )
        assertEquals("Judul Uji", parsed.state.savedComics.first().title)
        assertEquals(1, parsed.state.savedComics.first().chapters.size)
        assertEquals(123, parsed.state.anilistLinks["online:mangadex:abc"]?.anilistId)
        assertTrue(parsed.state.notificationsEnabled)
        assertEquals("zenread-backup-20261225.json", backupFileName(2026, 12, 25))
    }

    @Test
    fun backupRejectsForeignFile() {
        try {
            parseBackupJson("""{"format":"lain","version":1}""")
            fail("harusnya menolak file bukan backup ZenRead")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("bukan backup ZenRead"))
        }
        try {
            parseBackupJson("bukan json sama sekali")
            fail("harusnya menolak JSON rusak")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("bukan JSON"))
        }
    }

    // ---- Kategori ----

    @Test
    fun categoryLogic() {
        var state = AppState()
        state = addCategory(state, "Manhwa")
        state = addCategory(state, "manhwa") // duplikat beda huruf: ditolak
        state = addCategory(state, "Selesai")
        assertEquals(2, state.categories.size)
        val manhwa = state.categories.first { it.name == "Manhwa" }
        val selesai = state.categories.first { it.name == "Selesai" }
        state = setComicCategories(state, "judul-1", setOf(manhwa.id, selesai.id))
        state = setComicCategories(state, "judul-2", setOf(manhwa.id))
        assertEquals(setOf("judul-1", "judul-2"), comicsInCategory(state, manhwa.id))
        state = renameCategory(state, selesai.id, "Tamat")
        assertEquals("Tamat", state.categories.first { it.id == selesai.id }.name)
        state = deleteCategory(state, manhwa.id)
        assertEquals(1, state.categories.size)
        // Judul tidak ikut terhapus; penugasan kategori lain tetap ada.
        assertEquals(setOf(selesai.id), state.assignments["judul-1"])
        assertEquals(null, state.assignments["judul-2"])
        // Kategori tidak valid diabaikan.
        state = setComicCategories(state, "judul-3", setOf("cat-tidak-ada"))
        assertEquals(null, state.assignments["judul-3"])
    }

    @Test
    fun mergeStatesKeepsBoth() {
        var current = addCategory(AppState(), "Manhwa")
        var incoming = addCategory(AppState(), "Manga")
        incoming = incoming.copy(
            savedComics = listOf(
                SavedComic("impor:x", ComicKind.IMPORTED, "X", "", "", ""),
            ),
        )
        current = current.copy(
            savedComics = listOf(
                SavedComic("online:mangadex:y", ComicKind.ONLINE, "Y", "", "", ""),
            ),
        )
        val merged = mergeStates(current, incoming)
        assertEquals(2, merged.categories.size)
        assertEquals(2, merged.savedComics.size)
    }

    // ---- Parsing MangaDex ----

    @Test
    fun mangaDexMangaListParsing() {
        val fixture = """
        {"result":"ok","data":[{
          "id":"manga-1","type":"manga",
          "attributes":{
            "title":{"en":"Test Title","id":"Judul Uji"},
            "description":{"id":"Sinopsis uji."},
            "status":"ongoing",
            "tags":[{"attributes":{"name":{"en":"Action"}}}]
          },
          "relationships":[
            {"type":"author","attributes":{"name":"Penulis Uji"}},
            {"type":"cover_art","attributes":{"fileName":"cover.jpg"}}
          ]
        }]}
        """.trimIndent()
        val comics = parseMangaDexMangaList(fixture)
        assertEquals(1, comics.size)
        val comic = comics.first()
        assertEquals("Judul Uji", comic.title)
        assertEquals("Penulis Uji", comic.author)
        assertEquals("Action", comic.genre)
        assertEquals(ComicKind.ONLINE, comic.kind)
        assertEquals(
            "https://uploads.mangadex.org/covers/manga-1/cover.jpg.512.jpg",
            comic.coverUrl,
        )
    }

    @Test
    fun mangaDexChapterFeedAndAtHomeParsing() {
        val feed = """
        {"result":"ok","total":3,"data":[
          {"id":"ch-1","attributes":{"chapter":"1","title":"Awal",
            "translatedLanguage":"id","pages":20}},
          {"id":"ch-2","attributes":{"chapter":"2","title":null,
            "translatedLanguage":"en","pages":18}},
          {"id":"ch-ext","attributes":{"chapter":"3",
            "translatedLanguage":"en","pages":0,
            "externalUrl":"https://example.com/ch3"}}
        ]}
        """.trimIndent()
        val (chapters, total) = parseMangaDexChapterFeed(feed, "online:mangadex:manga-1")
        assertEquals(3, total)
        assertEquals(2, chapters.size) // chapter eksternal dilewati
        assertEquals("Chapter 1 · Awal [ID]", chapters[0].title)
        assertEquals("id", chapters[0].language)
        assertEquals("2", chapters[1].numberLabel)

        val atHome = """
        {"baseUrl":"https://node.example","chapter":{"hash":"abc123",
          "data":["1.jpg","2.jpg"],"dataSaver":["1s.jpg"]}}
        """.trimIndent()
        assertEquals(
            listOf(
                "https://node.example/data/abc123/1.jpg",
                "https://node.example/data/abc123/2.jpg",
            ),
            parseMangaDexAtHome(atHome),
        )
    }

    // ---- Parsing AniList ----

    @Test
    fun aniListSearchParsing() {
        val fixture = """
        {"data":{"Page":{"media":[
          {"id":42,"title":{"romaji":"Uji","english":"Test"},
           "averageScore":85,"status":"RELEASING","chapters":null}
        ]}}}
        """.trimIndent()
        val entries = parseAniListSearch(fixture)
        assertEquals(1, entries.size)
        assertEquals(42, entries.first().id)
        assertEquals("Test", entries.first().title)
        assertEquals(8.5, entries.first().score!!, 0.001)
        assertEquals(null, entries.first().chapters)
    }

    // ---- Parser protobuf Mihon ----

    private fun varintField(number: Int, value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeVarint(v: Long) {
            var x = v
            while (true) {
                val b = (x and 0x7F).toInt()
                x = x ushr 7
                if (x == 0L) {
                    out.write(b)
                    return
                }
                out.write(b or 0x80)
            }
        }
        writeVarint((number.toLong() shl 3) or 0)
        writeVarint(value)
        return out.toByteArray()
    }

    private fun bytesField(number: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeVarint(v: Long) {
            var x = v
            while (true) {
                val b = (x and 0x7F).toInt()
                x = x ushr 7
                if (x == 0L) {
                    out.write(b)
                    return
                }
                out.write(b or 0x80)
            }
        }
        writeVarint((number.toLong() shl 3) or 2)
        writeVarint(value.size.toLong())
        out.write(value)
        return out.toByteArray()
    }

    private fun stringField(number: Int, value: String): ByteArray =
        bytesField(number, value.toByteArray(Charsets.UTF_8))

    @Test
    fun mihonBackupParsing() {
        // BackupCategory: 1 name, 2 order
        val category = stringField(1, "Favorit") + varintField(2, 0)
        // BackupChapter: 5 read flag
        val chapterRead = stringField(1, "/chapter/1") + varintField(5, 1)
        val chapterUnread = stringField(1, "/chapter/2") + varintField(5, 0)
        // BackupManga: 2 url, 3 title, 5 author, 7 genre, 13 categories,
        // 16 chapters
        val manga = stringField(2, "/manga/uji") +
            stringField(3, "Judul Mihon") +
            stringField(5, "Penulis Mihon") +
            stringField(7, "Aksi") +
            varintField(13, 0) +
            bytesField(16, chapterRead) +
            bytesField(16, chapterUnread)
        // Backup root: 1 manga, 2 kategori
        val root = bytesField(1, manga) + bytesField(2, category)
        val gzipped = ByteArrayOutputStream().also { buffer ->
            GZIPOutputStream(buffer).use { it.write(root) }
        }.toByteArray()

        val backup = parseMihonBackup(gzipped)
        assertEquals(1, backup.titles.size)
        val title = backup.titles.first()
        assertEquals("Judul Mihon", title.title)
        assertEquals("Penulis Mihon", title.author)
        assertEquals(listOf("Aksi"), title.genres)
        assertEquals(listOf("Favorit"), title.categoryNames)
        assertEquals(2, title.chapterCount)
        assertEquals(1, title.readCount)
        assertEquals(1, backup.totalReadChapters)

        val saved = title.toSavedComic()
        assertEquals(ComicKind.IMPORTED, saved.kind)
        assertEquals(1, saved.importedReadCount)
    }

    @Test
    fun mihonBackupRejectsGarbage() {
        try {
            parseMihonBackup("ini bukan gzip".toByteArray())
            fail("harusnya menolak file bukan .tachibk")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("bukan backup Mihon"))
        }
    }

    // ---- Indeks unduhan ----

    @Test
    fun downloadIndexIgnoresIncomplete() {
        val root = Files.createTempDirectory("zenread-dl-test").toFile()
        try {
            val comicDir = File(root, "comic").apply { mkdirs() }
            val complete = File(comicDir, "chapter").apply { mkdirs() }
            File(complete, "001.img").writeBytes(ByteArray(100))
            File(complete, "002.img").writeBytes(ByteArray(50))
            File(complete, "meta.json").writeText(
                """{"comicId":"online:mangadex:x","comicTitle":"X",""" +
                    """"chapterKey":"k1","chapterTitle":"Chapter 1","pageCount":2}""",
            )
            // Folder sementara (unduhan gagal) tidak boleh terindeks.
            val tmp = File(comicDir, "chapter2.tmp").apply { mkdirs() }
            File(tmp, "001.img").writeBytes(ByteArray(10))
            File(tmp, "meta.json").writeText(
                """{"comicId":"online:mangadex:x","comicTitle":"X",""" +
                    """"chapterKey":"k2","chapterTitle":"Chapter 2"}""",
            )
            // Folder tanpa meta juga diabaikan.
            val noMeta = File(comicDir, "chapter3").apply { mkdirs() }
            File(noMeta, "001.img").writeBytes(ByteArray(10))

            val index = listDownloadsFrom(root)
            assertEquals(1, index.size)
            assertEquals("k1", index.first().chapterKey)
            assertEquals(2, index.first().pageCount)
            assertTrue(index.first().sizeBytes >= 150)
        } finally {
            root.deleteRecursively()
        }
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("1.0 MB", formatBytes(1024 * 1024))
    }

    @Test
    fun updateCheckInterval() {
        val now = 100_000_000L
        assertTrue(shouldAutoCheckUpdates(true, 0L, now))
        assertTrue(!shouldAutoCheckUpdates(true, now - 1000, now))
        assertTrue(!shouldAutoCheckUpdates(false, 0L, now))
    }
}
