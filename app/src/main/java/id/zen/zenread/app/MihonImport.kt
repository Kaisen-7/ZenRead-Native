package id.zen.zenread.app

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * Impor backup Mihon/Tachiyomi (.tachibk) v1.0.
 *
 * File .tachibk adalah protobuf yang di-gzip. Parser wire-format di bawah
 * ditulis sendiri (tanpa library protobuf) dan hanya mengambil field yang
 * dikenal dari skema BackupManga:
 *   1 source (varint), 2 url, 3 title, 4 artist, 5 author,
 *   6 description, 7 genre (berulang), 8 status, 9 thumbnailUrl,
 *   13 categories (varint berulang), 16 chapters (pesan berulang;
 *   di dalamnya field 5 = read flag), 17 tracking, ...
 * Backup root: field 1 = daftar BackupManga, field 2 = daftar kategori
 * (BackupCategory: 1 name, 2 order).
 *
 * Hasil impor adalah entri metadata berlabel "Impor Mihon": judul,
 * kategori, dan jumlah chapter terbaca. Isinya belum bisa dibaca sampai
 * dicocokkan ke sumber online/lokal (ada tombol cari di MangaDex).
 */
data class MihonImportedTitle(
    val title: String,
    val author: String,
    val synopsis: String,
    val genres: List<String>,
    val thumbnailUrl: String?,
    val categoryNames: List<String>,
    val chapterCount: Int,
    val readCount: Int,
    val sourceUrl: String,
)

data class MihonBackup(
    val titles: List<MihonImportedTitle>,
    val categoryNames: List<String>,
) {
    val totalReadChapters: Int get() = titles.sumOf { it.readCount }
}

/** Satu field protobuf mentah: nomor field + nilai sesuai wire type. */
internal sealed interface ProtoValue {
    data class Varint(val value: Long) : ProtoValue
    data class Bytes(val value: ByteArray) : ProtoValue
    data class Fixed32(val value: Int) : ProtoValue
    data class Fixed64(val value: Long) : ProtoValue
}

internal class ProtoReader(private val bytes: ByteArray) {
    private var pos = 0

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (pos >= bytes.size) throw IllegalArgumentException("Data protobuf terpotong.")
            val b = bytes[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
            if (shift > 63) throw IllegalArgumentException("Varint protobuf tidak valid.")
        }
    }

    /** Baca semua field sampai habis; field tak dikenal tetap dikembalikan apa adanya. */
    fun readAllFields(): List<Pair<Int, ProtoValue>> {
        val fields = mutableListOf<Pair<Int, ProtoValue>>()
        while (pos < bytes.size) {
            val tag = readVarint()
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            if (fieldNumber <= 0) throw IllegalArgumentException("Nomor field protobuf tidak valid.")
            val value: ProtoValue = when (wireType) {
                0 -> ProtoValue.Varint(readVarint())
                1 -> {
                    if (pos + 8 > bytes.size) throw IllegalArgumentException("Data protobuf terpotong.")
                    var v = 0L
                    for (i in 0 until 8) v = v or ((bytes[pos + i].toLong() and 0xFF) shl (8 * i))
                    pos += 8
                    ProtoValue.Fixed64(v)
                }
                2 -> {
                    val length = readVarint()
                    if (length < 0 || pos + length > bytes.size) {
                        throw IllegalArgumentException("Panjang field protobuf tidak valid.")
                    }
                    val slice = bytes.copyOfRange(pos, pos + length.toInt())
                    pos += length.toInt()
                    ProtoValue.Bytes(slice)
                }
                5 -> {
                    if (pos + 4 > bytes.size) throw IllegalArgumentException("Data protobuf terpotong.")
                    var v = 0
                    for (i in 0 until 4) v = v or ((bytes[pos + i].toInt() and 0xFF) shl (8 * i))
                    pos += 4
                    ProtoValue.Fixed32(v)
                }
                else -> throw IllegalArgumentException(
                    "Wire type protobuf $wireType tidak dikenal; file mungkin rusak.",
                )
            }
            fields += fieldNumber to value
        }
        return fields
    }
}

private fun List<Pair<Int, ProtoValue>>.strings(field: Int): List<String> =
    filter { it.first == field }
        .mapNotNull { (it.second as? ProtoValue.Bytes)?.value?.toString(Charsets.UTF_8) }

private fun List<Pair<Int, ProtoValue>>.string(field: Int): String? =
    strings(field).firstOrNull()

private fun List<Pair<Int, ProtoValue>>.messages(field: Int): List<List<Pair<Int, ProtoValue>>> =
    filter { it.first == field }
        .mapNotNull { (it.second as? ProtoValue.Bytes)?.value }
        .map { ProtoReader(it).readAllFields() }

private fun List<Pair<Int, ProtoValue>>.varints(field: Int): List<Long> =
    filter { it.first == field }
        .flatMap { (_, value) ->
            when (value) {
                is ProtoValue.Varint -> listOf(value.value)
                // Packed repeated varint.
                is ProtoValue.Bytes -> {
                    val reader = ProtoReader(value.value)
                    val result = mutableListOf<Long>()
                    runCatching {
                        while (true) result += reader.readVarint()
                    }
                    result
                }
                else -> emptyList()
            }
        }

/**
 * Parse isi .tachibk (gzip protobuf). Melempar IllegalArgumentException
 * berpesan jelas bila file rusak / bukan backup Mihon.
 */
fun parseMihonBackup(bytes: ByteArray): MihonBackup {
    val raw = try {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
    } catch (e: Exception) {
        throw IllegalArgumentException(
            "File ini bukan backup Mihon yang valid (bukan gzip .tachibk).",
        )
    }
    val root = try {
        ProtoReader(raw).readAllFields()
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException(
            "Isi backup Mihon rusak dan tidak bisa dibaca: ${e.message}",
        )
    }
    val categoryNames = root.messages(2).mapNotNull { it.string(1) }
    val mangaMessages = root.messages(1)
    if (mangaMessages.isEmpty()) {
        throw IllegalArgumentException(
            "Tidak ada judul di dalam backup ini. Pastikan file-nya backup " +
                "perpustakaan Mihon/Tachiyomi (.tachibk).",
        )
    }
    val titles = mangaMessages.mapNotNull { manga ->
        val title = manga.string(3)?.ifBlank { null } ?: return@mapNotNull null
        val chapters = manga.messages(16)
        val readCount = chapters.count { chapter ->
            chapter.varints(5).any { it != 0L }
        }
        val categoryIndexes = manga.varints(13).map { it.toInt() }
        MihonImportedTitle(
            title = title,
            author = manga.string(5) ?: manga.string(4) ?: "",
            synopsis = manga.string(6) ?: "",
            genres = manga.strings(7),
            thumbnailUrl = manga.string(9),
            categoryNames = categoryIndexes.mapNotNull { categoryNames.getOrNull(it) },
            chapterCount = chapters.size,
            readCount = readCount,
            sourceUrl = manga.string(2) ?: "",
        )
    }
    if (titles.isEmpty()) {
        throw IllegalArgumentException("Backup terbaca, tetapi tidak ada judul yang dikenali.")
    }
    return MihonBackup(titles, categoryNames)
}

/** Ubah hasil impor menjadi SavedComic berlabel Impor Mihon. */
fun MihonImportedTitle.toSavedComic(): SavedComic = SavedComic(
    id = "impor:" + sha256Hex(title.lowercase() + "|" + sourceUrl).take(16),
    kind = ComicKind.IMPORTED,
    title = title,
    author = author.ifBlank { "Impor Mihon" },
    genre = genres.take(3).joinToString(", ").ifBlank { "Impor Mihon" },
    synopsis = synopsis.ifBlank {
        "Diimpor dari backup Mihon. Belum terhubung ke sumber bacaan — " +
            "cari judul yang sama di MangaDex untuk mulai membaca di ZenRead."
    },
    coverUrl = thumbnailUrl,
    importedReadCount = readCount,
    chapters = emptyList(),
)
