package id.zen.zenread.app

import androidx.compose.ui.graphics.Color

/**
 * Data contoh ZenRead v0.1.
 *
 * Semua judul, penulis, dan sinopsis di bawah ini fiktif dan orisinal,
 * dibuat khusus sebagai data contoh. Sampul tidak memakai gambar apa pun:
 * sampul digambar dengan Compose dari warna dan inisial judul.
 */
/** Sumber satu halaman: contoh placeholder, file gambar, atau entri di dalam CBZ/ZIP. */
sealed interface PageRef {
    data object Sample : PageRef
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
enum class ComicKind { SAMPLE, LOCAL, ONLINE, IMPORTED }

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
    /** true untuk katalog contoh fiktif bawaan; false untuk file lokal Master. */
    val isSample: Boolean = true,
    /** Halaman pertama sebagai sampul (komik lokal); null = sampul digambar. */
    val coverPage: PageRef? = null,
    /** Chapter asli hasil pindai (komik lokal); kosong untuk komik contoh. */
    val localChapters: List<Chapter> = emptyList(),
    /** Asal judul: contoh, lokal, online, atau impor Mihon (v1.0). */
    val kind: ComicKind = if (isSample) ComicKind.SAMPLE else ComicKind.LOCAL,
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
    /** Halaman asli (komik lokal); untuk contoh berisi PageRef.Sample. */
    val pageRefs: List<PageRef> = emptyList(),
    /** Kunci stabil berbasis URI (komik lokal); null = kunci contoh lama. */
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

private val chapterTitles = listOf(
    "Awal yang Tenang",
    "Jejak di Persimpangan",
    "Keputusan Pertama",
    "Bayangan Masa Lalu",
    "Ujian di Tengah Jalan",
    "Rahasia yang Terbuka",
    "Langkah yang Berani",
    "Pertemuan Tak Terduga",
    "Harga Sebuah Janji",
    "Malam Paling Panjang",
    "Titik Balik",
    "Fajar Baru",
)

fun chaptersOf(comic: Comic): List<Chapter> =
    if (comic.localChapters.isNotEmpty()) {
        comic.localChapters
    } else {
        (1..comic.chapterCount).map { number ->
            val pageCount = 10 + (number % 5)
            Chapter(
                comicId = comic.id,
                number = number,
                title = chapterTitles[(number - 1) % chapterTitles.size],
                pages = pageCount,
                pageRefs = List(pageCount) { PageRef.Sample },
            )
        }
    }

val sampleComics: List<Comic> = listOf(
    Comic(
        id = "pedang-fajar",
        title = "Pedang Fajar",
        author = "Raka Pradana",
        genre = "Aksi",
        synopsis = "Seorang pandai besi muda mewarisi pedang yang hanya bersinar saat fajar. " +
            "Setiap matahari terbit, ia harus memilih: melindungi desanya atau mengejar kebenaran " +
            "tentang asal-usul pedang itu.",
        rating = 4.8,
        chapterCount = 24,
        coverTop = Color(0xFF7A2E0E),
        coverBottom = Color(0xFF2B1206),
        accent = Color(0xFFF5B544),
    ),
    Comic(
        id = "kota-di-atas-awan",
        title = "Kota di Atas Awan",
        author = "Sinta Larasati",
        genre = "Fantasi",
        synopsis = "Di kota yang melayang di atas lautan awan, seorang kurir surat menemukan " +
            "pesan yang ditujukan kepada dirinya sendiri — dari lima puluh tahun yang akan datang.",
        rating = 4.9,
        chapterCount = 18,
        coverTop = Color(0xFF14586B),
        coverBottom = Color(0xFF082A36),
        accent = Color(0xFF9BE3F5),
    ),
    Comic(
        id = "kedai-kopi-terakhir",
        title = "Kedai Kopi Terakhir",
        author = "Bimo Aditama",
        genre = "Romansa",
        synopsis = "Kedai kopi kecil di ujung gang hanya buka saat hujan. Dua pelanggan tetapnya " +
            "selalu datang pada jam yang sama, tetapi tidak pernah berani saling menyapa.",
        rating = 4.6,
        chapterCount = 12,
        coverTop = Color(0xFF5C3A21),
        coverBottom = Color(0xFF241407),
        accent = Color(0xFFFFD9A0),
    ),
    Comic(
        id = "arsip-larut-malam",
        title = "Arsip Larut Malam",
        author = "Dewi Anggraini",
        genre = "Misteri",
        synopsis = "Seorang arsiparis menemukan berkas kasus yang belum pernah terjadi. " +
            "Setiap halaman yang ia baca membuat kejadian di dalamnya semakin dekat menjadi nyata.",
        rating = 4.7,
        chapterCount = 20,
        coverTop = Color(0xFF2E2A55),
        coverBottom = Color(0xFF100E26),
        accent = Color(0xFFB8B2FF),
    ),
    Comic(
        id = "penjaga-mercusuar",
        title = "Penjaga Mercusuar",
        author = "Yusuf Hamdani",
        genre = "Fantasi",
        synopsis = "Mercusuar tua di tepi karang tidak memandu kapal, melainkan memandu ingatan " +
            "yang hilang kembali kepada pemiliknya. Penjaga barunya justru kehilangan ingatannya sendiri.",
        rating = 4.8,
        chapterCount = 15,
        coverTop = Color(0xFF0E4D4A),
        coverBottom = Color(0xFF052624),
        accent = Color(0xFF8FF0D2),
    ),
    Comic(
        id = "tinju-jalanan-selatan",
        title = "Tinju Jalanan Selatan",
        author = "Fajar Nugroho",
        genre = "Aksi",
        synopsis = "Mantan atlet tinju yang bekerja sebagai pengantar paket kembali naik ring " +
            "demi melunasi utang bengkel ayahnya, satu pertandingan jalanan demi satu.",
        rating = 4.5,
        chapterCount = 30,
        coverTop = Color(0xFF6B1220),
        coverBottom = Color(0xFF2A050B),
        accent = Color(0xFFFF9D8A),
    ),
    Comic(
        id = "surat-dari-musim-hujan",
        title = "Surat dari Musim Hujan",
        author = "Ayu Kartika",
        genre = "Romansa",
        synopsis = "Setiap musim hujan, sebuah surat tanpa nama pengirim tiba di kotak pos " +
            "seorang guru muda. Tahun ini, surat itu memintanya membalas.",
        rating = 4.7,
        chapterCount = 10,
        coverTop = Color(0xFF274E6B),
        coverBottom = Color(0xFF0D2233),
        accent = Color(0xFFA8D8FF),
    ),
    Comic(
        id = "labirin-bawah-tanah",
        title = "Labirin Bawah Tanah",
        author = "Galih Prasetyo",
        genre = "Misteri",
        synopsis = "Tim pemetaan menemukan jaringan lorong di bawah kota yang tidak ada di peta " +
            "mana pun — dan lorong itu berubah setiap kali mereka kembali.",
        rating = 4.6,
        chapterCount = 22,
        coverTop = Color(0xFF3D4A12),
        coverBottom = Color(0xFF171F05),
        accent = Color(0xFFD6F58A),
    ),
)

val genres: List<String> = listOf("Semua", "Favorit", "Lokal", "Online", "Impor Mihon", "Contoh") +
    sampleComics.map { it.genre }.distinct()
