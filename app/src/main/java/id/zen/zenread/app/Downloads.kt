package id.zen.zenread.app

import android.content.Context
import java.io.File
import org.json.JSONObject

/**
 * Unduh chapter online untuk dibaca offline (v1.0).
 *
 * Halaman disimpan di penyimpanan internal aplikasi:
 * filesDir/downloads/<hash judul>/<hash chapter>/001.jpg, 002.jpg, …
 * plus meta.json. Unduhan ditulis ke folder sementara dulu lalu dipindah
 * sekaligus; unduhan yang gagal di tengah jalan tidak pernah dianggap
 * chapter lengkap.
 */
data class DownloadedChapter(
    val comicId: String,
    val comicTitle: String,
    val chapterKey: String,
    val chapterTitle: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val directory: File,
)

private fun downloadsRoot(context: Context): File =
    File(context.filesDir, "downloads").apply { mkdirs() }

fun downloadDirFor(context: Context, comicId: String, chapterKey: String): File =
    File(
        File(downloadsRoot(context), sha256Hex(comicId).take(24)),
        sha256Hex(chapterKey).take(24),
    )

fun isChapterDownloaded(context: Context, comicId: String, chapterKey: String): Boolean {
    val dir = downloadDirFor(context, comicId, chapterKey)
    return File(dir, "meta.json").exists() &&
        dir.listFiles { f -> f.name.endsWith(".img") }?.isNotEmpty() == true
}

/** Halaman salinan unduhan sebagai PageRef, atau null bila belum terunduh. */
fun downloadedPages(
    context: Context,
    comicId: String,
    chapterKey: String,
): List<PageRef>? {
    val dir = downloadDirFor(context, comicId, chapterKey)
    if (!File(dir, "meta.json").exists()) return null
    val pages = dir.listFiles { f -> f.name.endsWith(".img") }
        ?.sortedBy { it.name }
        ?.map { PageRef.DownloadedFile(it.absolutePath) }
    return pages?.ifEmpty { null }
}

/**
 * Unduh semua halaman [pageUrls] untuk satu chapter. [onProgress] dipanggil
 * dengan (selesai, total). Melempar NetworkException bila gagal; folder
 * sementara dibersihkan sehingga tidak ada chapter setengah jadi.
 * Kerja jaringan + IO — panggil dari background thread.
 */
fun downloadChapter(
    context: Context,
    comic: Comic,
    chapter: Chapter,
    pageUrls: List<String>,
    onProgress: (Int, Int) -> Unit,
): DownloadedChapter = downloadChapterRefs(
    context, comic, chapter, pageUrls.map { PageRef.Remote(it) }, onProgress,
)

/** Unduh halaman dari PageRef.Remote (header sumber ikut dipakai). */
fun downloadChapterRefs(
    context: Context,
    comic: Comic,
    chapter: Chapter,
    pageRefs: List<PageRef>,
    onProgress: (Int, Int) -> Unit,
): DownloadedChapter {
    val pageUrls = pageRefs.filterIsInstance<PageRef.Remote>()
    require(pageUrls.isNotEmpty()) { "Chapter ini tidak punya halaman untuk diunduh." }
    val targetDir = downloadDirFor(context, comic.id, chapter.key)
    val tmpDir = File(targetDir.parentFile, targetDir.name + ".tmp")
    tmpDir.deleteRecursively()
    tmpDir.mkdirs()
    try {
        pageUrls.forEachIndexed { index, page ->
            val pageFile = File(tmpDir, "%03d.img".format(index + 1))
            Net.downloadToFile(page.url, pageFile, page.headers)
            onProgress(index + 1, pageUrls.size)
        }
        File(tmpDir, "meta.json").writeText(
            JSONObject().apply {
                put("comicId", comic.id)
                put("comicTitle", comic.title)
                put("chapterKey", chapter.key)
                put("chapterTitle", chapter.title)
                put("pageCount", pageUrls.size)
                put("downloadedAt", System.currentTimeMillis())
            }.toString(),
        )
        targetDir.deleteRecursively()
        check(tmpDir.renameTo(targetDir)) { "Gagal menyimpan hasil unduhan." }
    } catch (e: Exception) {
        tmpDir.deleteRecursively()
        throw e
    }
    return DownloadedChapter(
        comicId = comic.id,
        comicTitle = comic.title,
        chapterKey = chapter.key,
        chapterTitle = chapter.title,
        pageCount = pageUrls.size,
        sizeBytes = targetDir.walkTopDown().filter { it.isFile }.sumOf { it.length() },
        directory = targetDir,
    )
}

/** Indeks semua unduhan yang lengkap (folder .tmp/setengah jadi diabaikan). */
fun listDownloads(context: Context): List<DownloadedChapter> =
    listDownloadsFrom(downloadsRoot(context))

/** Indeks unduhan dari folder root (murni file, teruji unit test). */
fun listDownloadsFrom(root: File): List<DownloadedChapter> {
    val result = mutableListOf<DownloadedChapter>()
    root.listFiles()?.filter { it.isDirectory }?.forEach { comicDir ->
        comicDir.listFiles()?.filter { it.isDirectory && !it.name.endsWith(".tmp") }
            ?.forEach { chapterDir ->
                val metaFile = File(chapterDir, "meta.json")
                if (!metaFile.exists()) return@forEach
                val meta = runCatching { JSONObject(metaFile.readText()) }.getOrNull()
                    ?: return@forEach
                val pages = chapterDir.listFiles { f -> f.name.endsWith(".img") }
                    ?: return@forEach
                if (pages.isEmpty()) return@forEach
                result += DownloadedChapter(
                    comicId = meta.optString("comicId"),
                    comicTitle = meta.optString("comicTitle", "Tanpa judul"),
                    chapterKey = meta.optString("chapterKey"),
                    chapterTitle = meta.optString("chapterTitle", ""),
                    pageCount = pages.size,
                    sizeBytes = chapterDir.walkTopDown()
                        .filter { it.isFile }.sumOf { it.length() },
                    directory = chapterDir,
                )
            }
    }
    return result.sortedWith(compareBy({ it.comicTitle }, { it.chapterTitle }))
}

fun deleteDownload(download: DownloadedChapter) {
    download.directory.deleteRecursively()
}

fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
