package id.zen.zenread.app

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

/**
 * State v1.0 yang disimpan sebagai satu JSON di SharedPreferences:
 * kategori + penugasannya, metadata judul online & impor Mihon yang
 * tersimpan (supaya tetap tampil offline), tautan AniList, sumber yang
 * aktif, dan pengaturan notifikasi chapter baru.
 *
 * Token AniList SENGAJA tidak ada di sini: disimpan terpisah di Prefs dan
 * tidak pernah ikut backup.
 */
data class Category(val id: String, val name: String)

data class SavedChapter(
    val remoteId: String?,
    val title: String,
    val numberLabel: String?,
    val language: String?,
    val pages: Int = 0,
)

data class SavedComic(
    val id: String,
    val kind: ComicKind,
    val title: String,
    val author: String,
    val genre: String,
    val synopsis: String,
    val rating: Double = 0.0,
    val sourceId: String? = null,
    val remoteId: String? = null,
    val coverUrl: String? = null,
    val status: String? = null,
    val importedReadCount: Int = 0,
    val chapters: List<SavedChapter> = emptyList(),
    val coverHeaders: Map<String, String> = emptyMap(),
) {
    fun toComic(): Comic {
        val palette = savedPalette[(title.hashCode() and Int.MAX_VALUE) % savedPalette.size]
        return Comic(
            id = id,
            title = title,
            author = author,
            genre = genre,
            synopsis = synopsis,
            rating = rating,
            chapterCount = chapters.size,
            coverTop = palette.first,
            coverBottom = palette.second,
            accent = Color(0xFFF5B544),
            coverPage = coverUrl?.let { PageRef.Remote(it, coverHeaders) },
            localChapters = chapters.mapIndexed { index, ch ->
                Chapter(
                    comicId = id,
                    number = index + 1,
                    title = ch.title,
                    pages = ch.pages,
                    stableKey = "$id|${ch.remoteId ?: index}",
                    remoteId = ch.remoteId,
                    language = ch.language,
                    numberLabel = ch.numberLabel,
                )
            },
            kind = kind,
            sourceId = sourceId,
            remoteId = remoteId,
            coverUrl = coverUrl,
            status = status,
            importedReadCount = importedReadCount,
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        put("title", title)
        put("author", author)
        put("genre", genre)
        put("synopsis", synopsis)
        put("rating", rating)
        put("sourceId", sourceId ?: JSONObject.NULL)
        put("remoteId", remoteId ?: JSONObject.NULL)
        put("coverUrl", coverUrl ?: JSONObject.NULL)
        put("status", status ?: JSONObject.NULL)
        put("importedReadCount", importedReadCount)
        put("coverHeaders", JSONObject(coverHeaders))
        put("chapters", JSONArray().apply {
            chapters.forEach { ch ->
                put(JSONObject().apply {
                    put("remoteId", ch.remoteId ?: JSONObject.NULL)
                    put("title", ch.title)
                    put("numberLabel", ch.numberLabel ?: JSONObject.NULL)
                    put("language", ch.language ?: JSONObject.NULL)
                    put("pages", ch.pages)
                })
            }
        })
    }

    companion object {
        fun fromJson(obj: JSONObject): SavedComic {
            val chaptersJson = obj.optJSONArray("chapters") ?: JSONArray()
            return SavedComic(
                id = obj.getString("id"),
                kind = runCatching { ComicKind.valueOf(obj.optString("kind")) }
                    .getOrDefault(ComicKind.ONLINE),
                title = obj.optString("title", "Tanpa judul"),
                author = obj.optString("author", ""),
                genre = obj.optString("genre", ""),
                synopsis = obj.optString("synopsis", ""),
                rating = obj.optDouble("rating", 0.0),
                sourceId = obj.optStringOrNull("sourceId"),
                remoteId = obj.optStringOrNull("remoteId"),
                coverUrl = obj.optStringOrNull("coverUrl"),
                status = obj.optStringOrNull("status"),
                importedReadCount = obj.optInt("importedReadCount", 0),
                chapters = (0 until chaptersJson.length()).map { i ->
                    val ch = chaptersJson.getJSONObject(i)
                    SavedChapter(
                        remoteId = ch.optStringOrNull("remoteId"),
                        title = ch.optString("title", ""),
                        numberLabel = ch.optStringOrNull("numberLabel"),
                        language = ch.optStringOrNull("language"),
                        pages = ch.optInt("pages", 0),
                    )
                },
                coverHeaders = obj.optJSONObject("coverHeaders")?.let { headers ->
                    headers.keys().asSequence().associateWith { headers.optString(it) }
                } ?: emptyMap(),
            )
        }

        fun fromComic(comic: Comic): SavedComic = SavedComic(
            id = comic.id,
            kind = comic.kind,
            title = comic.title,
            author = comic.author,
            genre = comic.genre,
            synopsis = comic.synopsis,
            rating = comic.rating,
            sourceId = comic.sourceId,
            remoteId = comic.remoteId,
            coverUrl = comic.coverUrl,
            status = comic.status,
            importedReadCount = comic.importedReadCount,
            coverHeaders = comic.coverHeaders,
            chapters = chaptersOf(comic).map { ch ->
                SavedChapter(ch.remoteId, ch.title, ch.numberLabel, ch.language, ch.pages)
            },
        )
    }
}

private val savedPalette = listOf(
    Color(0xFF14586B) to Color(0xFF082A36),
    Color(0xFF5C3A21) to Color(0xFF241407),
    Color(0xFF2E2A55) to Color(0xFF100E26),
    Color(0xFF0E4D4A) to Color(0xFF052624),
    Color(0xFF6B1220) to Color(0xFF2A050B),
)

data class AniListLink(
    val comicId: String,
    val anilistId: Int,
    val title: String,
    val score: Double? = null,
    val status: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("comicId", comicId)
        put("anilistId", anilistId)
        put("title", title)
        put("score", score ?: JSONObject.NULL)
        put("status", status ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(obj: JSONObject): AniListLink = AniListLink(
            comicId = obj.getString("comicId"),
            anilistId = obj.getInt("anilistId"),
            title = obj.optString("title", ""),
            score = if (obj.isNull("score")) null else obj.optDouble("score"),
            status = obj.optStringOrNull("status"),
        )
    }
}

data class AppState(
    val categories: List<Category> = emptyList(),
    /** comicId -> kumpulan categoryId. */
    val assignments: Map<String, Set<String>> = emptyMap(),
    /** Metadata judul online/impor yang tersimpan di perpustakaan. */
    val savedComics: List<SavedComic> = emptyList(),
    val anilistLinks: Map<String, AniListLink> = emptyMap(),
    /** Sumber online yang dimatikan pengguna (default semua aktif). */
    val disabledSources: Set<String> = emptySet(),
    val notificationsEnabled: Boolean = false,
    val lastUpdateCheck: Long = 0L,
    /** comicId -> kunci chapter terbaru yang sudah diketahui. */
    val knownLatestChapter: Map<String, String> = emptyMap(),
    /** comicId yang punya chapter baru belum dilihat. */
    val newChapterBadges: Set<String> = emptySet(),
    /** Repo ekstensi (index.pb) pilihan pengguna + fingerprint tepercaya. */
    val extensionRepos: List<ExtensionRepo> = listOf(ExtensionRepo.KEIYOUSHI),
    /** Sumber yang disematkan (pin) di tab Sumber Jelajah. */
    val pinnedSources: Set<String> = emptySet(),
    /** Sumber terakhir dibuka, terbaru di depan (maks 5). */
    val recentSources: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("categories", JSONArray().apply {
            categories.forEach {
                put(JSONObject().put("id", it.id).put("name", it.name))
            }
        })
        put("assignments", JSONObject().apply {
            assignments.forEach { (comicId, cats) ->
                put(comicId, JSONArray(cats.toList()))
            }
        })
        put("savedComics", JSONArray().apply { savedComics.forEach { put(it.toJson()) } })
        put("anilistLinks", JSONArray().apply { anilistLinks.values.forEach { put(it.toJson()) } })
        put("disabledSources", JSONArray(disabledSources.toList()))
        put("notificationsEnabled", notificationsEnabled)
        put("lastUpdateCheck", lastUpdateCheck)
        put("knownLatestChapter", JSONObject(knownLatestChapter))
        put("newChapterBadges", JSONArray(newChapterBadges.toList()))
        put("pinnedSources", JSONArray(pinnedSources.toList()))
        put("recentSources", JSONArray(recentSources))
        put("extensionRepos", JSONArray().apply {
            extensionRepos.forEach { repo ->
                put(JSONObject().apply {
                    put("url", repo.url)
                    put("trustedFingerprint", repo.trustedFingerprint ?: JSONObject.NULL)
                })
            }
        })
    }

    companion object {
        fun fromJson(obj: JSONObject): AppState {
            val categoriesJson = obj.optJSONArray("categories") ?: JSONArray()
            val assignmentsJson = obj.optJSONObject("assignments") ?: JSONObject()
            val savedJson = obj.optJSONArray("savedComics") ?: JSONArray()
            val linksJson = obj.optJSONArray("anilistLinks") ?: JSONArray()
            val knownJson = obj.optJSONObject("knownLatestChapter") ?: JSONObject()
            // Data lama/backup lama: entri komik contoh yang sudah
            // dihapus tidak boleh hidup lagi lewat state tersimpan.
            return cleanLegacySampleState(AppState(
                categories = (0 until categoriesJson.length()).map { i ->
                    val c = categoriesJson.getJSONObject(i)
                    Category(c.getString("id"), c.optString("name", ""))
                },
                assignments = assignmentsJson.keys().asSequence().associateWith { comicId ->
                    val arr = assignmentsJson.optJSONArray(comicId) ?: JSONArray()
                    (0 until arr.length()).map { arr.getString(it) }.toSet()
                },
                savedComics = (0 until savedJson.length()).map {
                    SavedComic.fromJson(savedJson.getJSONObject(it))
                },
                anilistLinks = (0 until linksJson.length()).map {
                    AniListLink.fromJson(linksJson.getJSONObject(it))
                }.associateBy { it.comicId },
                disabledSources = obj.optJSONArray("disabledSources")
                    ?.let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() }
                    ?: emptySet(),
                notificationsEnabled = obj.optBoolean("notificationsEnabled", false),
                lastUpdateCheck = obj.optLong("lastUpdateCheck", 0L),
                knownLatestChapter = knownJson.keys().asSequence()
                    .associateWith { knownJson.optString(it) },
                newChapterBadges = obj.optJSONArray("newChapterBadges")
                    ?.let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() }
                    ?: emptySet(),
                pinnedSources = obj.optJSONArray("pinnedSources")
                    ?.let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() }
                    ?: emptySet(),
                recentSources = obj.optJSONArray("recentSources")
                    ?.let { arr -> (0 until arr.length()).map { arr.getString(it) } }
                    ?: emptyList(),
                extensionRepos = obj.optJSONArray("extensionRepos")?.let { arr ->
                    (0 until arr.length()).map { i ->
                        val repo = arr.getJSONObject(i)
                        ExtensionRepo(
                            url = repo.optString("url"),
                            trustedFingerprint = repo.optStringOrNull("trustedFingerprint"),
                        )
                    }.filter { it.url.isNotBlank() }
                } ?: listOf(ExtensionRepo.KEIYOUSHI),
            ))
        }
    }
}

/**
 * Buang semua rujukan ke komik contoh lama dari state: penugasan
 * kategori, judul tersimpan, tautan AniList, chapter terbaru yang
 * diketahui, dan badge chapter baru.
 */
fun cleanLegacySampleState(state: AppState): AppState = state.copy(
    assignments = state.assignments.filterKeys { !isLegacySampleComicId(it) },
    savedComics = state.savedComics.filterNot { isLegacySampleComicId(it.id) },
    anilistLinks = state.anilistLinks.filterKeys { !isLegacySampleComicId(it) },
    knownLatestChapter = state.knownLatestChapter
        .filterKeys { !isLegacySampleComicId(it) },
    newChapterBadges = withoutLegacySampleComicIds(state.newChapterBadges),
)

fun JSONObject.optStringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).ifBlank { null }

/** Gabung dua state (impor backup mode gabung): data baru melengkapi yang ada. */
fun mergeStates(current: AppState, incoming: AppState): AppState {
    val categories = (current.categories + incoming.categories)
        .distinctBy { it.id }
    val assignments = (current.assignments.keys + incoming.assignments.keys)
        .associateWith { comicId ->
            (current.assignments[comicId] ?: emptySet()) +
                (incoming.assignments[comicId] ?: emptySet())
        }
    val saved = (incoming.savedComics + current.savedComics).distinctBy { it.id }
    return cleanLegacySampleState(current.copy(
        categories = categories,
        assignments = assignments,
        savedComics = saved,
        anilistLinks = incoming.anilistLinks + current.anilistLinks,
        disabledSources = current.disabledSources,
        knownLatestChapter = incoming.knownLatestChapter + current.knownLatestChapter,
        newChapterBadges = current.newChapterBadges + incoming.newChapterBadges,
        extensionRepos = (current.extensionRepos + incoming.extensionRepos)
            .distinctBy { it.url },
        pinnedSources = current.pinnedSources + incoming.pinnedSources,
        recentSources = (current.recentSources + incoming.recentSources)
            .distinct().take(5),
    ))
}

// ---- Logika kategori (murni, teruji unit test) ----

fun newCategoryId(existing: List<Category>, name: String): String {
    val base = "cat-" + name.lowercase()
        .replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "kategori" }
    if (existing.none { it.id == base }) return base
    var n = 2
    while (existing.any { it.id == "$base-$n" }) n++
    return "$base-$n"
}

fun addCategory(state: AppState, name: String): AppState {
    val trimmed = name.trim()
    if (trimmed.isBlank()) return state
    if (state.categories.any { it.name.equals(trimmed, ignoreCase = true) }) return state
    return state.copy(
        categories = state.categories + Category(newCategoryId(state.categories, trimmed), trimmed),
    )
}

fun renameCategory(state: AppState, categoryId: String, name: String): AppState {
    val trimmed = name.trim()
    if (trimmed.isBlank()) return state
    return state.copy(
        categories = state.categories.map {
            if (it.id == categoryId) it.copy(name = trimmed) else it
        },
    )
}

/** Hapus kategori; judul di dalamnya tidak ikut terhapus. */
fun deleteCategory(state: AppState, categoryId: String): AppState = state.copy(
    categories = state.categories.filterNot { it.id == categoryId },
    assignments = state.assignments.mapValues { (_, cats) -> cats - categoryId }
        .filterValues { it.isNotEmpty() },
)

fun setComicCategories(
    state: AppState,
    comicId: String,
    categoryIds: Set<String>,
): AppState {
    val valid = categoryIds intersect state.categories.map { it.id }.toSet()
    return state.copy(
        assignments = if (valid.isEmpty()) {
            state.assignments - comicId
        } else {
            state.assignments + (comicId to valid)
        },
    )
}

fun comicsInCategory(state: AppState, categoryId: String): Set<String> =
    state.assignments.filterValues { categoryId in it }.keys
