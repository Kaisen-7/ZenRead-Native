package id.zen.zenread.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** User-Agent jelas untuk semua permintaan jaringan ZenRead. */
const val ZENREAD_USER_AGENT = "ZenRead/1.0 (Android; pembaca manga pribadi)"

class NetworkException(message: String, val statusCode: Int = -1) : Exception(message)

/**
 * Klien HTTP sederhana di atas HttpURLConnection (tanpa library tambahan).
 * Semua fungsi ini kerja jaringan — panggil dari background thread.
 */
object Net {
    fun getText(url: String, headers: Map<String, String> = emptyMap()): String {
        val connection = open(url, headers)
        try {
            val code = connection.responseCode
            if (code == 429) {
                throw NetworkException(
                    "Terlalu banyak permintaan (rate limit). Tunggu sebentar lalu coba lagi.",
                    code,
                )
            }
            if (code !in 200..299) {
                throw NetworkException("Server menjawab HTTP $code.", code)
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: Exception) {
            throw NetworkException(friendlyNetworkError(e))
        } finally {
            connection.disconnect()
        }
    }

    fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val connection = open(url, headers + ("Content-Type" to "application/json"))
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code == 429) {
                throw NetworkException(
                    "Terlalu banyak permintaan (rate limit). Tunggu sebentar lalu coba lagi.",
                    code,
                )
            }
            if (code !in 200..299) {
                val detail = runCatching {
                    connection.errorStream?.bufferedReader()?.use { it.readText() }
                }.getOrNull()?.take(200)
                throw NetworkException(
                    "Server menjawab HTTP $code." + (detail?.let { " $it" } ?: ""),
                    code,
                )
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: NetworkException) {
            throw e
        } catch (e: Exception) {
            throw NetworkException(friendlyNetworkError(e))
        } finally {
            connection.disconnect()
        }
    }

    fun downloadToFile(url: String, target: File): Long {
        val connection = open(url, emptyMap())
        try {
            val code = connection.responseCode
            if (code == 429) {
                throw NetworkException(
                    "Terlalu banyak permintaan (rate limit). Tunggu sebentar lalu coba lagi.",
                    code,
                )
            }
            if (code !in 200..299) {
                throw NetworkException("Unduhan gagal: server menjawab HTTP $code.", code)
            }
            var total = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        total += read
                    }
                }
            }
            if (total == 0L) throw NetworkException("Unduhan kosong dari server.")
            return total
        } catch (e: NetworkException) {
            target.delete()
            throw e
        } catch (e: Exception) {
            target.delete()
            throw NetworkException(friendlyNetworkError(e))
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", ZENREAD_USER_AGENT)
        headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
        return connection
    }
}

fun friendlyNetworkError(e: Exception): String = when (e) {
    is java.net.UnknownHostException ->
        "Tidak bisa menjangkau server. Periksa koneksi internet lalu coba lagi."
    is java.net.SocketTimeoutException ->
        "Koneksi ke server terlalu lama. Coba lagi sebentar lagi."
    is javax.net.ssl.SSLException ->
        "Koneksi aman (SSL) ke server gagal. Coba lagi nanti."
    else -> "Gagal terhubung: ${e.message ?: e.javaClass.simpleName}"
}

fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

/**
 * Cache gambar jaringan di disk (cacheDir/images) dengan nama hash URL.
 * Mengembalikan file gambar; mengunduh dulu bila belum ada.
 * Kerja jaringan + IO — panggil dari background thread.
 */
fun fetchRemoteImageFile(context: Context, url: String): File {
    val dir = File(context.cacheDir, "images").apply { mkdirs() }
    val file = File(dir, sha256Hex(url))
    if (file.exists() && file.length() > 0) return file
    val tmp = File(dir, sha256Hex(url) + ".tmp")
    Net.downloadToFile(url, tmp)
    if (!tmp.renameTo(file)) {
        tmp.copyTo(file, overwrite = true)
        tmp.delete()
    }
    return file
}
