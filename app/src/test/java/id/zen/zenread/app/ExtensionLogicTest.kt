package id.zen.zenread.app

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import rx.Observable

class ExtensionLogicTest {

    @Test
    fun libVersionFromMetadataAndVersionName() {
        assertEquals(1.6, parseLibVersion("1.6.87", 1.6f)!!, 0.0)
        assertEquals(1.4, parseLibVersion("1.4.7", null)!!, 0.0)
        assertEquals(1.5, parseLibVersion("1.5.21", 0.0f)!!, 0.0)
        assertNull(parseLibVersion(null, null))
        assertNull(parseLibVersion("2", null))
        assertTrue(isSupportedLibVersion(1.6))
        assertFalse(isSupportedLibVersion(1.3))
        assertFalse(isSupportedLibVersion(null))
    }

    @Test
    fun extensionMetadataHelpers() {
        assertEquals(
            listOf("eu.example.Foo", "eu.example.Bar"),
            extensionClassNames("eu.example", ".Foo; eu.example.Bar"),
        )
        assertEquals(emptyList<String>(), extensionClassNames("eu.example", null))
        assertTrue(extensionIsNsfw(2, 0))
        assertTrue(extensionIsNsfw(0, 1))
        assertFalse(extensionIsNsfw(1, 0))
        assertFalse(extensionIsNsfw(null, null))
    }

    @Test
    fun smangaAndSChapterMapping() {
        val manga = SManga.create().apply {
            url = "/manga/abc"
            title = "Judul Uji"
            author = "Penulis"
            description = "Sinopsis"
            genres = listOf("Aksi", "Fantasi")
            thumbnail_url = "https://example.com/cover.jpg"
            status = SManga.ONGOING
        }
        val comic = smangaToComic(
            "ext:42", 42L, "SumberUji", "id",
            mapOf("Referer" to "https://example.com/"), manga,
        )
        assertEquals("Judul Uji", comic.title)
        assertEquals("/manga/abc", comic.remoteId)
        assertEquals("ext:42", comic.sourceId)
        assertEquals("Aksi, Fantasi", comic.genre)
        assertEquals("ongoing", comic.status)
        assertTrue(comic.id.startsWith("online:ext:42:"))

        val chapter = SChapter.create().apply {
            url = "/chapter/10-5"
            name = "Chapter 10.5"
            chapter_number = 10.5f
        }
        val mapped = schapterToChapter(comic.id, "id", chapter)
        assertEquals("/chapter/10-5", mapped.remoteId)
        assertEquals("10.5", mapped.numberLabel)
        assertEquals("id", mapped.language)
    }

    @Test
    fun chapterSortingAndPageRef() {
        val chapters = listOf("3", "1", "2").map { label ->
            Chapter(
                comicId = "c", number = 0, title = "Ch $label", pages = 0,
                stableKey = "c|$label", remoteId = label, numberLabel = label,
            )
        }
        assertEquals(
            listOf("1", "2", "3"),
            sortExtensionChapters(chapters).map { it.numberLabel },
        )
        val unnumbered = chapters.map { it.copy(numberLabel = null) }
        assertEquals(
            listOf("2", "1", "3"),
            sortExtensionChapters(unnumbered).map { it.remoteId },
        )
        val ref = pageToRef(
            Page("https://example.com/p1", null),
            "https://cdn.example.com/1.jpg",
            mapOf("Referer" to "https://example.com/"),
        ) as PageRef.Remote
        assertEquals("https://cdn.example.com/1.jpg", ref.url)
        assertEquals("https://example.com/", ref.headers["Referer"])
        assertNull(pageToRef(Page("", null), null, emptyMap()))
    }

    /** Sumber ekstensi palsu gaya lama (Rx) untuk menguji adaptor. */
    private class FakeSource : CatalogueSource {
        override val id: Long = 42L
        override val name: String = "SumberUji"
        @Deprecated("test")
        override val lang: String = "id"
        override val supportsLatest: Boolean = true

        private fun manga(title: String, url: String) = SManga.create().apply {
            this.title = title
            this.url = url
            author = "Penulis"
            description = "Sinopsis $title"
            status = SManga.ONGOING
        }

        override fun getFilterList(): FilterList = FilterList(
            object : Filter.Text("Kata kunci") {},
            object : Filter.CheckBox("Selesai saja") {},
        )

        @Deprecated("test")
        override fun fetchPopularManga(page: Int): Observable<MangasPage> =
            Observable.just(MangasPage(listOf(manga("Populer", "/pop")), false))

        @Deprecated("test")
        override fun fetchLatestUpdates(page: Int): Observable<MangasPage> =
            Observable.just(MangasPage(listOf(manga("Terbaru", "/new")), false))

        @Deprecated("test")
        override fun fetchSearchManga(
            page: Int,
            query: String,
            filters: FilterList,
        ): Observable<MangasPage> {
            val done = (filters[1] as Filter.CheckBox).state
            return Observable.just(
                MangasPage(
                    listOf(manga("Hasil $query${if (done) " selesai" else ""}", "/s")),
                    false,
                ),
            )
        }

        @Deprecated("test")
        override fun fetchMangaDetails(manga: SManga): Observable<SManga> =
            Observable.just(manga.apply { initialized = true })

        @Deprecated("test")
        override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> =
            Observable.just(
                listOf(2, 1).map { n ->
                    SChapter.create().apply {
                        url = "/ch/$n"
                        name = "Chapter $n"
                        chapter_number = n.toFloat()
                    }
                },
            )

        @Deprecated("test")
        override fun fetchPageList(chapter: SChapter): Observable<List<Page>> =
            Observable.just(
                listOf(
                    Page(0, "", "https://cdn.example.com/1.jpg"),
                    Page(1, "", "https://cdn.example.com/2.jpg"),
                ),
            )
    }

    @Test
    fun adapterWithFakeExtensionSource() {
        val adapter = ExtensionSourceAdapter(FakeSource(), "eu.example.uji", "Uji", false)
        assertEquals("ext:42", adapter.id)
        assertEquals("Populer", adapter.popular().first().title)
        assertEquals("Terbaru", adapter.latest().first().title)
        assertEquals("Hasil naruto", adapter.search("naruto").first().title)

        val filters = adapter.filters()
        assertEquals(2, filters.size)
        filters[1].checked = true
        assertEquals(
            "Hasil naruto selesai",
            adapter.searchFiltered("naruto", filters).first().title,
        )

        val comic = adapter.popular().first()
        val detail = adapter.detail(comic)
        assertEquals(listOf("1", "2"), detail.localChapters.map { it.numberLabel })
        val refs = adapter.pageRefs(detail.localChapters.first())
        assertEquals(2, refs.size)
        assertEquals(
            "https://cdn.example.com/1.jpg",
            (refs.first() as PageRef.Remote).url,
        )
    }

    // ---- Fixture protobuf index.pb sintetis ----

    private fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (true) {
            if (v and 0x7FL.inv() == 0L) {
                out.write(v.toInt())
                break
            }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        return out.toByteArray()
    }

    private fun fieldBytes(number: Int, payload: ByteArray): ByteArray =
        varint((number.toLong() shl 3) or 2) + varint(payload.size.toLong()) + payload

    private fun fieldString(number: Int, value: String): ByteArray =
        fieldBytes(number, value.toByteArray(Charsets.UTF_8))

    private fun fieldVarint(number: Int, value: Long): ByteArray =
        varint(number.toLong() shl 3) + varint(value)

    @Test
    fun parseRepoIndexFixture() {
        val source = fieldVarint(1, 12345) + fieldString(2, "Shinigami") +
            fieldString(3, "id") + fieldString(4, "https://shinigami.example")
        val resources = fieldString(1, "https://example.com/shinigami.apk") +
            fieldString(2, "https://example.com/icon.png")
        val extension = fieldString(1, "Shinigami") +
            fieldString(2, "eu.kanade.tachiyomi.extension.id.shinigami") +
            fieldBytes(3, resources) +
            fieldString(4, "1.6") +
            fieldVarint(5, 106087) +
            fieldString(6, "1.6.87") +
            fieldVarint(7, 0) +
            fieldBytes(8, source)
        val links = fieldString(1, "https://keiyoushi.example")
        val index = fieldString(1, "Keiyoushi") + fieldString(2, "KEI") +
            fieldString(3, "9ADD65") + fieldBytes(4, links) +
            fieldBytes(101, fieldBytes(1, extension))
        val gzipped = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(index) }
        }.toByteArray()

        val parsed = parseExtensionRepoIndex(gzipped)
        assertEquals("Keiyoushi", parsed.name)
        assertEquals("KEI", parsed.shortName)
        assertEquals("9add65", parsed.fingerprint)
        assertEquals(1, parsed.extensions.size)
        val ext = parsed.extensions.first()
        assertEquals("eu.kanade.tachiyomi.extension.id.shinigami", ext.pkgName)
        assertEquals("1.6", ext.libVersion)
        assertEquals(106087L, ext.versionCode)
        assertEquals("https://example.com/shinigami.apk", ext.apkUrl)
        assertEquals(setOf("id"), ext.languages)
        assertFalse(ext.nsfw)
    }

    @Test
    fun fingerprintMatching() {
        assertTrue(fingerprintMatches("9add65", "9ADD65"))
        assertTrue(fingerprintMatches("9a:dd:65", "9add65"))
        assertFalse(fingerprintMatches("aaaa", "9add65"))
        assertFalse(fingerprintMatches(null, "9add65"))
        assertTrue(fingerprintMatches(null, ""))
    }
}
