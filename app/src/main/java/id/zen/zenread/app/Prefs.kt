package id.zen.zenread.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Persistensi sederhana ZenRead memakai SharedPreferences, tanpa library
 * tambahan. Menyimpan favorit, chapter yang sudah dibaca, chapter terakhir
 * per komik, riwayat baca, dan daftar sumber lokal (folder/CBZ pilihan
 * Master lewat Storage Access Framework).
 */
class Prefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("zenread_native", Context.MODE_PRIVATE)

    init {
        cleanLegacySampleData()
    }

    /**
     * Sekali jalan tiap aplikasi dibuka: hapus fisik data komik contoh
     * lama (favorit, terbaca, riwayat, chapter terakhir, posisi halaman,
     * mode reader per judul, dan rujukan di state v1.0) supaya judul
     * contoh yang sudah dihapus tidak muncul lagi. Idempoten dan murah
     * bila sudah bersih.
     */
    private fun cleanLegacySampleData() {
        val editor = prefs.edit()
        var changed = false

        // Baca mentah (getter sudah tersaring) supaya pembersihan fisik
        // benar-benar menulis ulang nilai lama yang masih kotor.
        val rawFavorites = prefs.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()
        val cleanFavorites = withoutLegacySampleComicIds(rawFavorites)
        if (cleanFavorites != rawFavorites) {
            editor.putStringSet(KEY_FAVORITES, cleanFavorites)
            changed = true
        }
        val rawRead = prefs.getStringSet(KEY_READ, emptySet()) ?: emptySet()
        val cleanRead = withoutLegacySampleChapterKeys(rawRead).toSet()
        if (cleanRead != rawRead) {
            editor.putStringSet(KEY_READ, cleanRead)
            changed = true
        }
        val rawHistory = prefs.getString(KEY_HISTORY, "") ?: ""
        val historyParts = if (rawHistory.contains('\n')) {
            rawHistory.split('\n')
        } else {
            rawHistory.split(',')
        }.filter { it.isNotBlank() }
        val cleanHistory = withoutLegacySampleChapterKeys(historyParts)
        if (cleanHistory != historyParts) {
            editor.putString(KEY_HISTORY, cleanHistory.joinToString("\n"))
            changed = true
        }
        prefs.all.keys.forEach { key ->
            if (isLegacySamplePrefsKey(key)) {
                editor.remove(key)
                changed = true
            }
        }
        val rawState = prefs.getString(KEY_APP_STATE, null)
        if (rawState != null && legacySampleComicIds.any { rawState.contains(it) }) {
            editor.putString(KEY_APP_STATE, cleanAppStateRaw(rawState))
            changed = true
        }
        if (changed) editor.apply()
    }

    /** JSON state v1.0 tanpa rujukan komik contoh lama; rusak = apa adanya. */
    private fun cleanAppStateRaw(raw: String): String =
        runCatching {
            cleanLegacySampleState(AppState.fromJson(org.json.JSONObject(raw)))
                .toJson().toString()
        }.getOrDefault(raw)

    var favorites: Set<String>
        get() = withoutLegacySampleComicIds(
            prefs.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet(),
        )
        set(value) {
            prefs.edit()
                .putStringSet(KEY_FAVORITES, withoutLegacySampleComicIds(value))
                .apply()
        }

    var readChapters: Set<String>
        get() = withoutLegacySampleChapterKeys(
            prefs.getStringSet(KEY_READ, emptySet()) ?: emptySet(),
        ).toSet()
        set(value) {
            prefs.edit()
                .putStringSet(KEY_READ, withoutLegacySampleChapterKeys(value).toSet())
                .apply()
        }

    /**
     * Riwayat: daftar kunci chapter, terbaru di depan. Sejak v0.2 kunci
     * chapter lokal berbasis URI, jadi pemisahnya baris baru; format lama
     * v0.1 (koma) tetap terbaca.
     */
    var history: List<String>
        get() {
            val raw = prefs.getString(KEY_HISTORY, "") ?: ""
            if (raw.isBlank()) return emptyList()
            val parts = if (raw.contains('\n')) raw.split('\n') else raw.split(',')
            return withoutLegacySampleChapterKeys(parts.filter { it.isNotBlank() })
        }
        set(value) {
            prefs.edit().putString(
                KEY_HISTORY,
                withoutLegacySampleChapterKeys(value).joinToString("\n"),
            ).apply()
        }

    fun lastChapter(comicId: String): Int =
        prefs.getInt(KEY_LAST_PREFIX + comicId, 0)

    fun setLastChapter(comicId: String, chapter: Int) {
        prefs.edit().putInt(KEY_LAST_PREFIX + comicId, chapter).apply()
    }

    /** Kunci chapter terakhir per komik (stabil untuk komik lokal). */
    fun lastChapterKey(comicId: String): String? =
        prefs.getString(KEY_LAST_KEY_PREFIX + comicId, null)

    fun setLastChapterKey(comicId: String, chapterKey: String) {
        prefs.edit().putString(KEY_LAST_KEY_PREFIX + comicId, chapterKey).apply()
    }

    /** Mode reader bawaan global (v0.3). */
    var readerMode: ReaderMode
        get() = ReaderMode.fromName(prefs.getString(KEY_READER_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_READER_MODE, value.name).apply()
        }

    /**
     * Mode reader per judul; null bila judul belum pernah diatur sendiri.
     * Mode per judul mengalahkan mode global.
     */
    fun readerModeFor(comicId: String): ReaderMode? =
        prefs.getString(KEY_READER_MODE_PREFIX + comicId, null)
            ?.let { ReaderMode.fromName(it) }

    fun setReaderModeFor(comicId: String, mode: ReaderMode) {
        prefs.edit().putString(KEY_READER_MODE_PREFIX + comicId, mode.name).apply()
    }

    /** Posisi halaman terakhir per chapter (0-based), untuk lanjut baca. */
    fun pagePosition(chapterKey: String): Int =
        prefs.getInt(KEY_PAGE_POS_PREFIX + chapterKey, 0)

    fun setPagePosition(chapterKey: String, position: Int) {
        prefs.edit().putInt(KEY_PAGE_POS_PREFIX + chapterKey, position).apply()
    }

    /** Sumber lokal yang ditambah Master: satu baris "JENIS\tURI\tNAMA". */
    var localSources: List<LocalSource>
        get() = (prefs.getString(KEY_SOURCES, "") ?: "")
            .split('\n')
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 2) {
                    null
                } else {
                    val kind = runCatching { SourceKind.valueOf(parts[0]) }.getOrNull()
                        ?: return@mapNotNull null
                    LocalSource(kind, parts[1], parts.getOrElse(2) { parts[1] })
                }
            }
        set(value) {
            val raw = value.joinToString("\n") {
                "${it.kind.name}\t${it.uri}\t${it.name.replace('\t', ' ').replace('\n', ' ')}"
            }
            prefs.edit().putString(KEY_SOURCES, raw).apply()
        }

    /** State v1.0 (kategori, judul tersimpan, tautan AniList, pengaturan). */
    var appState: AppState
        get() {
            val raw = prefs.getString(KEY_APP_STATE, null) ?: return AppState()
            return runCatching { AppState.fromJson(org.json.JSONObject(raw)) }
                .getOrDefault(AppState())
        }
        set(value) {
            prefs.edit().putString(
                KEY_APP_STATE,
                cleanLegacySampleState(value).toJson().toString(),
            ).apply()
        }

    /**
     * Token AniList pribadi. Disimpan lokal saja dan TIDAK PERNAH ikut
     * backup (lihat Backup.kt yang tidak membaca kunci ini).
     */
    var anilistToken: String
        get() = prefs.getString(KEY_ANILIST_TOKEN, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_ANILIST_TOKEN, value.trim()).apply()
        }

    /** Semua entri mentah untuk backup, kecuali token AniList. */
    fun snapshotForBackup(): Map<String, Any?> =
        cleanLegacySampleRawEntries(
            prefs.all.filterKeys { it != KEY_ANILIST_TOKEN },
        ).mapValues { (key, value) ->
            if (key == KEY_APP_STATE && value is String) {
                cleanAppStateRaw(value)
            } else {
                value
            }
        }

    /**
     * Terapkan entri hasil impor backup. Mode timpa menghapus entri lama
     * (token AniList tetap dipertahankan); mode gabung hanya menambah.
     */
    fun restoreFromBackup(entries: Map<String, Any?>, replace: Boolean) {
        val editor = prefs.edit()
        if (replace) {
            val token = anilistToken
            editor.clear()
            if (token.isNotBlank()) editor.putString(KEY_ANILIST_TOKEN, token)
        }
        cleanLegacySampleRawEntries(entries).forEach { (key, value) ->
            if (key == KEY_ANILIST_TOKEN) return@forEach
            when (value) {
                is String -> editor.putString(
                    key,
                    if (key == KEY_APP_STATE) cleanAppStateRaw(value) else value,
                )
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(
                    key, value.filterIsInstance<String>().toSet(),
                )
            }
        }
        editor.apply()
    }

    private companion object {
        const val KEY_FAVORITES = "favorites"
        const val KEY_READ = "read_chapters"
        const val KEY_HISTORY = "history"
        const val KEY_LAST_PREFIX = "last_chapter_"
        const val KEY_LAST_KEY_PREFIX = "last_chapter_key_"
        const val KEY_SOURCES = "local_sources"
        const val KEY_READER_MODE = "reader_mode"
        const val KEY_READER_MODE_PREFIX = "reader_mode_"
        const val KEY_PAGE_POS_PREFIX = "page_pos_"
        const val KEY_APP_STATE = "app_state_v1"
        const val KEY_ANILIST_TOKEN = "anilist_token"
    }
}
