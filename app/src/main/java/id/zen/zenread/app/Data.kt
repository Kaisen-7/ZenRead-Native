package id.zen.zenread.app

import androidx.compose.ui.graphics.Color

/**
 * Model data inti ZenRead: judul, chapter, dan sumber satu halaman.
 * Judul hanya berasal dari file lokal, sumber online/ekstensi, atau
 * impor metadata Mihon. Sampul judul tanpa gambar digambar Compose
 * dari warna dan inisial judul (sampul fallback generik).
 */
/** Sumber satu halaman: placeholder kosong, file gambar, atau entri di dalam CBZ/ZIP. */
sealed interface PageRef {
    /** Halaman tidak tersedia (sumber tidak memberi gambar untuk posisi ini). */
    data object Unavailable : PageRef
    data class ImageFile(val uri: String) : PageRef
    data class ZipEntry(val archiveUri: String, val entryName: String) : PageRef
    /** Halaman gambar dari jaringan (sumber online/ekstensi). */
    data class Remote(
        val url: String,
        /** Header tambahan (mis. Referer/User-Agent sumber ekstensi). */
        val headers: Map<String, String> = emptyMap(),
    ) : PageRef
    /** Halaman hasil unduhan di penyimpanan internal aplikasi. */
    data class DownloadedFile(val path: String) : PageRef
}

/** Asal satu judul di perpustakaan. */
enum class ComicKind { LOCAL, ONLINE, IMPORTED }

data class Comic(
    val id: String,
    val title: String,
    val author: String,
    val genre: String,
    val synopsis: String,
    val rating: Double,
    val chapterCount: Int,
    val coverTop: Color,
    val coverBottom: Color,
    val accent: Color,
    /** Halaman pertama sebagai sampul (komik lokal); null = sampul fallback digambar. */
    val coverPage: PageRef? = null,
    /** Chapter asli hasil pindai/sumber; kosong bila detail belum dimuat. */
    val localChapters: List<Chapter> = emptyList(),
    /** Asal judul: lokal, online, atau impor Mihon. */
    val kind: ComicKind = ComicKind.LOCAL,
    /** Id sumber online (mis. "mangadex"); null untuk non-online. */
    val sourceId: String? = null,
    /** Id judul di sumber online. */
    val remoteId: String? = null,
    /** URL sampul jaringan (judul online). */
    val coverUrl: String? = null,
    /** Status terbit (judul online/impor), mis. "ongoing". */
    val status: String? = null,
    /** Jumlah chapter terbaca menurut backup Mihon (judul impor). */
    val importedReadCount: Int = 0,
    /** Header untuk mengambil sampul jaringan (judul ekstensi). */
    val coverHeaders: Map<String, String> = emptyMap(),
) {
    val initials: String
        get() = title.split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
}

data class Chapter(
    val comicId: String,
    val number: Int,
    val title: String,
    val pages: Int,
    /** Halaman asli; kosong bila halaman diambil dari sumber saat dibuka. */
    val pageRefs: List<PageRef> = emptyList(),
    /** Kunci stabil berbasis URI/id sumber; null = kunci "<comicId>:<nomor>". */
    val stableKey: String? = null,
    /** Id chapter di sumber online (halaman diambil saat dibuka). */
    val remoteId: String? = null,
    /** Bahasa chapter online: "id", "en", dst. */
    val language: String? = null,
    /** Label nomor chapter asli dari sumber, mis. "10.5". */
    val numberLabel: String? = null,
) {
    val key: String get() = stableKey ?: "$comicId:$number"
    val pageCount: Int get() = if (pageRefs.isNotEmpty()) pageRefs.size else pages
}

/** Chapter judul ini; kosong bila detail sumber belum dimuat. */
fun chaptersOf(comic: Comic): List<Chapter> = comic.localChapters

/** Chip filter bawaan Perpustakaan (kategori pengguna menyusul di belakangnya). */
val libraryFilters: List<String> =
    listOf("Semua", "Favorit", "Lokal", "Online", "Impor Mihon")

// ---- Pembersihan data komik contoh lama (murni, teruji unit test) ----

/**
 * Id 8 komik contoh fiktif bawaan versi lama yang sudah dihapus dari
 * aplikasi. Data tersimpan/backup lama yang masih menunjuk id ini
 * dibersihkan/diabaikan supaya tidak menghidupkan judul contoh lagi.
 * Id judul asli tidak pernah berbentuk slug ini (lokal "local:<uri>",
 * online "online:…"/ekstensi, impor "impor:…"), jadi pencocokan persis
 * di bawah aman.
 */
val legacySampleComicIds: Set<String> = setOf(
    "pedang-fajar",
    "kota-di-atas-awan",
    "kedai-kopi-terakhir",
    "arsip-larut-malam",
    "penjaga-mercusuar",
    "tinju-jalanan-selatan",
    "surat-dari-musim-hujan",
    "labirin-bawah-tanah",
)

fun isLegacySampleComicId(comicId: String): Boolean = comicId in legacySampleComicIds

/** Kunci chapter komik contoh lama berformat "<id>:<nomor>". */
fun isLegacySampleChapterKey(chapterKey: String): Boolean =
    legacySampleComicIds.any { chapterKey.startsWith("$it:") }

fun withoutLegacySampleComicIds(ids: Set<String>): Set<String> =
    ids.filterNot(::isLegacySampleComicId).toSet()

fun withoutLegacySampleChapterKeys(keys: Collection<String>): List<String> =
    keys.filterNot(::isLegacySampleChapterKey)

/**
 * Kunci SharedPreferences per judul/chapter milik komik contoh lama:
 * chapter terakhir, mode reader per judul, dan posisi halaman.
 * Kunci global seperti "reader_mode" tidak ikut terhapus.
 */
fun isLegacySamplePrefsKey(key: String): Boolean =
    legacySampleComicIds.any { id ->
        key == "last_chapter_$id" ||
            key == "last_chapter_key_$id" ||
            key == "reader_mode_$id"
    } || (key.startsWith("page_pos_") &&
        isLegacySampleChapterKey(key.removePrefix("page_pos_")))

/**
 * Bersihkan entri mentah backup/prefs dari data komik contoh lama:
 * kunci per judul/chapter dibuang, favorit/terbaca/riwayat disaring.
 * Kunci lain (termasuk "app_state_v1", yang dibersihkan terpisah lewat
 * [cleanLegacySampleState]) diteruskan apa adanya.
 */
fun cleanLegacySampleRawEntries(entries: Map<String, Any?>): Map<String, Any?> =
    entries.filterKeys { !isLegacySamplePrefsKey(it) }.mapValues { (key, value) ->
        when {
            key == "favorites" && value is Set<*> ->
                withoutLegacySampleComicIds(value.filterIsInstance<String>().toSet())
            key == "read_chapters" && value is Set<*> ->
                withoutLegacySampleChapterKeys(value.filterIsInstance<String>()).toSet()
            key == "history" && value is String -> {
                val parts = if (value.contains('\n')) {
                    value.split('\n')
                } else {
                    value.split(',')
                }
                withoutLegacySampleChapterKeys(parts.filter { it.isNotBlank() })
                    .joinToString("\n")
            }
            else -> value
        }
    }
