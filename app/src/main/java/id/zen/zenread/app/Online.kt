package id.zen.zenread.app

import java.net.URLEncoder
import org.json.JSONObject

/**
 * Sistem sumber online ZenRead.
 *
 * Sumber bawaan (MangaDex) adalah modul internal; sejak v1.1 sumber juga
 * bisa berasal dari ekstensi Tachiyomi/Mihon yang terpasang di perangkat,
 * dibungkus adaptor di Extensions.kt dan didaftarkan ke [SourceRegistry]
 * saat runtime. Ekstensi adalah kode pihak ketiga yang berjalan di dalam
 * ZenRead — pasang hanya dari sumber tepercaya.
 */
interface Source {
    val id: String
    val name: String
    val language: String
    val description: String

    /** true bila sumber ini berasal dari ekstensi terpasang. */
    val isExtension: Boolean get() = false

    val supportsLatest: Boolean get() = false

    /** Judul populer. Kerja jaringan — panggil dari background thread. */
    fun popular(limit: Int = 24): List<Comic>

    /** Judul terbaru; bawaan sama dengan populer. */
    fun latest(limit: Int = 24): List<Comic> = popular(limit)

    /** Cari judul. Kerja jaringan — panggil dari background thread. */
    fun search(query: String, limit: Int = 24): List<Comic>

    /** Filter pencarian dasar (ekstensi); kosong untuk sumber bawaan. */
    fun filters(): List<UiFilter> = emptyList()

    /** Cari dengan filter; bawaan mengabaikan filter. */
    fun searchFiltered(
        query: String,
        filters: List<UiFilter>,
        limit: Int = 24,
    ): List<Comic> = search(query, limit)

    /** Detail + daftar chapter terbaru untuk satu judul. */
    fun detail(comic: Comic): Comic

    /** URL halaman satu chapter, urut. */
    fun pages(chapter: Chapter): List<String>

    /** Halaman sebagai PageRef (boleh membawa header, mis. Referer). */
    fun pageRefs(chapter: Chapter): List<PageRef> =
        pages(chapter).map { PageRef.Remote(it) }
}

/** Filter pencarian sederhana untuk UI Jelajah. */
data class UiFilter(
    val name: String,
    val kind: Kind,
    val values: List<String> = emptyList(),
    var text: String = "",
    var checked: Boolean = false,
    var selectedIndex: Int = 0,
    /** Tri-state: 0 abaikan, 1 sertakan, 2 kecualikan. */
    var triState: Int = 0,
) {
    enum class Kind { TEXT, CHECKBOX, SELECT, TRI_STATE, HEADER }
}

object SourceRegistry {
    private val builtin: List<Source> = listOf(MangaDexSource)

    @Volatile
    private var extensionSources: List<Source> = emptyList()

    val all: List<Source> get() = builtin + extensionSources

    fun byId(id: String?): Source? = all.firstOrNull { it.id == id }

    /** Ganti daftar sumber ekstensi hasil pemuatan terbaru. */
    fun registerExtensionSources(sources: List<Source>) {
        extensionSources = sources
    }
}

object MangaDexSource : Source {
    override val id = "mangadex"
    override val name = "MangaDex"
    override val language = "id/en"
    override val description =
        "API publik resmi MangaDex. Chapter bahasa Indonesia dan Inggris, " +
            "konten dibatasi safe + suggestive."

    private const val API = "https://api.mangadex.org"
    private const val RATINGS = "contentRating[]=safe&contentRating[]=suggestive"

    override fun popular(limit: Int): List<Comic> {
        val url = "$API/manga?limit=$limit&order[followedCount]=desc&$RATINGS" +
            "&includes[]=cover_art&includes[]=author&availableTranslatedLanguage[]=id" +
            "&availableTranslatedLanguage[]=en"
        return parseMangaDexMangaList(Net.getText(url))
    }

    override fun search(query: String, limit: Int): List<Comic> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$API/manga?limit=$limit&title=$encoded&order[relevance]=desc&$RATINGS" +
            "&includes[]=cover_art&includes[]=author"
        return parseMangaDexMangaList(Net.getText(url))
    }

    override fun detail(comic: Comic): Comic {
        val mangaId = comic.remoteId ?: return comic
        val chapters = mutableListOf<Chapter>()
        var offset = 0
        // Ambil semua chapter id/en (maks 5 halaman API = 2500 chapter).
        while (offset < 2500) {
            val url = "$API/manga/$mangaId/feed?limit=500&offset=$offset" +
                "&translatedLanguage[]=id&translatedLanguage[]=en&$RATINGS" +
                "&order[volume]=asc&order[chapter]=asc"
            val page = parseMangaDexChapterFeed(Net.getText(url), comic.id)
            chapters += page.first
            if (chapters.size >= page.second || page.first.isEmpty()) break
            offset += 500
        }
        val sorted = chapters.sortedWith(
            compareBy<Chapter> { it.numberLabel?.toDoubleOrNull() ?: Double.MAX_VALUE }
                .thenBy { it.language },
        ).mapIndexed { index, ch -> ch.copy(number = index + 1) }
        return comic.copy(
            chapterCount = sorted.size,
            localChapters = sorted,
        )
    }

    override fun pages(chapter: Chapter): List<String> {
        val chapterId = chapter.remoteId
            ?: throw NetworkException("Chapter ini tidak punya id sumber.")
        return parseMangaDexAtHome(Net.getText("$API/at-home/server/$chapterId"))
    }
}

// ---- Parsing MangaDex (murni, teruji unit test dengan fixture) ----

fun mangaDexCoverUrl(mangaId: String, fileName: String): String =
    "https://uploads.mangadex.org/covers/$mangaId/$fileName.512.jpg"

fun parseMangaDexMangaList(json: String): List<Comic> {
    val root = JSONObject(json)
    val data = root.optJSONArray("data") ?: return emptyList()
    return (0 until data.length()).mapNotNull { i ->
        val item = data.optJSONObject(i) ?: return@mapNotNull null
        val mangaId = item.optString("id").ifBlank { return@mapNotNull null }
        val attrs = item.optJSONObject("attributes") ?: JSONObject()
        val title = pickLocalized(attrs.optJSONObject("title"))
            ?: pickLocalized(attrs.optJSONArray("altTitles")?.optJSONObject(0))
            ?: "Tanpa judul"
        val synopsis = pickLocalized(attrs.optJSONObject("description")) ?: ""
        val tags = attrs.optJSONArray("tags")
        val genre = if (tags != null && tags.length() > 0) {
            (0 until tags.length()).mapNotNull { t ->
                pickLocalized(
                    tags.optJSONObject(t)?.optJSONObject("attributes")
                        ?.optJSONObject("name"),
                )
            }.take(3).joinToString(", ")
        } else {
            "MangaDex"
        }
        var author = "MangaDex"
        var coverUrl: String? = null
        val relationships = item.optJSONArray("relationships")
        if (relationships != null) {
            for (r in 0 until relationships.length()) {
                val rel = relationships.optJSONObject(r) ?: continue
                val relAttrs = rel.optJSONObject("attributes") ?: continue
                when (rel.optString("type")) {
                    "author", "artist" ->
                        if (author == "MangaDex") {
                            author = relAttrs.optString("name", author)
                        }
                    "cover_art" -> {
                        val fileName = relAttrs.optString("fileName")
                        if (fileName.isNotBlank()) {
                            coverUrl = mangaDexCoverUrl(mangaId, fileName)
                        }
                    }
                }
            }
        }
        Comic(
            id = "online:mangadex:$mangaId",
            title = title,
            author = author,
            genre = genre.ifBlank { "MangaDex" },
            synopsis = synopsis.ifBlank { "Tidak ada sinopsis dari MangaDex." },
            rating = 0.0,
            chapterCount = 0,
            coverTop = androidx.compose.ui.graphics.Color(0xFF14586B),
            coverBottom = androidx.compose.ui.graphics.Color(0xFF082A36),
            accent = androidx.compose.ui.graphics.Color(0xFFF5B544),
            isSample = false,
            coverPage = coverUrl?.let { PageRef.Remote(it) },
            kind = ComicKind.ONLINE,
            sourceId = "mangadex",
            remoteId = mangaId,
            coverUrl = coverUrl,
            status = attrs.optStringOrNull("status"),
        )
    }
}

/** Kembalikan daftar chapter + total chapter menurut API. */
fun parseMangaDexChapterFeed(json: String, comicId: String): Pair<List<Chapter>, Int> {
    val root = JSONObject(json)
    val total = root.optInt("total", 0)
    val data = root.optJSONArray("data") ?: return emptyList<Chapter>() to total
    val chapters = (0 until data.length()).mapNotNull { i ->
        val item = data.optJSONObject(i) ?: return@mapNotNull null
        val chapterId = item.optString("id").ifBlank { return@mapNotNull null }
        val attrs = item.optJSONObject("attributes") ?: JSONObject()
        // Chapter eksternal (tautan keluar) tidak punya halaman di MangaDex.
        if (!attrs.isNull("externalUrl") && attrs.optString("externalUrl").isNotBlank()) {
            return@mapNotNull null
        }
        val numberLabel = attrs.optStringOrNull("chapter")
        val title = attrs.optStringOrNull("title")
        val language = attrs.optString("translatedLanguage", "en")
        val displayTitle = buildString {
            append("Chapter ")
            append(numberLabel ?: "?")
            if (title != null) append(" · ").append(title)
            append(" [").append(language.uppercase()).append("]")
        }
        Chapter(
            comicId = comicId,
            number = 0,
            title = displayTitle,
            pages = attrs.optInt("pages", 0),
            stableKey = "$comicId|$chapterId",
            remoteId = chapterId,
            language = language,
            numberLabel = numberLabel,
        )
    }
    return chapters to total
}

fun parseMangaDexAtHome(json: String): List<String> {
    val root = JSONObject(json)
    val baseUrl = root.optString("baseUrl").ifBlank {
        throw NetworkException("Server halaman MangaDex tidak memberi alamat.")
    }
    val chapter = root.optJSONObject("chapter")
        ?: throw NetworkException("Data halaman chapter kosong dari MangaDex.")
    val hash = chapter.optString("hash")
    val data = chapter.optJSONArray("data") ?: return emptyList()
    return (0 until data.length()).map { i ->
        "$baseUrl/data/$hash/${data.getString(i)}"
    }
}

/** Pilih teks id > en > bahasa pertama yang ada. */
fun pickLocalized(obj: JSONObject?): String? {
    if (obj == null) return null
    for (lang in listOf("id", "en")) {
        val value = obj.optString(lang)
        if (value.isNotBlank()) return value
    }
    val keys = obj.keys()
    while (keys.hasNext()) {
        val value = obj.optString(keys.next())
        if (value.isNotBlank()) return value
    }
    return null
}
