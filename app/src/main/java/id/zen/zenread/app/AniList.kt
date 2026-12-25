package id.zen.zenread.app

import org.json.JSONArray
import org.json.JSONObject

/**
 * Integrasi AniList v1.0.
 *
 * Pencarian memakai GraphQL publik AniList (tanpa login). Sinkron progres
 * chapter terbaca butuh token pribadi pengguna (opsional, disimpan lokal
 * saja, tidak pernah masuk backup). Tanpa token, tautan + skor/status
 * tetap tampil; yang tidak jalan hanya sinkron progresnya.
 */
data class AniListEntry(
    val id: Int,
    val title: String,
    val score: Double?,
    val status: String?,
    val chapters: Int?,
)

object AniList {
    private const val ENDPOINT = "https://graphql.anilist.co"

    fun search(query: String): List<AniListEntry> {
        val body = JSONObject().apply {
            put(
                "query",
                "query (\$search: String) { Page(perPage: 10) { media(search: \$search, " +
                    "type: MANGA, sort: SEARCH_MATCH) { id title { romaji english } " +
                    "averageScore status chapters } } }",
            )
            put("variables", JSONObject().put("search", query))
        }
        val response = try {
            Net.postJson(ENDPOINT, body.toString())
        } catch (e: NetworkException) {
            if (e.statusCode == 403) {
                throw NetworkException(
                    "AniList memblokir permintaan dari jaringan ini (HTTP 403). " +
                        "Coba lagi dari jaringan lain.",
                    403,
                )
            }
            throw e
        }
        return parseAniListSearch(response)
    }

    /**
     * Simpan progres chapter terbaca ke daftar AniList pengguna.
     * Butuh token; melempar NetworkException berpesan jelas bila gagal.
     */
    fun saveProgress(token: String, mediaId: Int, progress: Int) {
        val body = JSONObject().apply {
            put(
                "query",
                "mutation (\$mediaId: Int, \$progress: Int) { " +
                    "SaveMediaListEntry(mediaId: \$mediaId, progress: \$progress) { id progress } }",
            )
            put(
                "variables",
                JSONObject().put("mediaId", mediaId).put("progress", progress),
            )
        }
        val response = Net.postJson(
            ENDPOINT,
            body.toString(),
            mapOf("Authorization" to "Bearer $token"),
        )
        val errors = JSONObject(response).optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            val message = errors.optJSONObject(0)?.optString("message")
            throw NetworkException(
                "AniList menolak sinkron: ${message ?: "token mungkin kedaluwarsa"}.",
            )
        }
    }
}

/** Parsing respons pencarian AniList (murni, teruji unit test). */
fun parseAniListSearch(json: String): List<AniListEntry> {
    val root = JSONObject(json)
    val errors = root.optJSONArray("errors")
    if (errors != null && errors.length() > 0) {
        throw NetworkException(
            "AniList: " + (errors.optJSONObject(0)?.optString("message")
                ?: "permintaan ditolak"),
        )
    }
    val media: JSONArray = root.optJSONObject("data")
        ?.optJSONObject("Page")
        ?.optJSONArray("media") ?: return emptyList()
    return (0 until media.length()).mapNotNull { i ->
        val item = media.optJSONObject(i) ?: return@mapNotNull null
        val titleObj = item.optJSONObject("title")
        val title = titleObj?.optStringOrNull("english")
            ?: titleObj?.optStringOrNull("romaji")
            ?: return@mapNotNull null
        AniListEntry(
            id = item.optInt("id"),
            title = title,
            score = if (item.isNull("averageScore")) {
                null
            } else {
                item.optInt("averageScore") / 10.0
            },
            status = item.optStringOrNull("status"),
            chapters = if (item.isNull("chapters")) null else item.optInt("chapters"),
        )
    }
}
