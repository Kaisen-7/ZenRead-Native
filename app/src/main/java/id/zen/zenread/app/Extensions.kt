package id.zen.zenread.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.graphics.Color
import dalvik.system.PathClassLoader
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.networkJson
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingleton

/**
 * Lapisan kompatibilitas ekstensi Tachiyomi/Mihon (v1.1).
 *
 * ZenRead mendeteksi APK ekstensi yang terpasang di perangkat
 * (uses-feature "tachiyomi.extension"), memuat kelas sumbernya dengan
 * PathClassLoader, lalu membungkusnya menjadi [Source] internal supaya
 * reader/favorit/unduhan/kategori/backup yang sudah ada bisa memakainya.
 *
 * API yang ekstensi compile melawan-nya (eu.kanade.tachiyomi.source.*,
 * network, util) diadaptasi dari Mihon (Apache-2.0, lihat NOTICE.md).
 *
 * PERINGATAN: ekstensi adalah kode pihak ketiga yang berjalan di dalam
 * ZenRead dengan izin yang sama. Pasang hanya dari sumber tepercaya.
 */

typealias ExtSource = eu.kanade.tachiyomi.source.Source

const val EXTENSION_FEATURE = "tachiyomi.extension"

/** Versi lib ekstensi yang didukung lapisan ini. */
val SUPPORTED_LIB_VERSIONS = listOf(1.4, 1.5, 1.6, 1.7)

/**
 * Tentukan versi lib ekstensi: meta-data baru
 * ("tachiyomix.extensionLib", float) didahulukan; format lama mengambil
 * dua komponen pertama versionName ("1.6.12" -> 1.6).
 */
fun parseLibVersion(versionName: String?, metadataLib: Float?): Double? {
    if (metadataLib != null && metadataLib != 0.0f) {
        return metadataLib.toString().toDoubleOrNull()
    }
    val parts = versionName?.trim()?.split(".") ?: return null
    if (parts.size < 2) return null
    val major = parts[0].toIntOrNull() ?: return null
    val minor = parts[1].takeWhile { it.isDigit() }.toIntOrNull() ?: return null
    return "$major.$minor".toDouble()
}

fun isSupportedLibVersion(libVersion: Double?): Boolean =
    libVersion != null && SUPPORTED_LIB_VERSIONS.any { it == libVersion }

/** Nama kelas sumber dari meta-data, relatif (".Foo") dilengkapi nama paket. */
fun extensionClassNames(pkgName: String, metadataClass: String?): List<String> =
    metadataClass.orEmpty()
        .split(";")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { if (it.startsWith(".")) pkgName + it else it }

/** contentWarning: 0 aman, 1 campuran, 2 NSFW (format baru); nsfw lama 1 = NSFW. */
fun extensionIsNsfw(contentWarning: Int?, legacyNsfw: Int?): Boolean =
    (contentWarning ?: 0) >= 2 || (legacyNsfw ?: 0) == 1

data class InstalledExtension(
    val pkgName: String,
    val name: String,
    val versionName: String,
    val versionCode: Long,
    val libVersion: Double?,
    val nsfw: Boolean,
    /** Sumber yang berhasil dimuat (sudah dibungkus adaptor). */
    val sources: List<ExtensionSourceAdapter> = emptyList(),
    /** Pesan kesalahan bila ekstensi tidak bisa dimuat. */
    val error: String? = null,
) {
    val loaded: Boolean get() = error == null && sources.isNotEmpty()
}

@Volatile
private var injektInitialized = false

/** Daftarkan Context/NetworkHelper/Json ke Injekt sebelum ekstensi dimuat. */
fun initExtensionInjekt(context: Context) {
    if (injektInitialized) return
    synchronized(ExtensionsLock) {
        if (injektInitialized) return
        val appContext = context.applicationContext
        val network = NetworkHelper(appContext)
        Injekt.importModule(object : InjektModule {
            override fun InjektRegistrar.registerInjectables() {
                addSingleton<Context>(appContext)
                addSingleton<NetworkHelper>(network)
                addSingleton(networkJson)
            }
        })
        injektInitialized = true
    }
}

private object ExtensionsLock

/**
 * Pindai + muat semua ekstensi terpasang. Ekstensi rusak/versi lib tak
 * didukung dilaporkan per ekstensi, tidak menjatuhkan aplikasi.
 * Kerja IO + memuat kode — panggil dari background thread.
 */
fun loadInstalledExtensions(context: Context): List<InstalledExtension> {
    initExtensionInjekt(context)
    val pm = context.packageManager
    val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
    val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
        @Suppress("DEPRECATION")
        pm.getInstalledPackages(flags)
    }
    return packages
        .filter { pkg -> pkg.reqFeatures.orEmpty().any { it.name == EXTENSION_FEATURE } }
        .map { pkg -> loadOneExtension(context, pkg.packageName) }
        .sortedBy { it.name.lowercase() }
}

private fun loadOneExtension(context: Context, pkgName: String): InstalledExtension {
    val pm = context.packageManager
    val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
    val pkg = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkgName, flags)
        }
    } catch (e: Exception) {
        return InstalledExtension(pkgName, pkgName, "", 0, null, false, error = rootMessage(e))
    }
    val appInfo = pkg.applicationInfo
    val meta = appInfo?.metaData
    val name = meta?.getString("tachiyomix.name")
        ?: appInfo?.let { pm.getApplicationLabel(it).toString() }
        ?: pkgName
    val versionName = pkg.versionName.orEmpty()
    val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        pkg.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        pkg.versionCode.toLong()
    }
    val libVersion = parseLibVersion(
        versionName,
        meta?.getFloat("tachiyomix.extensionLib")?.takeUnless { it == 0.0f },
    )
    val nsfw = extensionIsNsfw(
        meta?.takeIf { it.containsKey("tachiyomix.contentWarning") }
            ?.getInt("tachiyomix.contentWarning"),
        meta?.takeIf { it.containsKey("tachiyomi.extension.nsfw") }
            ?.getInt("tachiyomi.extension.nsfw"),
    )

    fun failed(message: String) = InstalledExtension(
        pkgName, name, versionName, versionCode, libVersion, nsfw, error = message,
    )

    if (appInfo == null || meta == null) return failed("Meta-data ekstensi tidak ditemukan.")
    if (!isSupportedLibVersion(libVersion)) {
        return failed(
            "Versi lib ekstensi ${libVersion ?: "tidak dikenal"} belum didukung " +
                "(didukung: ${SUPPORTED_LIB_VERSIONS.joinToString()}).",
        )
    }
    val classNames = extensionClassNames(pkgName, meta.getString("tachiyomi.extension.class"))
    if (classNames.isEmpty()) return failed("Kelas sumber ekstensi tidak terdaftar di meta-data.")

    return try {
        val classLoader = PathClassLoader(appInfo.sourceDir, null, context.classLoader)
        val sources = classNames.flatMap { className ->
            when (val obj = Class.forName(className, false, classLoader)
                .getDeclaredConstructor().newInstance()) {
                is ExtSource -> listOf(obj)
                is SourceFactory -> obj.createSources()
                else -> throw IllegalStateException(
                    "Kelas $className bukan Source/SourceFactory (${obj.javaClass.name}).",
                )
            }
        }
        if (sources.isEmpty()) return failed("Ekstensi tidak menyediakan sumber apa pun.")
        InstalledExtension(
            pkgName = pkgName,
            name = name,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            nsfw = nsfw,
            sources = sources.map { ExtensionSourceAdapter(it, pkgName, name, nsfw) },
        )
    } catch (e: Throwable) {
        failed(rootMessage(e))
    }
}

fun rootMessage(e: Throwable): String {
    val root = generateSequence(e) { it.cause }.last()
    return listOfNotNull(root.javaClass.simpleName, root.message).joinToString(": ")
}

/**
 * Ubah kegagalan sumber ekstensi menjadi [NetworkException] berpesan utama
 * Bahasa Indonesia yang ramah; rincian teknis (kelas + pesan asli) disimpan
 * terpisah di [NetworkException.detail] untuk ditampilkan kecil di UI.
 */
internal fun friendlySourceError(sourceName: String, e: Throwable): NetworkException {
    if (e is NetworkException) return e
    val chain = generateSequence(e) { it.cause }.toList()
    val root = chain.last()
    val rootText = root.message.orEmpty()
    val allText = chain.joinToString(" ") { it.message.orEmpty() }
    val detail = rootMessage(e).take(300)

    // Pesan CloudflareInterceptor sudah ramah dan spesifik (interaktif,
    // WebView bermasalah, dst.) — pertahankan apa adanya.
    if ("cloudflare" in rootText.lowercase() &&
        ("belum berhasil diselesaikan" in rootText ||
            "verifikasi cloudflare interaktif" in rootText ||
            "thread utama" in rootText)
    ) {
        return NetworkException(rootText)
    }
    if ("cloudflare" in allText.lowercase()) {
        return NetworkException(
            "Sumber $sourceName terhalang tantangan Cloudflare yang belum " +
                "berhasil diselesaikan. Coba lagi sebentar lagi.",
            detail = detail,
        )
    }

    val httpCode = chain.filterIsInstance<HttpException>().firstOrNull()?.code
        ?: Regex("""HTTP(?: error)? (\d{3})""").find(allText)?.groupValues?.get(1)?.toIntOrNull()
    if (httpCode != null) {
        val message = when (httpCode) {
            401, 403 ->
                "Sumber $sourceName menolak akses (HTTP $httpCode). Situs mungkin " +
                    "memblokir aplikasi atau meminta verifikasi. Coba lagi nanti."
            404 -> "Sumber $sourceName tidak menemukan halaman itu (HTTP 404)."
            429 ->
                "Sumber $sourceName membatasi permintaan (HTTP 429). " +
                    "Tunggu sebentar lalu coba lagi."
            in 500..599 ->
                "Server sumber $sourceName sedang bermasalah (HTTP $httpCode). " +
                    "Coba lagi nanti."
            else -> "Sumber $sourceName menjawab HTTP $httpCode. Coba lagi nanti."
        }
        return NetworkException(message, statusCode = httpCode, detail = detail)
    }

    val message = when {
        chain.any {
            it is java.net.SocketTimeoutException ||
                it is java.io.InterruptedIOException
        } ->
            "Koneksi ke sumber $sourceName terlalu lama (timeout). " +
                "Coba lagi sebentar lagi."
        chain.any {
            it is java.net.UnknownHostException ||
                it is java.net.ConnectException ||
                it is java.net.NoRouteToHostException
        } ->
            "Tidak bisa menjangkau sumber $sourceName. Periksa koneksi " +
                "internet lalu coba lagi."
        chain.any { it is javax.net.ssl.SSLException } ->
            "Koneksi aman (SSL) ke sumber $sourceName gagal. Coba lagi nanti."
        chain.any { it is java.io.IOException } ->
            "Sumber $sourceName gagal dihubungi. Periksa koneksi internet " +
                "lalu coba lagi."
        else -> "Sumber $sourceName gagal memuat data. Coba lagi sebentar lagi."
    }
    return NetworkException(message, detail = detail)
}

// ---- Pemetaan model ekstensi -> model ZenRead (murni, teruji) ----

fun extensionComicId(sourceId: Long, mangaUrl: String): String =
    "online:ext:$sourceId:${sha256Hex(mangaUrl).take(16)}"

fun smangaToComic(
    zenSourceId: String,
    extSourceId: Long,
    sourceName: String,
    language: String,
    coverHeaders: Map<String, String>,
    manga: SManga,
): Comic {
    val genre = runCatching { manga.genres }.getOrNull()
        ?.takeIf { it.isNotEmpty() }?.joinToString(", ")
        ?: runCatching { manga.genre }.getOrNull()
        ?: sourceName
    val cover = runCatching { manga.thumbnail_url }.getOrNull()
    return Comic(
        id = extensionComicId(extSourceId, manga.url),
        title = manga.title.ifBlank { "Tanpa judul" },
        author = listOfNotNull(
            runCatching { manga.author }.getOrNull(),
            runCatching { manga.artist }.getOrNull(),
        ).filter { it.isNotBlank() }.distinct().joinToString(", ")
            .ifBlank { sourceName },
        genre = genre,
        synopsis = runCatching { manga.description }.getOrNull()
            ?.ifBlank { null } ?: "Tidak ada sinopsis dari $sourceName.",
        rating = runCatching { manga.rating?.score?.div(20.0) }.getOrNull() ?: 0.0,
        chapterCount = 0,
        coverTop = Color(0xFF14586B),
        coverBottom = Color(0xFF082A36),
        accent = Color(0xFFF5B544),
        coverPage = cover?.let { PageRef.Remote(it, coverHeaders) },
        kind = ComicKind.ONLINE,
        sourceId = zenSourceId,
        remoteId = manga.url,
        coverUrl = cover,
        status = when (runCatching { manga.status }.getOrNull()) {
            SManga.ONGOING -> "ongoing"
            SManga.COMPLETED, SManga.PUBLISHING_FINISHED -> "completed"
            SManga.ON_HIATUS -> "hiatus"
            SManga.CANCELLED -> "cancelled"
            SManga.LICENSED -> "licensed"
            else -> null
        },
        coverHeaders = coverHeaders,
    )
}

fun chapterNumberLabel(chapter: SChapter): String? {
    val number = runCatching { chapter.number }.getOrNull()
    if (!number.isNullOrBlank() && number != "nan") return number
    @Suppress("DEPRECATION")
    val legacy = runCatching { chapter.chapter_number }.getOrNull()
    if (legacy != null && legacy >= 0f) {
        return if (legacy % 1f == 0f) legacy.toInt().toString() else legacy.toString()
    }
    return null
}

fun schapterToChapter(comicId: String, language: String, chapter: SChapter): Chapter =
    Chapter(
        comicId = comicId,
        number = 0,
        title = chapter.name.ifBlank { "Chapter" },
        pages = 0,
        stableKey = "$comicId|${chapter.url}",
        remoteId = chapter.url,
        language = runCatching { chapter.language }.getOrNull() ?: language,
        numberLabel = chapterNumberLabel(chapter),
    )

/** Urutkan chapter menaik: nomor dikenal didahulukan, sisanya urutan terbalik sumber. */
fun sortExtensionChapters(chapters: List<Chapter>): List<Chapter> {
    val numbered = chapters.filter { it.numberLabel?.toDoubleOrNull() != null }
    return if (numbered.size >= chapters.size / 2 && numbered.isNotEmpty()) {
        chapters.sortedWith(
            compareBy<Chapter> { it.numberLabel?.toDoubleOrNull() ?: Double.MAX_VALUE },
        )
    } else {
        // Sumber Mihon umumnya mengembalikan chapter terbaru dulu.
        chapters.reversed()
    }.mapIndexed { index, ch -> ch.copy(number = index + 1) }
}

fun pageToRef(page: Page, imageUrl: String?, headers: Map<String, String>): PageRef? {
    val url = imageUrl?.ifBlank { null } ?: page.imageUrl?.ifBlank { null } ?: return null
    return PageRef.Remote(url, headers)
}

// ---- Adaptor sumber ekstensi -> Source internal ----

class ExtensionSourceAdapter(
    val ext: ExtSource,
    val pkgName: String,
    val extensionName: String,
    val nsfw: Boolean,
) : Source {
    override val id: String = "ext:${ext.id}"
    override val name: String = ext.name
    override val language: String = runCatching { ext.language }.getOrDefault("")
        .ifBlank { @Suppress("DEPRECATION") runCatching { ext.lang }.getOrDefault("") }
    override val description: String =
        "Ekstensi $extensionName ($pkgName)" + if (nsfw) " · NSFW" else ""
    override val isExtension: Boolean = true
    override val supportsLatest: Boolean = runCatching { ext.supportsLatest }.getOrDefault(false)

    val isConfigurable: Boolean get() = ext is ConfigurableSource

    private val imageHeaders: Map<String, String> by lazy {
        val http = ext as? HttpSource
        val headers = http?.let {
            runCatching { it.headers.toMultimap().mapValues { e -> e.value.joinToString(", ") } }
                .getOrDefault(emptyMap())
        } ?: emptyMap()
        if (http != null && headers.keys.none { it.equals("Referer", ignoreCase = true) }) {
            headers + ("Referer" to runCatching { http.baseUrl + "/" }.getOrDefault(""))
        } else {
            headers
        }
    }

    private fun <T> call(block: suspend () -> T): T = try {
        runBlocking { block() }
    } catch (e: java.util.concurrent.CancellationException) {
        throw e
    } catch (e: Exception) {
        throw friendlySourceError(name, e)
    }

    private fun mapMangas(mangas: List<SManga>): List<Comic> = mangas.map {
        smangaToComic(id, ext.id, name, language, imageHeaders, it)
    }

    override fun popular(limit: Int): List<Comic> =
        mapMangas(call { ext.getPopularManga(1) }.mangas).take(limit.coerceAtLeast(1))

    override fun latest(limit: Int): List<Comic> =
        mapMangas(call { ext.getLatestUpdates(1) }.mangas).take(limit.coerceAtLeast(1))

    override fun search(query: String, limit: Int): List<Comic> =
        mapMangas(call { ext.getSearchManga(1, query, ext.getFilterList()) }.mangas)
            .take(limit.coerceAtLeast(1))

    // Filter: simpan pasangan UiFilter <-> Filter asli untuk diterapkan balik.
    @Volatile
    private var filterPairs: List<Pair<UiFilter, Filter<*>>> = emptyList()

    override fun filters(): List<UiFilter> {
        val pairs = mutableListOf<Pair<UiFilter, Filter<*>>>()
        fun add(filter: Filter<*>) {
            when (filter) {
                is Filter.Header -> pairs += UiFilter(filter.name, UiFilter.Kind.HEADER) to filter
                is Filter.Separator -> Unit
                is Filter.Text -> pairs += UiFilter(
                    filter.name, UiFilter.Kind.TEXT, text = filter.state,
                ) to filter
                is Filter.CheckBox -> pairs += UiFilter(
                    filter.name, UiFilter.Kind.CHECKBOX, checked = filter.state,
                ) to filter
                is Filter.Select<*> -> pairs += UiFilter(
                    filter.name, UiFilter.Kind.SELECT,
                    values = filter.values.map { it.toString() },
                    selectedIndex = filter.state,
                ) to filter
                is Filter.TriState -> pairs += UiFilter(
                    filter.name, UiFilter.Kind.TRI_STATE, triState = filter.state,
                ) to filter
                is Filter.Group<*> -> {
                    pairs += UiFilter(filter.name, UiFilter.Kind.HEADER) to filter
                    filter.state.filterIsInstance<Filter<*>>().forEach { add(it) }
                }
                is Filter.Sort -> pairs += UiFilter(
                    filter.name, UiFilter.Kind.SELECT,
                    values = filter.values.toList(),
                    selectedIndex = filter.state?.index ?: 0,
                ) to filter
            }
        }
        runCatching { ext.getFilterList() }.getOrDefault(FilterList()).forEach { add(it) }
        filterPairs = pairs
        return pairs.map { it.first }
    }

    override fun searchFiltered(
        query: String,
        filters: List<UiFilter>,
        limit: Int,
    ): List<Comic> {
        val filterList = runCatching { ext.getFilterList() }.getOrDefault(FilterList())
        // Terapkan state UI ke filter asli berdasarkan urutan tampil.
        val flat = mutableListOf<Filter<*>>()
        fun collect(filter: Filter<*>) {
            when (filter) {
                is Filter.Group<*> -> filter.state.filterIsInstance<Filter<*>>()
                    .forEach { collect(it) }
                is Filter.Header, is Filter.Separator -> Unit
                else -> flat += filter
            }
        }
        filterList.forEach { collect(it) }
        val uiFlat = filters.filter { it.kind != UiFilter.Kind.HEADER }
        flat.zip(uiFlat).forEach { (filter, ui) ->
            runCatching {
                when (filter) {
                    is Filter.Text -> filter.state = ui.text
                    is Filter.CheckBox -> filter.state = ui.checked
                    is Filter.Select<*> -> filter.state = ui.selectedIndex
                    is Filter.TriState -> filter.state = ui.triState
                    is Filter.Sort -> filter.state =
                        Filter.Sort.Selection(ui.selectedIndex, ascending = true)
                    else -> Unit
                }
            }
        }
        return mapMangas(call { ext.getSearchManga(1, query, filterList) }.mangas)
            .take(limit.coerceAtLeast(1))
    }

    override fun detail(comic: Comic): Comic {
        val manga = SManga.create().apply {
            url = comic.remoteId ?: throw NetworkException("Judul ekstensi tanpa URL sumber.")
            title = comic.title
            thumbnail_url = comic.coverUrl
        }
        val (updatedManga, updatedChapters) = call {
            val update = ext.getMangaUpdate(
                manga, emptyList(), fetchDetails = true, fetchChapters = true,
            )
            update.manga() to update.chapters()
        }
        val fresh = smangaToComic(id, ext.id, name, language, imageHeaders, updatedManga)
            .copy(id = comic.id)
        val chapters = sortExtensionChapters(
            updatedChapters.map { schapterToChapter(comic.id, language, it) },
        )
        return fresh.copy(
            // Pertahankan metadata lama bila detail sumber lebih miskin.
            author = fresh.author.takeIf { it != name } ?: comic.author,
            synopsis = fresh.synopsis.takeUnless {
                it.startsWith("Tidak ada sinopsis")
            } ?: comic.synopsis,
            coverUrl = fresh.coverUrl ?: comic.coverUrl,
            coverPage = fresh.coverPage ?: comic.coverPage,
            chapterCount = chapters.size,
            localChapters = chapters,
        )
    }

    override fun pages(chapter: Chapter): List<String> =
        pageRefs(chapter).filterIsInstance<PageRef.Remote>().map { it.url }

    override fun pageRefs(chapter: Chapter): List<PageRef> {
        val schapter = SChapter.create().apply {
            url = chapter.remoteId
                ?: throw NetworkException("Chapter ekstensi tanpa URL sumber.")
            name = chapter.title
        }
        val pages = call { ext.getPageList(schapter) }
        return pages.mapNotNull { page ->
            val imageUrl = page.imageUrl?.ifBlank { null } ?: run {
                val http = ext as? HttpSource
                if (http != null) {
                    runCatching { call { http.getImageUrl(page) } }.getOrNull()
                } else {
                    null
                }
            }
            pageToRef(page, imageUrl, imageHeaders)
        }
    }
}
