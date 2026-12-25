package id.zen.zenread.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import java.io.InputStream
import java.util.zip.ZipInputStream

enum class SourceKind { FOLDER, ARCHIVE }

/** Satu sumber lokal pilihan Master: folder pohon (SAF tree) atau file CBZ/ZIP. */
data class LocalSource(
    val kind: SourceKind,
    val uri: String,
    val name: String,
)

data class ScanResult(
    val comics: List<Comic>,
    val warning: String? = null,
)

private data class DocNode(
    val name: String,
    val uri: Uri,
    val documentId: String,
    val isDir: Boolean,
)

private val localCoverPalette = listOf(
    Color(0xFF14586B) to Color(0xFF082A36),
    Color(0xFF5C3A21) to Color(0xFF241407),
    Color(0xFF2E2A55) to Color(0xFF100E26),
    Color(0xFF0E4D4A) to Color(0xFF052624),
    Color(0xFF6B1220) to Color(0xFF2A050B),
)

/**
 * Pindai satu sumber lokal menjadi daftar judul.
 *
 * Konvensi folder: setiap subfolder langsung dari folder yang dipilih =
 * satu judul. Di dalam folder judul: subfolder = chapter, file .cbz/.zip
 * = chapter, gambar langsung = satu chapter gabungan. Bila folder yang
 * dipilih tidak punya subfolder, folder itu sendiri diperlakukan sebagai
 * satu judul. File CBZ tunggal = satu judul satu chapter.
 *
 * Melempar SecurityException bila izin dicabut; pemanggil menampilkan
 * pesan yang jelas. Semua kerja IO — panggil dari background thread.
 */
fun scanSource(context: Context, source: LocalSource): ScanResult {
    val resolver = context.contentResolver
    return when (source.kind) {
        SourceKind.ARCHIVE -> {
            val uri = Uri.parse(source.uri)
            val title = displayNameOf(source.name).ifBlank { "Tanpa judul" }
            val entries = listArchiveImages(context, uri)
            if (entries.isEmpty()) {
                ScanResult(emptyList(), "Tidak ada gambar di dalam ${source.name}.")
            } else {
                val comicId = "local:${source.uri}"
                val chapter = Chapter(
                    comicId = comicId,
                    number = 1,
                    title = title,
                    pages = entries.size,
                    pageRefs = entries.map { PageRef.ZipEntry(source.uri, it) },
                    stableKey = "$comicId|${source.uri}",
                )
                ScanResult(
                    listOf(
                        localComic(
                            id = comicId,
                            title = title,
                            chapters = listOf(chapter),
                            sourceName = source.name,
                        ),
                    ),
                )
            }
        }
        SourceKind.FOLDER -> {
            val treeUri = Uri.parse(source.uri)
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootChildren = listChildren(context, treeUri, rootId)
            val titleDirs = rootChildren.filter { it.isDir && !isJunkName(it.name) }
            val comics = mutableListOf<Comic>()
            var skipped = 0
            if (titleDirs.isEmpty()) {
                // Folder tanpa subfolder: folder itu sendiri satu judul.
                val rootName = queryDisplayName(context, treeUri) ?: source.name
                val comic = scanTitleFolder(
                    context, treeUri, rootId, rootName, source.name,
                )
                if (comic != null) comics += comic else skipped++
            } else {
                titleDirs.sortedNaturallyBy { it.name }.forEach { dir ->
                    val comic = scanTitleFolder(
                        context, treeUri, dir.documentId, dir.name, source.name,
                    )
                    if (comic != null) comics += comic else skipped++
                }
            }
            val warning = when {
                comics.isEmpty() ->
                    "Tidak ditemukan komik di ${source.name}. Pastikan strukturnya: " +
                        "folder sumber berisi folder judul, di dalamnya chapter " +
                        "(subfolder gambar atau file CBZ)."
                skipped > 0 -> "$skipped folder dilewati karena tidak berisi chapter/gambar."
                else -> null
            }
            ScanResult(comics, warning)
        }
    }
}

private fun localComic(
    id: String,
    title: String,
    chapters: List<Chapter>,
    sourceName: String,
): Comic {
    val palette = localCoverPalette[(title.hashCode() and Int.MAX_VALUE) % localCoverPalette.size]
    return Comic(
        id = id,
        title = title,
        author = "File lokal",
        genre = "Lokal",
        synopsis = "Komik lokal dari \"$sourceName\" — ${chapters.size} chapter, " +
            "${chapters.sumOf { it.pageCount }} halaman. Dibaca langsung dari " +
            "penyimpanan perangkat, tanpa diunggah ke mana pun.",
        rating = 0.0,
        chapterCount = chapters.size,
        coverTop = palette.first,
        coverBottom = palette.second,
        accent = Color(0xFFF5B544),
        isSample = false,
        coverPage = chapters.firstOrNull()?.pageRefs?.firstOrNull(),
        localChapters = chapters,
    )
}

private fun scanTitleFolder(
    context: Context,
    treeUri: Uri,
    titleDocId: String,
    titleName: String,
    sourceName: String,
): Comic? {
    val children = listChildren(context, treeUri, titleDocId)
    val byRef = children.associateBy { it.uri.toString() }
    val raw = children.map { node ->
        RawEntry(
            name = node.name,
            kind = when {
                node.isDir -> RawKind.DIR
                isArchiveName(node.name) -> RawKind.ARCHIVE
                isImageName(node.name) -> RawKind.IMAGE
                else -> RawKind.OTHER
            },
            ref = node.uri.toString(),
        )
    }
    val comicId = "local:" + DocumentsContract.buildDocumentUriUsingTree(treeUri, titleDocId)
    val chapters = mutableListOf<Chapter>()
    groupTitleChildren(raw).forEach { rawChapter ->
        val pageRefs: List<PageRef> = when (rawChapter.kind) {
            ChapterKind.LOOSE_IMAGES ->
                rawChapter.looseImages.map { PageRef.ImageFile(it.ref) }
            ChapterKind.ARCHIVE -> {
                val node = byRef[rawChapter.ref] ?: return@forEach
                listArchiveImages(context, node.uri)
                    .map { PageRef.ZipEntry(rawChapter.ref, it) }
            }
            ChapterKind.DIR -> {
                val node = byRef[rawChapter.ref] ?: return@forEach
                collectImages(context, treeUri, node.documentId, depth = 0)
                    .map { PageRef.ImageFile(it.uri.toString()) }
            }
        }
        if (pageRefs.isEmpty()) return@forEach
        chapters += Chapter(
            comicId = comicId,
            number = chapters.size + 1,
            title = rawChapter.name,
            pages = pageRefs.size,
            pageRefs = pageRefs,
            stableKey = "$comicId|${rawChapter.kind}:${rawChapter.ref}",
        )
    }
    if (chapters.isEmpty()) return null
    return localComic(comicId, titleName, chapters, sourceName)
}

/** Kumpulkan gambar di folder chapter, termasuk subfolder di dalamnya. */
private fun collectImages(
    context: Context,
    treeUri: Uri,
    docId: String,
    depth: Int,
): List<DocNode> {
    if (depth > 4) return emptyList()
    val children = listChildren(context, treeUri, docId)
        .filterNot { isJunkName(it.name) }
    val images = children.filter { !it.isDir && isImageName(it.name) }
    val nested = children.filter { it.isDir }
        .flatMap { collectImages(context, treeUri, it.documentId, depth + 1) }
    return (images + nested).sortedNaturallyBy { it.name }
}

private fun listChildren(context: Context, treeUri: Uri, parentDocId: String): List<DocNode> {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    val result = mutableListOf<DocNode>()
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
            val docId = cursor.getString(0) ?: continue
            val name = cursor.getString(1) ?: continue
            val mime = cursor.getString(2)
            result += DocNode(
                name = name,
                uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                documentId = docId,
                isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR,
            )
        }
    }
    return result
}

fun queryDisplayName(context: Context, uri: Uri): String? {
    val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
    val docUri = if (DocumentsContract.isTreeUri(uri)) {
        DocumentsContract.buildDocumentUriUsingTree(
            uri, DocumentsContract.getTreeDocumentId(uri),
        )
    } else {
        uri
    }
    return runCatching {
        context.contentResolver.query(docUri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}

/** Daftar entri gambar di dalam CBZ/ZIP, terurut natural. */
fun listArchiveImages(context: Context, uri: Uri): List<String> {
    val names = mutableListOf<String>()
    context.contentResolver.openInputStream(uri)?.use { input ->
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) names += entry.name
                entry = zip.nextEntry
            }
        }
    }
    return imageEntriesOf(names)
}

private fun openPageStream(context: Context, page: PageRef): InputStream? =
    when (page) {
        is PageRef.Sample -> null
        is PageRef.Remote ->
            runCatching {
                fetchRemoteImageFile(context, page.url, page.headers).inputStream()
            }.getOrNull()
        is PageRef.DownloadedFile ->
            runCatching { java.io.File(page.path).inputStream() }.getOrNull()
        is PageRef.ImageFile ->
            context.contentResolver.openInputStream(Uri.parse(page.uri))
        is PageRef.ZipEntry -> {
            val raw = context.contentResolver.openInputStream(Uri.parse(page.archiveUri))
                ?: return null
            val zip = ZipInputStream(raw.buffered())
            var entry = zip.nextEntry
            while (entry != null && entry.name != page.entryName) {
                entry = zip.nextEntry
            }
            if (entry == null) {
                zip.close()
                null
            } else {
                zip
            }
        }
    }

private val bitmapCache = object : LruCache<String, Bitmap>(24 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
}

private fun cacheKey(page: PageRef, targetWidth: Int): String = when (page) {
    is PageRef.Sample -> "sample"
    is PageRef.ImageFile -> "img:${page.uri}@$targetWidth"
    is PageRef.ZipEntry -> "zip:${page.archiveUri}#${page.entryName}@$targetWidth"
    is PageRef.Remote -> "remote:${page.url}@$targetWidth"
    is PageRef.DownloadedFile -> "dl:${page.path}@$targetWidth"
}

/**
 * Decode satu halaman ter-sample mendekati [targetWidth] piksel supaya
 * gambar besar tidak membuat OOM. Hasil di-cache. Kerja IO + decode —
 * panggil dari background thread. Mengembalikan null bila gagal.
 */
fun decodePage(context: Context, page: PageRef, targetWidth: Int): Bitmap? {
    val key = cacheKey(page, targetWidth)
    bitmapCache.get(key)?.let { return it }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openPageStream(context, page)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        ?: return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = openPageStream(context, page)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: return null
    bitmapCache.put(key, bitmap)
    return bitmap
}
