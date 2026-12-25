package id.zen.zenread.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * Backup & restore ZenRead v1.0 dalam satu file JSON.
 *
 * Isi: favorit, riwayat, status terbaca, posisi halaman, mode reader
 * global + per judul, chapter terakhir, sumber lokal (URI SAF — izinnya
 * mungkin perlu diberikan ulang di perangkat baru), kategori + penugasan,
 * metadata judul online/impor, tautan AniList, dan pengaturan.
 * Token AniList tidak pernah ikut.
 */
const val BACKUP_FORMAT = "zenread-backup"
const val BACKUP_VERSION = 1

data class BackupData(
    val favorites: Set<String>,
    val readChapters: Set<String>,
    val history: List<String>,
    /** Entri mentah lain: posisi halaman, mode reader, chapter terakhir, sumber lokal. */
    val rawEntries: Map<String, Any?>,
    val state: AppState,
    val exportedAt: String,
)

fun buildBackupJson(
    favorites: Set<String>,
    readChapters: Set<String>,
    history: List<String>,
    rawEntries: Map<String, Any?>,
    state: AppState,
    exportedAt: String,
): String {
    val raw = JSONObject()
    // Ekspor tidak pernah membawa data komik contoh lama.
    cleanLegacySampleRawEntries(rawEntries).forEach { (key, value) ->
        // Kunci yang sudah punya field sendiri tidak diduplikasi.
        if (key in setOf("favorites", "read_chapters", "history", "app_state_v1")) {
            return@forEach
        }
        when (value) {
            is String -> raw.put(key, value)
            is Int -> raw.put(key, value)
            is Long -> raw.put(key, value)
            is Boolean -> raw.put(key, value)
            is Float -> raw.put(key, value.toDouble())
            is Set<*> -> raw.put(key, JSONArray(value.filterIsInstance<String>()))
        }
    }
    return JSONObject().apply {
        put("format", BACKUP_FORMAT)
        put("version", BACKUP_VERSION)
        put("exportedAt", exportedAt)
        put("favorites", JSONArray(withoutLegacySampleComicIds(favorites).toList()))
        put(
            "readChapters",
            JSONArray(withoutLegacySampleChapterKeys(readChapters)),
        )
        put("history", JSONArray(withoutLegacySampleChapterKeys(history)))
        put("entries", raw)
        put("state", cleanLegacySampleState(state).toJson())
    }.toString(2)
}

/** Parse + validasi backup. Melempar IllegalArgumentException berpesan jelas. */
fun parseBackupJson(text: String): BackupData {
    val root = runCatching { JSONObject(text) }.getOrElse {
        throw IllegalArgumentException(
            "File ini bukan JSON yang valid, jadi bukan backup ZenRead.",
        )
    }
    if (root.optString("format") != BACKUP_FORMAT) {
        throw IllegalArgumentException(
            "File ini bukan backup ZenRead (penanda format tidak ditemukan).",
        )
    }
    val version = root.optInt("version", 0)
    if (version > BACKUP_VERSION) {
        throw IllegalArgumentException(
            "Backup ini dari ZenRead versi lebih baru (format v$version). " +
                "Perbarui aplikasi dulu, lalu impor lagi.",
        )
    }
    fun stringSet(key: String): Set<String> {
        val arr = root.optJSONArray(key) ?: return emptySet()
        return (0 until arr.length()).mapNotNull { arr.optString(it).ifBlank { null } }.toSet()
    }
    fun stringList(key: String): List<String> {
        val arr = root.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).ifBlank { null } }
    }
    val entriesJson = root.optJSONObject("entries") ?: JSONObject()
    val raw = mutableMapOf<String, Any?>()
    entriesJson.keys().forEach { key ->
        raw[key] = when (val value = entriesJson.get(key)) {
            is JSONArray -> (0 until value.length())
                .mapNotNull { value.optString(it).ifBlank { null } }.toSet()
            is Int, is Long, is Boolean, is String -> value
            is Double -> if (value % 1.0 == 0.0) value.toInt() else value.toFloat()
            else -> null
        }
    }
    val state = root.optJSONObject("state")?.let {
        runCatching { AppState.fromJson(it) }.getOrElse {
            throw IllegalArgumentException("Bagian data backup rusak dan tidak bisa dibaca.")
        }
    } ?: AppState()
    // Backup lama yang masih berisi data komik contoh dibersihkan di
    // sini, jadi impor (gabung maupun timpa) tidak menghidupkannya lagi.
    return BackupData(
        favorites = withoutLegacySampleComicIds(stringSet("favorites")),
        readChapters = withoutLegacySampleChapterKeys(stringSet("readChapters")).toSet(),
        history = withoutLegacySampleChapterKeys(stringList("history")),
        rawEntries = cleanLegacySampleRawEntries(raw),
        state = cleanLegacySampleState(state),
        exportedAt = root.optString("exportedAt", ""),
    )
}

/** Nama file usulan ekspor, mis. zenread-backup-20261225.json. */
fun backupFileName(year: Int, month: Int, day: Int): String =
    "zenread-backup-%04d%02d%02d.json".format(year, month, day)
