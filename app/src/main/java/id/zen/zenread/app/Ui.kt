package id.zen.zenread.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tab(val label: String, val icon: ImageVector) {
    Library("Perpustakaan", Icons.Filled.Home),
    Browse("Jelajah", Icons.Filled.Search),
    History("Riwayat", Icons.Filled.Refresh),
    More("Lainnya", Icons.Filled.Menu),
}

@Composable
fun ZenReadApp() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }

    var tab by remember { mutableStateOf(Tab.Library) }
    var favorites by remember { mutableStateOf(prefs.favorites) }
    var readChapters by remember { mutableStateOf(prefs.readChapters) }
    var history by remember { mutableStateOf(prefs.history) }
    var selectedComicId by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf<Chapter?>(null) }
    var globalReaderMode by remember { mutableStateOf(prefs.readerMode) }
    var appState by remember { mutableStateOf(prefs.appState) }
    var onlineComics by remember { mutableStateOf<List<Comic>>(emptyList()) }
    var downloads by remember { mutableStateOf<List<DownloadedChapter>>(emptyList()) }
    val downloadProgress = remember { mutableStateMapOf<String, String>() }
    var openingChapter by remember { mutableStateOf(false) }
    var detailLoading by remember { mutableStateOf(false) }
    var checkingUpdates by remember { mutableStateOf(false) }
    var browseSeedQuery by remember { mutableStateOf<String?>(null) }

    fun updateState(transform: (AppState) -> AppState) {
        appState = transform(appState)
        prefs.appState = appState
    }

    // Sumber lokal (folder/CBZ pilihan Master) + hasil pindainya.
    var sources by remember { mutableStateOf(prefs.localSources) }
    var localComics by remember { mutableStateOf<List<Comic>>(emptyList()) }
    var sourceErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var scanning by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val savedComics = appState.savedComics.map { it.toComic() }
    val allComics = (localComics + savedComics + onlineComics)
        .distinctBy { it.id }
    // Katalog Jelajah: hanya judul lokal + online/impor tersimpan,
    // bukan hasil pencarian online sesaat (itu tampil di panel sumber).
    val catalogComics = (localComics + savedComics).distinctBy { it.id }

    fun applyScan(source: LocalSource, result: ScanResult) {
        localComics = localComics.filterNot { comic ->
            comic.localChapters.any { it.key.contains(source.uri) } ||
                comic.id.contains(source.uri)
        } + result.comics
        sourceErrors = if (result.warning != null) {
            sourceErrors + (source.uri to result.warning)
        } else {
            sourceErrors - source.uri
        }
    }

    fun scanOne(source: LocalSource) {
        scanning = true
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { scanSource(context, source) }
            }
            scanning = false
            outcome.onSuccess { applyScan(source, it) }
                .onFailure { error ->
                    sourceErrors = sourceErrors + (source.uri to when (error) {
                        is SecurityException ->
                            "Izin akses dicabut atau file sudah dipindah. " +
                                "Hapus sumber ini lalu tambahkan lagi."
                        else -> "Gagal memindai: ${error.message ?: error.javaClass.simpleName}"
                    })
                }
        }
    }

    fun addSource(kind: SourceKind, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val name = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "Sumber lokal"
        val source = LocalSource(kind, uri.toString(), name)
        if (sources.any { it.uri == source.uri }) {
            notice = "\u201C$name\u201D sudah ada di daftar sumber; memindai ulang."
            scanOne(source)
            return
        }
        sources = sources + source
        prefs.localSources = sources
        notice = "Sumber \u201C$name\u201D ditambahkan, sedang dipindai…"
        scanOne(source)
    }

    fun removeSource(source: LocalSource) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(source.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        sources = sources.filterNot { it.uri == source.uri }
        prefs.localSources = sources
        localComics = localComics.filterNot { comic ->
            comic.id.contains(source.uri) ||
                comic.localChapters.any { it.key.contains(source.uri) }
        }
        sourceErrors = sourceErrors - source.uri
        notice = "Sumber \u201C${source.name}\u201D dihapus dari ZenRead. File aslinya tidak disentuh."
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) addSource(SourceKind.FOLDER, uri) }
    val archivePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> uris.forEach { addSource(SourceKind.ARCHIVE, it) } }

    LaunchedEffect(Unit) { sources.forEach { scanOne(it) } }
    // Muat sumber ekstensi terpasang sejak awal supaya judul favorit dari
    // ekstensi bisa dibuka tanpa mampir ke Jelajah dulu.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                val extensions = loadInstalledExtensions(context)
                SourceRegistry.registerExtensionSources(extensions.flatMap { it.sources })
            }
        }
    }

    fun toggleFavorite(comicId: String) {
        val adding = comicId !in favorites
        favorites = if (adding) favorites + comicId else favorites - comicId
        prefs.favorites = favorites
        if (adding) {
            allComics.firstOrNull { it.id == comicId }
                ?.takeIf {
                    it.kind == ComicKind.ONLINE || it.kind == ComicKind.IMPORTED
                }
                ?.let { comic ->
                    updateState { state ->
                        state.copy(
                            savedComics = (listOf(SavedComic.fromComic(comic)) +
                                state.savedComics.filterNot { it.id == comic.id }),
                        )
                    }
                }
        }
    }

    fun markRead(chapter: Chapter) {
        readChapters = readChapters + chapter.key
        prefs.readChapters = readChapters
        history = (listOf(chapter.key) + history.filter { it != chapter.key }).take(50)
        prefs.history = history
        prefs.setLastChapter(chapter.comicId, chapter.number)
        prefs.setLastChapterKey(chapter.comicId, chapter.key)
        // Sinkron progres AniList bila tertaut dan token diisi.
        val link = appState.anilistLinks[chapter.comicId]
        val token = prefs.anilistToken
        if (link != null && token.isNotBlank()) {
            val progress = chapter.numberLabel?.toDoubleOrNull()?.toInt()
                ?: chapter.number
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching { AniList.saveProgress(token, link.anilistId, progress) }
                }
            }
        }
    }

    fun refreshDownloads() {
        scope.launch {
            downloads = withContext(Dispatchers.IO) { listDownloads(context) }
        }
    }

    /** Simpan/segarkan metadata judul online/impor di perpustakaan. */
    fun saveComicMetadata(comic: Comic) {
        if (comic.kind != ComicKind.ONLINE && comic.kind != ComicKind.IMPORTED) return
        updateState { state ->
            state.copy(
                savedComics = (listOf(SavedComic.fromComic(comic)) +
                    state.savedComics.filterNot { it.id == comic.id }),
            )
        }
    }

    fun openChapter(comic: Comic, chapter: Chapter) {
        // Badge "Baru" hilang begitu judul dibuka.
        if (comic.id in appState.newChapterBadges) {
            updateState { it.copy(newChapterBadges = it.newChapterBadges - comic.id) }
        }
        when {
            chapter.pageRefs.isNotEmpty() -> reading = chapter
            else -> {
                openingChapter = true
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val downloaded = downloadedPages(context, comic.id, chapter.key)
                            if (downloaded != null) {
                                chapter.copy(pageRefs = downloaded, pages = downloaded.size)
                            } else {
                                val source = SourceRegistry.byId(comic.sourceId)
                                    ?: throw NetworkException(
                                        "Judul ini belum terhubung ke sumber bacaan.",
                                    )
                                val refs = source.pageRefs(chapter)
                                if (refs.isEmpty()) {
                                    throw NetworkException(
                                        "Sumber tidak memberi halaman untuk chapter ini.",
                                    )
                                }
                                chapter.copy(pageRefs = refs, pages = refs.size)
                            }
                        }
                    }
                    openingChapter = false
                    outcome.onSuccess { reading = it }
                        .onFailure {
                            notice = it.message ?: "Gagal membuka chapter."
                            tab = Tab.Browse
                        }
                }
            }
        }
    }

    fun downloadOne(comic: Comic, chapter: Chapter) {
        if (downloadProgress.containsKey(chapter.key)) return
        downloadProgress[chapter.key] = "Menyiapkan…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val source = SourceRegistry.byId(comic.sourceId)
                        ?: throw NetworkException("Chapter ini bukan dari sumber online.")
                    val refs = source.pageRefs(chapter)
                    downloadChapterRefs(context, comic, chapter, refs) { done, total ->
                        scope.launch {
                            downloadProgress[chapter.key] = "Mengunduh $done/$total"
                        }
                    }
                }
            }
            downloadProgress.remove(chapter.key)
            outcome.onSuccess {
                notice = "Terunduh: ${comic.title} — ${chapter.title} " +
                    "(${formatBytes(it.sizeBytes)})."
                refreshDownloads()
            }.onFailure {
                notice = "Unduhan gagal: ${it.message ?: "kesalahan jaringan"}"
            }
        }
    }

    fun runUpdateCheck(manual: Boolean) {
        if (checkingUpdates) return
        val targets = allComics.filter {
            it.kind == ComicKind.ONLINE && it.id in favorites
        }
        if (targets.isEmpty()) {
            if (manual) {
                notice = "Belum ada judul online favorit untuk dicek. " +
                    "Favoritkan judul dari MangaDex dulu."
            }
            return
        }
        checkingUpdates = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                checkForUpdates(appState, targets, System.currentTimeMillis())
            }
            checkingUpdates = false
            appState = result.state
            prefs.appState = appState
            if (result.updatedTitles.isNotEmpty()) {
                notifyNewChapters(context, result.updatedTitles)
                notice = "Chapter baru: " +
                    result.updatedTitles.joinToString(", ") { it.first.title }
            } else if (manual) {
                notice = if (result.errorCount > 0) {
                    "Cek selesai, ${result.errorCount} judul gagal dijangkau " +
                        "(periksa koneksi)."
                } else {
                    "Tidak ada chapter baru untuk ${result.checkedCount} judul favorit."
                }
            }
        }
    }


    val selectedComic = allComics.firstOrNull { it.id == selectedComicId }
    LaunchedEffect(selectedComicId) {
        val comic = selectedComic ?: return@LaunchedEffect
        if (comic.kind == ComicKind.ONLINE && chaptersOf(comic).isEmpty()) {
            detailLoading = true
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    SourceRegistry.byId(comic.sourceId)?.detail(comic)
                        ?: throw NetworkException("Sumber tidak dikenal.")
                }
            }
            detailLoading = false
            outcome.onSuccess { fresh ->
                onlineComics = (listOf(fresh) +
                    onlineComics.filterNot { it.id == fresh.id })
                if (fresh.id in favorites ||
                    appState.savedComics.any { it.id == fresh.id }
                ) {
                    saveComicMetadata(fresh)
                }
            }.onFailure {
                notice = it.message ?: "Gagal memuat detail judul online."
            }
        }
        refreshDownloads()
    }
    LaunchedEffect(Unit) {
        refreshDownloads()
        if (shouldAutoCheckUpdates(
                appState.notificationsEnabled,
                appState.lastUpdateCheck,
                System.currentTimeMillis(),
            )
        ) {
            runUpdateCheck(manual = false)
        }
    }
    val readingChapter = reading
    val readingComic = readingChapter?.let { ch -> allComics.firstOrNull { it.id == ch.comicId } }

    if (openingChapter) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Membuka chapter…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = ZenAmber, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Mengambil daftar halaman dari sumber.")
                }
            },
            confirmButton = {},
        )
    }
    if (notice != null && (tab != Tab.Browse || selectedComic != null) &&
        readingChapter == null
    ) {
        AlertDialog(
            onDismissRequest = { notice = null },
            title = { Text("ZenRead") },
            text = { Text(notice ?: "") },
            confirmButton = {
                TextButton(onClick = { notice = null }) { Text("OK") }
            },
        )
    }

    when {
        readingChapter != null && readingComic != null -> {
            BackHandler { reading = null }
            ReaderScreen(
                comic = readingComic,
                chapter = readingChapter,
                prefs = prefs,
                globalMode = globalReaderMode,
                onGlobalModeChange = {
                    globalReaderMode = it
                    prefs.readerMode = it
                },
                onBack = { reading = null },
                onOpenChapter = { openChapter(readingComic, it) },
                onMarkRead = { markRead(it) },
            )
        }
        selectedComic != null -> {
            BackHandler { selectedComicId = null }
            DetailScreen(
                comic = selectedComic,
                isFavorite = selectedComic.id in favorites,
                readChapters = readChapters,
                lastChapter = prefs.lastChapter(selectedComic.id),
                lastChapterKey = prefs.lastChapterKey(selectedComic.id),
                loading = detailLoading,
                categories = appState.categories,
                comicCategoryIds = appState.assignments[selectedComic.id] ?: emptySet(),
                onSetCategories = { ids ->
                    updateState { setComicCategories(it, selectedComic.id, ids) }
                },
                anilistLink = appState.anilistLinks[selectedComic.id],
                hasAnilistToken = prefs.anilistToken.isNotBlank(),
                onLinkAnilist = { entry ->
                    updateState { state ->
                        state.copy(
                            anilistLinks = state.anilistLinks + (selectedComic.id to
                                AniListLink(
                                    selectedComic.id, entry.id, entry.title,
                                    entry.score, entry.status,
                                )),
                        )
                    }
                },
                onUnlinkAnilist = {
                    updateState { state ->
                        state.copy(anilistLinks = state.anilistLinks - selectedComic.id)
                    }
                },
                downloadedKeys = downloads.filter { it.comicId == selectedComic.id }
                    .map { it.chapterKey }.toSet(),
                downloadProgress = downloadProgress,
                onDownloadChapter = { downloadOne(selectedComic, it) },
                onSearchOnlineTitle = { title ->
                    browseSeedQuery = title
                    selectedComicId = null
                    tab = Tab.Browse
                },
                onBack = { selectedComicId = null },
                onToggleFavorite = { toggleFavorite(selectedComic.id) },
                onOpenChapter = { openChapter(selectedComic, it) },
            )
        }
        else -> {
            Scaffold(
                bottomBar = {
                    NavigationBar(containerColor = ZenSurface) {
                        Tab.entries.forEach { item ->
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = { tab = item },
                                icon = { Icon(item.icon, contentDescription = item.label) },
                                label = { Text(item.label, fontSize = 11.sp) },
                            )
                        }
                    }
                },
            ) { padding ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(padding),
                ) {
                    when (tab) {
                        Tab.Library -> LibraryScreen(
                            comics = allComics,
                            favorites = favorites,
                            readChapters = readChapters,
                            categories = appState.categories,
                            assignments = appState.assignments,
                            newBadges = appState.newChapterBadges,
                            checkingUpdates = checkingUpdates,
                            onCheckUpdates = { runUpdateCheck(manual = true) },
                            onToggleFavorite = { toggleFavorite(it) },
                            onOpenComic = { selectedComicId = it },
                        )
                        Tab.Browse -> BrowseScreen(
                            comics = allComics,
                            catalogComics = catalogComics,
                            favorites = favorites,
                            sources = sources,
                            sourceErrors = sourceErrors,
                            scanning = scanning,
                            notice = notice,
                            onAddFolder = { folderPicker.launch(null) },
                            onAddArchive = {
                                archivePicker.launch(
                                    arrayOf(
                                        "application/zip",
                                        "application/x-cbz",
                                        "application/octet-stream",
                                    ),
                                )
                            },
                            onRescan = { scanOne(it) },
                            onRemoveSource = { removeSource(it) },
                            disabledSources = appState.disabledSources,
                            onToggleSource = { sourceId, enabled ->
                                updateState { state ->
                                    state.copy(
                                        disabledSources = if (enabled) {
                                            state.disabledSources - sourceId
                                        } else {
                                            state.disabledSources + sourceId
                                        },
                                    )
                                }
                            },
                            appState = appState,
                            onUpdateState = { updateState(it) },
                            seedQuery = browseSeedQuery,
                            onSeedConsumed = { browseSeedQuery = null },
                            onOnlineResults = { results ->
                                onlineComics = (results + onlineComics)
                                    .distinctBy { it.id }
                            },
                            onOpenComic = { selectedComicId = it },
                        )
                        Tab.History -> HistoryScreen(
                            comics = allComics,
                            history = history,
                            onOpenChapter = { chapter ->
                                val comic = allComics.firstOrNull { it.id == chapter.comicId }
                                selectedComicId = chapter.comicId
                                if (comic != null) openChapter(comic, chapter)
                            },
                            onOpenComic = { selectedComicId = it },
                        )
                        Tab.More -> MoreScreen(
                            favoriteCount = favorites.size,
                            readCount = readChapters.size,
                            localCount = localComics.size,
                            sourceCount = sources.size,
                            readerMode = globalReaderMode,
                            onReaderModeChange = {
                                globalReaderMode = it
                                prefs.readerMode = it
                            },
                            prefs = prefs,
                            appState = appState,
                            onUpdateState = { updateState(it) },
                            downloads = downloads,
                            onDeleteDownload = { download ->
                                scope.launch {
                                    withContext(Dispatchers.IO) { deleteDownload(download) }
                                    refreshDownloads()
                                }
                            },
                            checkingUpdates = checkingUpdates,
                            onCheckUpdates = { runUpdateCheck(manual = true) },
                            onDataRestored = {
                                favorites = prefs.favorites
                                readChapters = prefs.readChapters
                                history = prefs.history
                                sources = prefs.localSources
                                appState = prefs.appState
                                globalReaderMode = prefs.readerMode
                                sources.forEach { scanOne(it) }
                            },
                            onNotice = { notice = it },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScreenHeader(title: String, subtitle: String) {
    TopAppBar(
        title = {
            Column {
                Text(title, fontWeight = FontWeight.Bold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = ZenMuted,
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = ZenBackground),
    )
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(contentPadding),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
    )
}

internal sealed interface BitmapState {
    data object Loading : BitmapState
    data class Ready(val bitmap: Bitmap) : BitmapState
    data object Failed : BitmapState
}

/** Muat + decode gambar halaman/sampul di background, ter-sample ke [targetWidth]. */
@Composable
internal fun rememberPageBitmap(page: PageRef, targetWidth: Int): BitmapState {
    val context = LocalContext.current
    val state by produceState<BitmapState>(BitmapState.Loading, page, targetWidth) {
        value = BitmapState.Loading
        val bitmap = withContext(Dispatchers.IO) {
            runCatching { decodePage(context, page, targetWidth) }.getOrNull()
        }
        value = if (bitmap != null) BitmapState.Ready(bitmap) else BitmapState.Failed
    }
    return state
}

/**
 * Sampul komik: gambar sampul asli bila ada (thumbnail ter-sample),
 * atau sampul fallback generik berinisial yang digambar Compose untuk
 * judul tanpa sampul.
 */
@Composable
fun ComicCover(comic: Comic, modifier: Modifier = Modifier) {
    val coverPage = comic.coverPage
    if (coverPage != null) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(ZenSurfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            when (val state = rememberPageBitmap(coverPage, targetWidth = 360)) {
                is BitmapState.Ready -> Image(
                    bitmap = state.bitmap.asImageBitmap(),
                    contentDescription = "Sampul ${comic.title}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                BitmapState.Loading -> CircularProgressIndicator(
                    color = ZenAmber,
                    modifier = Modifier.size(22.dp),
                )
                BitmapState.Failed -> Text(
                    comic.initials,
                    color = ZenAmber,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
        return
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(comic.coverTop, comic.coverBottom))),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                color = comic.accent.copy(alpha = 0.28f),
                radius = size.minDimension * 0.42f,
                center = Offset(size.width * 0.82f, size.height * 0.16f),
            )
            drawCircle(
                color = comic.accent.copy(alpha = 0.16f),
                radius = size.minDimension * 0.30f,
                center = Offset(size.width * 0.10f, size.height * 0.88f),
            )
            // Garis halaman di bagian bawah sampul.
            drawRect(
                color = comic.accent,
                topLeft = Offset(size.width * 0.10f, size.height * 0.90f),
                size = Size(size.width * 0.55f, size.height * 0.018f),
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                comic.initials,
                color = comic.accent,
                fontSize = 30.sp,
                fontWeight = FontWeight.Black,
            )
            Column {
                Text(
                    comic.genre.uppercase(),
                    color = comic.accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                )
                Text(
                    comic.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    comic.author,
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ComicGridCard(
    comic: Comic,
    isFavorite: Boolean,
    readCount: Int,
    hasNewChapter: Boolean = false,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    Column(Modifier.clickable { onClick() }) {
        Box {
            ComicCover(
                comic,
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.68f),
            )
            Text(
                when (comic.kind) {
                    ComicKind.LOCAL -> "Lokal"
                    ComicKind.ONLINE -> "Online"
                    ComicKind.IMPORTED -> "Impor Mihon"
                } + if (hasNewChapter) " · Baru" else "",
                color = Color(0xFF2B1D02),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(ZenAmber)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
                Icon(
                    if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (isFavorite) "Hapus dari favorit" else "Tandai favorit",
                    tint = if (isFavorite) ZenAmber else Color.White,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            comic.title,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (comic.rating > 0.0) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = null,
                    tint = ZenAmber,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    "${comic.rating} · ${comic.chapterCount} chapter",
                    color = ZenMuted,
                    fontSize = 11.sp,
                )
            } else {
                Text(
                    "${comic.chapterCount} chapter · " + when (comic.kind) {
                        ComicKind.LOCAL -> "file lokal"
                        ComicKind.ONLINE -> "online"
                        ComicKind.IMPORTED -> "impor Mihon"
                    },
                    color = ZenMuted,
                    fontSize = 11.sp,
                )
            }
        }
        if (readCount > 0) {
            Text(
                "$readCount chapter terbaca",
                color = ZenAmber,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun LibraryScreen(
    comics: List<Comic>,
    favorites: Set<String>,
    readChapters: Set<String>,
    categories: List<Category>,
    assignments: Map<String, Set<String>>,
    newBadges: Set<String>,
    checkingUpdates: Boolean,
    onCheckUpdates: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenComic: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Semua") }

    val filtered = comics.filter { comic ->
        val matchesCategory = when {
            category == "Semua" -> true
            category == "Favorit" -> comic.id in favorites
            category == "Lokal" -> comic.kind == ComicKind.LOCAL
            category == "Online" -> comic.kind == ComicKind.ONLINE
            category == "Impor Mihon" -> comic.kind == ComicKind.IMPORTED
            category.startsWith("cat:") ->
                assignments[comic.id]?.contains(category.removePrefix("cat:")) == true
            else -> comic.genre == category
        }
        val matchesQuery = query.isBlank() ||
            comic.title.contains(query, ignoreCase = true) ||
            comic.author.contains(query, ignoreCase = true)
        matchesCategory && matchesQuery
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "ZenRead",
            "Perpustakaan · ${comics.count { it.kind == ComicKind.LOCAL }} lokal, " +
                "${comics.count { it.kind == ComicKind.ONLINE }} online, " +
                "${comics.count { it.kind == ComicKind.IMPORTED }} impor",
        )
        SearchField(query, { query = it }, "Cari judul atau penulis…")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(libraryFilters) { genre ->
                FilterChip(
                    selected = category == genre,
                    onClick = { category = genre },
                    label = { Text(genre) },
                )
            }
            items(categories, key = { it.id }) { cat ->
                FilterChip(
                    selected = category == "cat:${cat.id}",
                    onClick = { category = "cat:${cat.id}" },
                    label = { Text(cat.name) },
                )
            }
            item {
                OutlinedButton(onClick = onCheckUpdates, enabled = !checkingUpdates) {
                    if (checkingUpdates) {
                        CircularProgressIndicator(
                            color = ZenAmber,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Cek chapter baru")
                }
            }
        }
        if (filtered.isEmpty()) {
            EmptyState(
                "Tidak ada judul yang cocok.\n" +
                    "Tambah folder/CBZ dari tab Jelajah, atau coba kategori lain.",
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filtered, key = { it.id }) { comic ->
                    ComicGridCard(
                        comic = comic,
                        isFavorite = comic.id in favorites,
                        readCount = readChapters.count {
                            it.startsWith(comic.id + ":") || it.startsWith(comic.id + "|")
                        },
                        hasNewChapter = comic.id in newBadges,
                        onToggleFavorite = { onToggleFavorite(comic.id) },
                        onClick = { onOpenComic(comic.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseScreen(
    comics: List<Comic>,
    catalogComics: List<Comic>,
    favorites: Set<String>,
    sources: List<LocalSource>,
    sourceErrors: Map<String, String>,
    scanning: Boolean,
    notice: String?,
    onAddFolder: () -> Unit,
    onAddArchive: () -> Unit,
    onRescan: (LocalSource) -> Unit,
    onRemoveSource: (LocalSource) -> Unit,
    disabledSources: Set<String>,
    onToggleSource: (String, Boolean) -> Unit,
    appState: AppState,
    onUpdateState: ((AppState) -> AppState) -> Unit,
    seedQuery: String?,
    onSeedConsumed: () -> Unit,
    onOnlineResults: (List<Comic>) -> Unit,
    onOpenComic: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var onlineQuery by remember { mutableStateOf("") }
    var onlineResults by remember { mutableStateOf<List<Comic>>(emptyList()) }
    var onlineLoading by remember { mutableStateOf(false) }
    var onlineError by remember { mutableStateOf<String?>(null) }
    var onlineErrorDetail by remember { mutableStateOf<String?>(null) }
    var onlineMode by remember { mutableStateOf("") }
    var browseTab by remember { mutableStateOf("sumber") }
    var pendingUpdateCount by remember { mutableStateOf(0) }
    var sourcesList by remember { mutableStateOf(SourceRegistry.all) }
    var selectedSourceId by remember { mutableStateOf<String?>(null) }
    // Panel sumber terpilih terbuka hanya setelah sumber dipilih; daftar
    // sumber + sumber lokal + katalog tampil saat panel tertutup.
    var sourcePanelOpen by remember { mutableStateOf(false) }
    var filterState by remember { mutableStateOf<List<UiFilter>>(emptyList()) }
    var showFilters by remember { mutableStateOf(false) }
    val browseScope = rememberCoroutineScope()

    val panelSource = sourcesList.firstOrNull { it.id == selectedSourceId }
    val selectedSource = panelSource?.takeIf { it.id !in disabledSources }
        ?: sourcesList.firstOrNull { it.id !in disabledSources }

    fun runOnline(mode: String, text: String, explicitSource: Source? = null) {
        if (explicitSource == null && sourcePanelOpen && panelSource != null &&
            panelSource.id in disabledSources
        ) {
            onlineError = "Sumber ini nonaktif. Aktifkan saklarnya dulu untuk menjelajah."
            return
        }
        val source = explicitSource ?: selectedSource
        if (source == null) {
            onlineError = "Semua sumber online nonaktif. Aktifkan satu sumber dulu."
            onlineErrorDetail = null
            return
        }
        onlineLoading = true
        onlineError = null
        onlineErrorDetail = null
        onlineMode = mode
        browseScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    when (mode) {
                        "populer" -> source.popular()
                        "terbaru" -> source.latest()
                        else -> if (filterState.isNotEmpty()) {
                            source.searchFiltered(text, filterState)
                        } else {
                            source.search(text)
                        }
                    }
                }
            }
            onlineLoading = false
            outcome.onSuccess { results ->
                onlineResults = results
                onOnlineResults(results)
                if (results.isEmpty()) {
                    onlineError = "Tidak ada hasil untuk pencarian itu."
                    onlineErrorDetail = null
                }
            }.onFailure {
                onlineError = it.message ?: "Gagal terhubung ke sumber online."
                onlineErrorDetail = (it as? NetworkException)?.detail
            }
        }
    }

    fun loadFilters(source: Source) {
        browseScope.launch {
            filterState = withContext(Dispatchers.IO) {
                runCatching { source.filters() }.getOrDefault(emptyList())
            }
        }
    }

    fun openSource(source: Source, mode: String) {
        if (source.id in disabledSources) onToggleSource(source.id, true)
        selectedSourceId = source.id
        sourcePanelOpen = true
        filterState = emptyList()
        showFilters = false
        onUpdateState { state ->
            state.copy(
                recentSources = recordRecentSource(state.recentSources, source.id),
            )
        }
        loadFilters(source)
        runOnline(mode, "", source)
    }

    LaunchedEffect(seedQuery) {
        if (seedQuery != null) {
            onlineQuery = seedQuery
            onSeedConsumed()
            val source = selectedSource
            if (source != null) {
                selectedSourceId = source.id
                sourcePanelOpen = true
                loadFilters(source)
                runOnline("cari", seedQuery, source)
            } else {
                runOnline("cari", seedQuery)
            }
        }
    }
    BackHandler(enabled = sourcePanelOpen && browseTab == "sumber") {
        sourcePanelOpen = false
    }
    // Pencarian lokal hanya menyaring katalog lokal/tersimpan di bawah.
    val catalogFiltered = catalogComics.filter {
        query.isBlank() ||
            it.title.contains(query, ignoreCase = true) ||
            it.genre.contains(query, ignoreCase = true) ||
            it.author.contains(query, ignoreCase = true)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Jelajah",
            if (sourcePanelOpen && panelSource != null && browseTab == "sumber") {
                panelSource.name
            } else {
                "Sumber online, lokal, dan katalog"
            },
        )
        TabRow(selectedTabIndex = if (browseTab == "sumber") 0 else 1) {
            Tab(
                selected = browseTab == "sumber",
                onClick = { browseTab = "sumber" },
                text = { Text("Sumber") },
            )
            Tab(
                selected = browseTab == "ekstensi",
                onClick = { browseTab = "ekstensi" },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ekstensi")
                        if (pendingUpdateCount > 0) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(ZenAmber)
                                    .padding(horizontal = 7.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    pendingUpdateCount.toString(),
                                    color = Color(0xFF1A1206),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                },
            )
        }
        if (browseTab == "ekstensi") {
            ExtensionScreen(
                appState = appState,
                onUpdateState = onUpdateState,
                disabledSources = disabledSources,
                onToggleSource = onToggleSource,
                onSourcesChanged = { sourcesList = SourceRegistry.all },
                onPendingUpdatesChanged = { pendingUpdateCount = it },
                onSelectSource = { sourceId ->
                    browseTab = "sumber"
                    selectedSourceId = sourceId
                    sourcePanelOpen = true
                    onUpdateState { state ->
                        state.copy(
                            recentSources = recordRecentSource(
                                state.recentSources, sourceId,
                            ),
                        )
                    }
                    filterState = emptyList()
                    val source = SourceRegistry.byId(sourceId)
                    if (source != null) {
                        loadFilters(source)
                        runOnline("populer", "", source)
                    }
                },
                onNotice = { message ->
                    onlineError = message
                    onlineErrorDetail = null
                },
            )
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (sourcePanelOpen && panelSource != null) {
                // Panel sumber terpilih yang ringkas: nama sumber + tombol
                // kembali di atas pencarian dan daftar hasil. Daftar sumber
                // berkelompok tidak ikut tampil selama panel terbuka.
                val source = panelSource
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { sourcePanelOpen = false }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali ke daftar sumber",
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                source.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                shortLanguageLabel(source.language) +
                                    " · " + source.description,
                                color = ZenMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = source.id !in disabledSources,
                            onCheckedChange = { onToggleSource(source.id, it) },
                        )
                    }
                }
                if (source.id in disabledSources) {
                    item {
                        Text(
                            "Sumber ini nonaktif. Aktifkan saklar di atas " +
                                "untuk mencari dan menjelajah.",
                            color = ZenMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        value = onlineQuery,
                        onValueChange = { onlineQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Cari judul di ${source.name}…") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { runOnline("cari", onlineQuery) },
                            enabled = !onlineLoading &&
                                source.id !in disabledSources,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(
                                horizontal = 8.dp,
                                vertical = 8.dp,
                            ),
                        ) { Text("Cari", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            onClick = { runOnline("populer", "") },
                            enabled = !onlineLoading &&
                                source.id !in disabledSources,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(
                                horizontal = 8.dp,
                                vertical = 8.dp,
                            ),
                        ) { Text("Populer", maxLines = 1, softWrap = false) }
                        if (source.supportsLatest) {
                            OutlinedButton(
                                onClick = { runOnline("terbaru", "") },
                                enabled = !onlineLoading &&
                                    source.id !in disabledSources,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(
                                    horizontal = 8.dp,
                                    vertical = 8.dp,
                                ),
                            ) { Text("Terbaru", maxLines = 1, softWrap = false) }
                        }
                    }
                }
                if (filterState.isNotEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth()) {
                            TextButton(onClick = { showFilters = !showFilters }) {
                                Text(if (showFilters) "Sembunyikan filter" else "Filter pencarian")
                            }
                            if (showFilters) {
                                filterState.forEachIndexed { index, filter ->
                                    when (filter.kind) {
                                        UiFilter.Kind.HEADER -> Text(
                                            filter.name,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(top = 8.dp),
                                        )
                                        UiFilter.Kind.TEXT -> OutlinedTextField(
                                            value = filter.text,
                                            onValueChange = { value ->
                                                filterState = filterState.mapIndexed { i, f ->
                                                    if (i == index) f.copy(text = value) else f
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            placeholder = { Text(filter.name) },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        UiFilter.Kind.CHECKBOX -> Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(filter.name, Modifier.weight(1f), fontSize = 13.sp)
                                            Switch(
                                                checked = filter.checked,
                                                onCheckedChange = { value ->
                                                    filterState = filterState.mapIndexed { i, f ->
                                                        if (i == index) {
                                                            f.copy(checked = value)
                                                        } else {
                                                            f
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                        UiFilter.Kind.SELECT -> Column {
                                            Text(filter.name, fontSize = 13.sp, color = ZenMuted)
                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                items(filter.values) { value ->
                                                    val valueIndex = filter.values.indexOf(value)
                                                    FilterChip(
                                                        selected = filter.selectedIndex == valueIndex,
                                                        onClick = {
                                                            filterState = filterState
                                                                .mapIndexed { i, f ->
                                                                    if (i == index) {
                                                                        f.copy(
                                                                            selectedIndex = valueIndex,
                                                                        )
                                                                    } else {
                                                                        f
                                                                    }
                                                                }
                                                        },
                                                        label = { Text(value, fontSize = 12.sp) },
                                                    )
                                                }
                                            }
                                        }
                                        UiFilter.Kind.TRI_STATE -> Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(filter.name, Modifier.weight(1f), fontSize = 13.sp)
                                            listOf("Abaikan", "Ya", "Tidak")
                                                .forEachIndexed { stateIndex, label ->
                                                    FilterChip(
                                                        selected = filter.triState == stateIndex,
                                                        onClick = {
                                                            filterState = filterState
                                                                .mapIndexed { i, f ->
                                                                    if (i == index) {
                                                                        f.copy(triState = stateIndex)
                                                                    } else {
                                                                        f
                                                                    }
                                                                }
                                                        },
                                                        label = { Text(label, fontSize = 11.sp) },
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (onlineLoading) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = ZenAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Menghubungi ${source.name}…",
                                color = ZenMuted,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
                if (onlineError != null) {
                    item {
                        Column {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                onlineError ?: "",
                                color = Color(0xFFFF9D8A),
                                fontSize = 13.sp,
                            )
                            if (!onlineErrorDetail.isNullOrBlank()) {
                                Text(
                                    onlineErrorDetail ?: "",
                                    color = ZenMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            TextButton(
                                onClick = { runOnline(onlineMode, onlineQuery) },
                            ) { Text("Coba lagi") }
                        }
                    }
                }
                if (onlineResults.isNotEmpty()) {
                    item {
                        Text(
                            "Hasil online (${onlineResults.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                    }
                    items(onlineResults, key = { it.id }) { comic ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenComic(comic.id) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ComicCover(
                                comic,
                                Modifier
                                    .width(54.dp)
                                    .aspectRatio(0.68f),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    comic.title,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${comic.author} · ${comic.genre}",
                                    color = ZenMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "Online" +
                                        (comic.status?.let { " · $it" } ?: "") +
                                        if (comic.id in favorites) " · favorit" else "",
                                    color = ZenMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            Icon(
                                Icons.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = ZenMuted,
                            )
                        }
                    }
                } else if (!onlineLoading && onlineError == null) {
                    item {
                        EmptyState(
                            "Belum ada hasil. Ketuk Populer/Terbaru, atau " +
                                "cari judul di sumber ini.",
                        )
                    }
                }
            } else {
                // Daftar sumber berkelompok seperti Mihon: Disematkan,
                // Terakhir digunakan, Semua, Indonesia, bahasa lain, Lainnya.
                val sourceGroups = groupBrowseSources(
                    sourcesList, appState.pinnedSources, appState.recentSources,
                )
                sourceGroups.forEach { (groupLabel, groupSources) ->
                    item(key = "source-header-$groupLabel") {
                        Text(
                            groupLabel,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ZenAmber,
                        )
                    }
                    items(
                        groupSources,
                        key = { "source-$groupLabel-" + it.id },
                    ) { source ->
                        val pinned = source.id in appState.pinnedSources
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { openSource(source, "populer") }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val adapter = source as? ExtensionSourceAdapter
                            if (adapter != null) {
                                InstalledPackageIcon(adapter.pkgName, source.name)
                            } else {
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ZenSurface),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        source.name.take(1).uppercase(),
                                        color = ZenMuted,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    source.name,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    shortLanguageLabel(source.language) +
                                        if (source.id in disabledSources) {
                                            " · nonaktif"
                                        } else {
                                            ""
                                        },
                                    color = ZenMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            TextButton(
                                onClick = {
                                    openSource(
                                        source,
                                        if (source.supportsLatest) {
                                            "terbaru"
                                        } else {
                                            "populer"
                                        },
                                    )
                                },
                                contentPadding = PaddingValues(
                                    horizontal = 8.dp,
                                    vertical = 8.dp,
                                ),
                            ) { Text("Terbaru", maxLines = 1, softWrap = false) }
                            IconButton(
                                onClick = {
                                    onUpdateState { state ->
                                        state.copy(
                                            pinnedSources = togglePinnedSource(
                                                state.pinnedSources, source.id,
                                            ),
                                        )
                                    }
                                },
                            ) {
                                PinIcon(
                                    pinned = pinned,
                                    contentDescription = if (pinned) {
                                        "Lepas sematan ${source.name}"
                                    } else {
                                        "Sematkan ${source.name}"
                                    },
                                )
                            }
                        }
                    }
                }
                item {
                    Text("Sumber lokal", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = ZenSurface),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                "Baca komik dari penyimpanan perangkat",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Tambahkan folder perpustakaan atau file CBZ/ZIP. " +
                                    "ZenRead hanya membaca file yang Master pilih " +
                                    "(izin persisten per folder/file), tanpa izin " +
                                    "penyimpanan luas.",
                                color = ZenMuted,
                                fontSize = 13.sp,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = onAddFolder, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Tambah folder", maxLines = 1, softWrap = false)
                                }
                                OutlinedButton(
                                    onClick = onAddArchive,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Tambah CBZ", maxLines = 1, softWrap = false)
                                }
                            }
                            if (scanning) {
                                Spacer(Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        color = ZenAmber,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Memindai file lokal…", color = ZenMuted, fontSize = 13.sp)
                                }
                            }
                            if (notice != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(notice, color = ZenAmber, fontSize = 13.sp)
                            }
                        }
                    }
                }
                if (sources.isEmpty()) {
                    item {
                        Text(
                            "Belum ada sumber lokal. Tambahkan folder/CBZ di " +
                                "atas, atau buka sumber online/ekstensi dari " +
                                "daftar sumber untuk mulai membaca.",
                            color = ZenMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
                items(sources, key = { it.uri }) { source ->
                    val error = sourceErrors[source.uri]
                    val titleCount = comics.count { comic ->
                        comic.id.contains(source.uri) ||
                            comic.localChapters.any { it.key.contains(source.uri) }
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = ZenSurface),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        source.name,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        (if (source.kind == SourceKind.FOLDER) {
                                            "Folder"
                                        } else {
                                            "File CBZ/ZIP"
                                        }) + " · $titleCount judul",
                                        color = ZenMuted,
                                        fontSize = 12.sp,
                                    )
                                }
                                IconButton(onClick = { onRescan(source) }) {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = "Pindai ulang ${source.name}",
                                        tint = ZenAmber,
                                    )
                                }
                                IconButton(onClick = { onRemoveSource(source) }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Hapus sumber ${source.name}",
                                        tint = ZenMuted,
                                    )
                                }
                            }
                            if (error != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(error, color = Color(0xFFFF9D8A), fontSize = 13.sp)
                            }
                        }
                    }
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = ZenSurface.copy(alpha = 0.55f),
                        ),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Struktur folder yang dikenali", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Folder yang dipilih berisi satu folder per judul. " +
                                    "Di dalam folder judul: subfolder = chapter, " +
                                    "file .cbz/.zip = chapter, dan gambar langsung " +
                                    "(jpg/png/webp/gif) digabung jadi satu chapter. " +
                                    "Urutan chapter dan halaman otomatis natural " +
                                    "(2 sebelum 10). Contoh:\n\n" +
                                    "Komik/\n" +
                                    "  Judul Komik A/\n" +
                                    "    Chapter 1/  001.jpg, 002.jpg…\n" +
                                    "    Chapter 2.cbz\n" +
                                    "  Judul Komik B/\n" +
                                    "    001.jpg, 002.jpg…",
                                color = ZenMuted,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
                item {
                    Text(
                        "Katalog lokal & tersimpan (${catalogFiltered.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                }
                item {
                    SearchField(
                        query,
                        { query = it },
                        "Cari judul lokal…",
                        contentPadding = PaddingValues(vertical = 4.dp),
                    )
                }
                if (catalogFiltered.isEmpty()) {
                    item {
                        EmptyState(
                            if (query.isBlank()) {
                                "Belum ada judul lokal atau tersimpan. " +
                                    "Tambahkan sumber lokal di atas, atau " +
                                    "buka sumber online untuk mencari judul."
                            } else {
                                "Tidak ada judul lokal/tersimpan yang " +
                                    "cocok dengan pencarian itu."
                            },
                        )
                    }
                }
                items(catalogFiltered, key = { it.id }) { comic ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenComic(comic.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ComicCover(
                            comic,
                            Modifier
                                .width(54.dp)
                                .aspectRatio(0.68f),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(comic.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${comic.author} · ${comic.genre} · " +
                                    when (comic.kind) {
                                    ComicKind.LOCAL -> "Lokal"
                                    ComicKind.ONLINE -> "Online"
                                    ComicKind.IMPORTED -> "Impor Mihon"
                                },
                                color = ZenMuted,
                                fontSize = 12.sp,
                            )
                            Text(
                                (if (comic.rating > 0.0) "★ ${comic.rating} · " else "") +
                                    "${comic.chapterCount} chapter" +
                                    if (comic.id in favorites) " · favorit" else "",
                                color = ZenMuted,
                                fontSize = 12.sp,
                            )
                        }
                        Icon(
                            Icons.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = ZenMuted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(message: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(message, color = ZenMuted)
    }
}

@Composable
private fun HistoryScreen(
    comics: List<Comic>,
    history: List<String>,
    onOpenChapter: (Chapter) -> Unit,
    onOpenComic: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Riwayat", "Terakhir dibaca")
        if (history.isEmpty()) {
            EmptyState("Belum ada riwayat.\nBuka satu chapter dan riwayatnya muncul di sini.")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(history, key = { it }) { key ->
                    val comic = comics.firstOrNull { candidate ->
                        chaptersOf(candidate).any { it.key == key }
                    }
                    if (comic != null) {
                        val chapter = chaptersOf(comic).firstOrNull { it.key == key }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { if (chapter != null) onOpenChapter(chapter) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ComicCover(
                                comic,
                                Modifier
                                    .width(54.dp)
                                    .aspectRatio(0.68f),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(comic.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    chapter?.title ?: "",
                                    color = ZenMuted,
                                    fontSize = 12.sp,
                                )
                                Text(
                                    "Ketuk untuk lanjut membaca",
                                    color = ZenAmber,
                                    fontSize = 12.sp,
                                )
                            }
                            IconButton(onClick = { onOpenComic(comic.id) }) {
                                Icon(
                                    Icons.Filled.KeyboardArrowRight,
                                    contentDescription = "Lihat detail ${comic.title}",
                                    tint = ZenMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailScreen(
    comic: Comic,
    isFavorite: Boolean,
    readChapters: Set<String>,
    lastChapter: Int,
    lastChapterKey: String?,
    loading: Boolean,
    categories: List<Category>,
    comicCategoryIds: Set<String>,
    onSetCategories: (Set<String>) -> Unit,
    anilistLink: AniListLink?,
    hasAnilistToken: Boolean,
    onLinkAnilist: (AniListEntry) -> Unit,
    onUnlinkAnilist: () -> Unit,
    downloadedKeys: Set<String>,
    downloadProgress: Map<String, String>,
    onDownloadChapter: (Chapter) -> Unit,
    onSearchOnlineTitle: (String) -> Unit,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenChapter: (Chapter) -> Unit,
) {
    val chapters = remember(comic.id, comic.localChapters) { chaptersOf(comic) }
    var categoryDialog by remember { mutableStateOf(false) }
    var anilistDialog by remember { mutableStateOf(false) }
    val continueChapter = chapters.firstOrNull { it.key == lastChapterKey }
        ?: chapters.firstOrNull { it.number == lastChapter }
        ?: chapters.firstOrNull { it.key !in readChapters }
        ?: chapters.firstOrNull()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(comic.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ZenBackground),
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Row {
                    ComicCover(
                        comic,
                        Modifier
                            .width(118.dp)
                            .aspectRatio(0.68f),
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            comic.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                            lineHeight = 26.sp,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(comic.author, color = ZenMuted)
                        Text(
                            "${comic.genre} · ${comic.chapterCount} chapter · " +
                                when (comic.kind) {
                                ComicKind.LOCAL -> "Lokal"
                                ComicKind.ONLINE -> "Online"
                                ComicKind.IMPORTED -> "Impor Mihon"
                            },
                            color = ZenMuted,
                        )
                        if (comic.rating > 0.0) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = ZenAmber,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("${comic.rating}", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onToggleFavorite) {
                            Icon(
                                if (isFavorite) {
                                    Icons.Filled.Favorite
                                } else {
                                    Icons.Filled.FavoriteBorder
                                },
                                contentDescription = null,
                                tint = ZenAmber,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (isFavorite) "Di favorit" else "Tambah favorit")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { categoryDialog = true }) {
                            Text(
                                if (comicCategoryIds.isEmpty()) {
                                    "Atur kategori"
                                } else {
                                    "Kategori: " + categories
                                        .filter { it.id in comicCategoryIds }
                                        .joinToString(", ") { it.name }
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            item {
                AniListCard(
                    link = anilistLink,
                    hasToken = hasAnilistToken,
                    onSearch = { anilistDialog = true },
                    onUnlink = onUnlinkAnilist,
                )
            }
            if (comic.kind == ComicKind.IMPORTED) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ZenSurface),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Judul impor Mihon", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Entri ini baru metadata dari backup Mihon dan " +
                                    "belum terhubung ke sumber bacaan. Cari judul " +
                                    "yang sama di MangaDex, lalu favoritkan hasil " +
                                    "onlinenya untuk mulai membaca di ZenRead.",
                                color = ZenMuted,
                                fontSize = 13.sp,
                            )
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { onSearchOnlineTitle(comic.title) }) {
                                Text("Cari judul ini di MangaDex")
                            }
                        }
                    }
                }
            }
            if (loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = ZenAmber,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Memuat daftar chapter dari MangaDex…", color = ZenMuted)
                    }
                }
            }
            item {
                Text(comic.synopsis, color = ZenOnBackground.copy(alpha = 0.9f))
            }
            if (continueChapter != null) {
            item {
                Button(
                    onClick = { onOpenChapter(continueChapter) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (lastChapterKey != null || lastChapter > 0) {
                            "Lanjut: ${continueChapter.title}"
                        } else {
                            "Mulai: ${continueChapter.title}"
                        },
                    )
                }
            }
            }
            if (comic.kind == ComicKind.ONLINE && chapters.isNotEmpty()) {
                item {
                    val unread = chapters.filter {
                        it.key !in readChapters && it.key !in downloadedKeys
                    }.take(5)
                    OutlinedButton(
                        onClick = { unread.forEach(onDownloadChapter) },
                        enabled = unread.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (unread.isEmpty()) {
                                "Semua chapter terbaca/terunduh"
                            } else {
                                "Unduh ${unread.size} chapter belum terbaca"
                            },
                        )
                    }
                }
            }
            item {
                Text(
                    "Daftar chapter",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                )
            }
            items(chapters.reversed(), key = { it.key }) { chapter ->
                val isRead = chapter.key in readChapters
                val isLast = chapter.key == lastChapterKey ||
                    (lastChapterKey == null && chapter.number == lastChapter)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isLast) ZenSurfaceVariant else ZenSurface.copy(alpha = 0.6f),
                        )
                        .clickable { onOpenChapter(chapter) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            chapter.title,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isRead) ZenMuted else ZenOnBackground,
                        )
                        Text(
                            if (chapter.pageCount > 0) {
                                    "${chapter.pageCount} halaman"
                                } else {
                                    "halaman dari sumber"
                                } +
                                if (chapter.key in downloadedKeys) " · Terunduh" else "",
                            color = if (chapter.key in downloadedKeys) {
                                ZenAmber
                            } else {
                                ZenMuted
                            },
                            fontSize = 12.sp,
                        )
                        downloadProgress[chapter.key]?.let { progress ->
                            Text(progress, color = ZenAmber, fontSize = 11.sp)
                        }
                        if (isLast) {
                            Text(
                                "Terakhir dibaca",
                                color = ZenAmber,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    if (comic.kind == ComicKind.ONLINE &&
                        chapter.key !in downloadedKeys
                    ) {
                        TextButton(
                            onClick = { onDownloadChapter(chapter) },
                            enabled = !downloadProgress.containsKey(chapter.key),
                        ) { Text("Unduh") }
                    }
                    if (isRead) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = "Sudah dibaca",
                            tint = ZenAmber,
                        )
                    }
                }
            }
        }
    }
    if (categoryDialog) {
        CategoryAssignDialog(
            categories = categories,
            selected = comicCategoryIds,
            onDismiss = { categoryDialog = false },
            onConfirm = { ids ->
                onSetCategories(ids)
                categoryDialog = false
            },
        )
    }
    if (anilistDialog) {
        AniListSearchDialog(
            initialQuery = comic.title,
            onDismiss = { anilistDialog = false },
            onPick = { entry ->
                onLinkAnilist(entry)
                anilistDialog = false
            },
        )
    }
}

/** Pesan halaman tidak tersedia (sumber tidak memberi gambar posisi ini). */
@Composable
internal fun UnavailablePage(
    page: Int,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp)
        .aspectRatio(0.68f),
    onTap: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ZenSurface)
            .then(
                if (onTap != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) { onTap() }
                } else {
                    Modifier
                },
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Halaman $page tidak tersedia",
                color = ZenOnBackground,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Sumber tidak memberi gambar untuk halaman ini. " +
                    "Coba chapter lain, atau pindai ulang sumbernya " +
                    "dari tab Jelajah.",
                color = ZenMuted,
                fontSize = 13.sp,
            )
        }
    }
}

/** Satu halaman gambar asli dari folder/CBZ lokal, decode ter-sample ~1080px. */
@Composable
internal fun RealReaderPage(
    pageRef: PageRef,
    page: Int,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 4.dp),
    onTap: (() -> Unit)? = null,
    horizontal: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF0E222B))
            .then(
                if (onTap != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) { onTap() }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (val state = rememberPageBitmap(pageRef, targetWidth = 1080)) {
            is BitmapState.Ready -> {
                val bitmap = state.bitmap
                if (horizontal) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Halaman $page",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Halaman $page",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(
                                bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f),
                            ),
                    )
                }
            }
            BitmapState.Loading -> Column(
                if (horizontal) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(0.68f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = ZenAmber)
                Spacer(Modifier.height(10.dp))
                Text("Memuat halaman $page…", color = ZenMuted, fontSize = 13.sp)
            }
            BitmapState.Failed -> Column(
                (if (horizontal) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(0.68f))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "Halaman $page gagal dimuat",
                    color = Color(0xFFFF9D8A),
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "File mungkin rusak, formatnya tidak didukung, atau izin " +
                        "aksesnya sudah dicabut. Halaman lain tetap bisa dibaca.",
                    color = ZenMuted,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

/** Ikon pin (sematkan sumber) — tidak ada di material-icons-core. */
@Composable
private fun PinIcon(pinned: Boolean, contentDescription: String) {
    val color = if (pinned) ZenAmber else ZenMuted
    Canvas(Modifier.size(22.dp)) {
        val stroke = size.minDimension * 0.09f
        // Kepala pin.
        drawCircle(
            color = color,
            radius = size.minDimension * 0.20f,
            center = Offset(size.width * 0.5f, size.height * 0.30f),
            style = if (pinned) {
                androidx.compose.ui.graphics.drawscope.Fill
            } else {
                androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
            },
        )
        // Jarum pin.
        drawLine(
            color = color,
            start = Offset(size.width * 0.5f, size.height * 0.48f),
            end = Offset(size.width * 0.5f, size.height * 0.90f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
    }
    @Suppress("UNUSED_EXPRESSION")
    contentDescription
}
