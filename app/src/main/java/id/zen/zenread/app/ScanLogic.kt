package id.zen.zenread.app

/**
 * Logika pemindaian file lokal yang murni (tanpa Android), supaya bisa
 * diuji dengan unit test JVM: natural sort, pengenalan gambar/arsip,
 * dan pengelompokan isi folder judul menjadi chapter.
 */

/** Perbandingan natural: potongan angka dibandingkan sebagai angka. */
fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var iEnd = i
            while (iEnd < a.length && a[iEnd].isDigit()) iEnd++
            var jEnd = j
            while (jEnd < b.length && b[jEnd].isDigit()) jEnd++
            val numA = a.substring(i, iEnd).trimStart('0')
            val numB = b.substring(j, jEnd).trimStart('0')
            // Angka lebih panjang (tanpa nol di depan) = angka lebih besar.
            if (numA.length != numB.length) return numA.length - numB.length
            val byDigits = numA.compareTo(numB)
            if (byDigits != 0) return byDigits
            i = iEnd
            j = jEnd
        } else {
            val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (byChar != 0) return byChar
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

val naturalComparator: Comparator<String> = Comparator { a, b -> naturalCompare(a, b) }

fun <T> List<T>.sortedNaturallyBy(selector: (T) -> String): List<T> =
    sortedWith(compareBy(naturalComparator, selector))

private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")
private val archiveExtensions = setOf("cbz", "zip")

fun extensionOf(name: String): String =
    name.substringAfterLast('.', "").lowercase()

fun isImageName(name: String): Boolean = extensionOf(name) in imageExtensions

fun isArchiveName(name: String): Boolean = extensionOf(name) in archiveExtensions

/** File/folder yang selalu diabaikan saat memindai. */
fun isJunkName(name: String): Boolean {
    val base = name.substringAfterLast('/')
    return base.startsWith(".") ||
        base.equals("__MACOSX", ignoreCase = true) ||
        base.equals("Thumbs.db", ignoreCase = true) ||
        base.equals("desktop.ini", ignoreCase = true) ||
        name.split('/').any { it == "__MACOSX" || it.startsWith(".") }
}

/** Nama tampilan: buang ekstensi arsip/gambar dari ujung nama file. */
fun displayNameOf(fileName: String): String {
    val ext = extensionOf(fileName)
    return if (ext in archiveExtensions || ext in imageExtensions) {
        fileName.dropLast(ext.length + 1).trim()
    } else {
        fileName
    }
}

enum class RawKind { DIR, ARCHIVE, IMAGE, OTHER }

/** Satu entri mentah hasil listing folder (ref = URI/path sebagai string). */
data class RawEntry(
    val name: String,
    val kind: RawKind,
    val ref: String,
)

enum class ChapterKind { DIR, ARCHIVE, LOOSE_IMAGES }

/**
 * Satu chapter hasil pengelompokan. Untuk LOOSE_IMAGES, [looseImages]
 * berisi entri gambarnya; untuk DIR/ARCHIVE, [ref] menunjuk folder/file-nya
 * dan daftar halamannya dibaca saat pemindaian Android.
 */
data class RawChapter(
    val name: String,
    val kind: ChapterKind,
    val ref: String,
    val looseImages: List<RawEntry> = emptyList(),
)

/**
 * Kelompokkan isi satu folder judul menjadi chapter, terurut natural:
 * - setiap subfolder = satu chapter,
 * - setiap file .cbz/.zip = satu chapter,
 * - semua gambar langsung digabung jadi satu chapter "Gambar".
 * Entri sampah dan non-gambar diabaikan.
 */
fun groupTitleChildren(children: List<RawEntry>): List<RawChapter> {
    val clean = children.filterNot { isJunkName(it.name) }
    val chapters = mutableListOf<RawChapter>()
    clean.filter { it.kind == RawKind.DIR }.forEach {
        chapters += RawChapter(it.name, ChapterKind.DIR, it.ref)
    }
    clean.filter { it.kind == RawKind.ARCHIVE }.forEach {
        chapters += RawChapter(displayNameOf(it.name), ChapterKind.ARCHIVE, it.ref)
    }
    val loose = clean.filter { it.kind == RawKind.IMAGE }
        .sortedNaturallyBy { it.name }
    if (loose.isNotEmpty()) {
        chapters += RawChapter("Gambar", ChapterKind.LOOSE_IMAGES, loose.first().ref, loose)
    }
    return chapters.sortedNaturallyBy { it.name }
}

/** Saring + urutkan nama entri gambar di dalam CBZ (path di dalam zip). */
fun imageEntriesOf(entryNames: List<String>): List<String> =
    entryNames
        .filter { isImageName(it) && !isJunkName(it) }
        .sortedNaturallyBy { it }
