package id.zen.zenread.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tab Ekstensi di Jelajah (v1.1.1, pola video Mihon Master): SATU
 * daftar bergulir berkelompok — Pembaruan tertunda, Terpasang, lalu
 * ekstensi tersedia per bahasa (Indonesia paling atas). Kelola repo
 * dari menu titik tiga ("Tempat ekstensi"). Repo bawaan Keiyoushi
 * dimuat otomatis.
 */

// ---- Logika pengelompokan (murni, teruji unit test) ----

/** Satu ekstensi tersedia beserta repo asalnya. */
data class AvailableExtension(
    val extension: RepoExtension,
    val repo: ExtensionRepo,
    val repoName: String,
    val fingerprint: String,
)

/**
 * Bahasa utama ekstensi untuk pengelompokan: Indonesia menang atas
 * all/Inggris, lalu all, lalu Inggris, lalu bahasa pertama lainnya.
 */
fun primaryExtensionLanguage(languages: Set<String>): String = when {
    "id" in languages -> "id"
    "all" in languages -> "all"
    "en" in languages -> "en"
    else -> languages.sorted().firstOrNull() ?: "lainnya"
}

/** Urutan kelompok: id, all, en, lalu bahasa lain menurut kode. */
fun extensionLanguageRank(language: String): Int = when (language) {
    "id" -> 0
    "all" -> 1
    "en" -> 2
    else -> 3
}

fun extensionLanguageLabel(language: String): String = when (language) {
    "id" -> "Bahasa Indonesia"
    "all" -> "Semua bahasa (all)"
    "en" -> "Bahasa Inggris"
    "lainnya" -> "Lainnya"
    else -> "Bahasa ${language.uppercase()}"
}

/**
 * Saring (pencarian + 18+) lalu kelompokkan per bahasa utama.
 * Di dalam kelompok urut nama. Kelompok kosong tidak ditampilkan.
 */
fun groupAvailableExtensions(
    available: List<AvailableExtension>,
    query: String,
    hideNsfw: Boolean,
    excludePkgs: Set<String> = emptySet(),
): List<Pair<String, List<AvailableExtension>>> {
    val filtered = available.filter { item ->
        item.extension.pkgName !in excludePkgs &&
            (!hideNsfw || !item.extension.nsfw) &&
            (query.isBlank() ||
                item.extension.name.contains(query, ignoreCase = true) ||
                item.extension.pkgName.contains(query, ignoreCase = true))
    }
    return filtered
        .groupBy { primaryExtensionLanguage(it.extension.languages) }
        .mapValues { (_, items) ->
            items.sortedBy { it.extension.name.lowercase() }
        }
        .entries
        .sortedWith(
            compareBy<Map.Entry<String, List<AvailableExtension>>> {
                extensionLanguageRank(it.key)
            }.thenBy { it.key },
        )
        .map { it.key to it.value }
}

/** Label bahasa singkat untuk baris ekstensi/sumber ("Indonesia • 1.6.5"). */
fun shortLanguageLabel(language: String): String = when (language) {
    "id" -> "Indonesia"
    "all" -> "Semua"
    "en" -> "Inggris"
    "" -> "Lainnya"
    else -> language.uppercase()
}

/** Ekstensi terpasang yang punya versi lebih baru di repo. */
data class PendingExtensionUpdate(
    val item: AvailableExtension,
    val installed: InstalledExtension,
)

fun pendingExtensionUpdates(
    available: List<AvailableExtension>,
    installed: List<InstalledExtension>,
    query: String = "",
    hideNsfw: Boolean = false,
): List<PendingExtensionUpdate> {
    val byPkg = installed.associateBy { it.pkgName }
    return available.mapNotNull { item ->
        val current = byPkg[item.extension.pkgName] ?: return@mapNotNull null
        if (item.extension.versionCode <= current.versionCode) return@mapNotNull null
        if (hideNsfw && item.extension.nsfw) return@mapNotNull null
        if (query.isNotBlank() &&
            !item.extension.name.contains(query, ignoreCase = true)
        ) {
            return@mapNotNull null
        }
        PendingExtensionUpdate(item, current)
    }.sortedBy { it.item.extension.name.lowercase() }
}

// ---- Pengelompokan tab Sumber (pola Mihon, murni, teruji) ----

/** Catat sumber terakhir dibuka: terbaru di depan, tanpa duplikat. */
fun recordRecentSource(recent: List<String>, sourceId: String, max: Int = 5): List<String> =
    (listOf(sourceId) + recent.filterNot { it == sourceId }).take(max)

fun togglePinnedSource(pinned: Set<String>, sourceId: String): Set<String> =
    if (sourceId in pinned) pinned - sourceId else pinned + sourceId

/**
 * Kelompok tab Sumber seperti Mihon: Disematkan (pin, bila ada),
 * Terakhir digunakan, Semua (bahasa all), Indonesia, bahasa lain,
 * Lainnya (sumber bawaan seperti MangaDex). Sumber tersemat tidak
 * diduplikasi di kelompok bahasa; sumber terakhir tetap muncul juga
 * di kelompok bahasanya, seperti di Mihon.
 */
fun groupBrowseSources(
    sources: List<Source>,
    pinned: Set<String>,
    recent: List<String>,
): List<Pair<String, List<Source>>> {
    val byId = sources.associateBy { it.id }
    val groups = mutableListOf<Pair<String, List<Source>>>()
    val pinnedSources = sources.filter { it.id in pinned }
        .sortedBy { it.name.lowercase() }
    if (pinnedSources.isNotEmpty()) groups += "Disematkan" to pinnedSources
    val recentSources = recent.mapNotNull { byId[it] }
    if (recentSources.isNotEmpty()) {
        groups += "Terakhir digunakan" to recentSources
    }
    val rest = sources.filterNot { it.id in pinned }
    val extensionSources = rest.filter { it.isExtension }
    val byLanguage = extensionSources.groupBy { it.language.ifBlank { "lainnya" } }
    val languageOrder = listOf("all", "id", "en") +
        byLanguage.keys.filterNot { it in listOf("all", "id", "en") }.sorted()
    for (language in languageOrder) {
        val items = byLanguage[language].orEmpty()
            .sortedBy { it.name.lowercase() }
        if (items.isEmpty()) continue
        val label = when (language) {
            "all" -> "Semua"
            "id" -> "Indonesia"
            "en" -> "Inggris"
            "lainnya" -> "Lainnya"
            else -> shortLanguageLabel(language)
        }
        groups += label to items
    }
    val builtin = rest.filterNot { it.isExtension }
        .sortedBy { it.name.lowercase() }
    if (builtin.isNotEmpty()) {
        val existing = groups.indexOfFirst { it.first == "Lainnya" }
        if (existing >= 0) {
            groups[existing] = "Lainnya" to (groups[existing].second + builtin)
        } else {
            groups += "Lainnya" to builtin
        }
    }
    return groups
}

// ---- Layar Ekstensi ----

@Composable
internal fun ExtensionScreen(
    appState: AppState,
    onUpdateState: ((AppState) -> AppState) -> Unit,
    disabledSources: Set<String>,
    onToggleSource: (String, Boolean) -> Unit,
    onSourcesChanged: () -> Unit,
    onSelectSource: (String) -> Unit,
    onNotice: (String) -> Unit,
    onPendingUpdatesChanged: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf<List<InstalledExtension>>(emptyList()) }
    var loadingInstalled by remember { mutableStateOf(false) }
    var repoIndexes by remember { mutableStateOf<Map<String, CachedRepoIndex>>(emptyMap()) }
    var loadingRepos by remember { mutableStateOf(false) }
    var repoError by remember { mutableStateOf<String?>(null) }
    var fingerprintWarning by remember { mutableStateOf<Pair<ExtensionRepo, String>?>(null) }
    var gearPkg by remember { mutableStateOf<String?>(null) }
    var installQueue by remember { mutableStateOf<List<AvailableExtension>>(emptyList()) }
    var showRepos by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    // Bawaan tampil semua dengan badge 18+ (repo pilihan Master sendiri);
    // toggle-nya terlihat jelas di atas daftar.
    var hideNsfw by remember { mutableStateOf(false) }
    var newRepoUrl by remember { mutableStateOf("") }
    var installingPkg by remember { mutableStateOf<String?>(null) }
    var installPermissionDialog by remember { mutableStateOf(false) }

    fun refreshInstalled() {
        loadingInstalled = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { loadInstalledExtensions(context) }
            }
            loadingInstalled = false
            result.onSuccess { extensions ->
                installed = extensions
                SourceRegistry.registerExtensionSources(
                    extensions.flatMap { it.sources },
                )
                onSourcesChanged()
            }.onFailure {
                onNotice("Gagal memindai ekstensi: ${rootMessage(it)}")
            }
        }
    }

    fun trustFingerprint(repo: ExtensionRepo, fingerprint: String) {
        onUpdateState { state ->
            state.copy(
                extensionRepos = state.extensionRepos.map {
                    if (it.url == repo.url) it.copy(trustedFingerprint = fingerprint) else it
                },
            )
        }
    }

    fun refreshRepos(
        fetchNetwork: Boolean,
        repos: List<ExtensionRepo> = appState.extensionRepos,
    ) {
        loadingRepos = true
        repoError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    repos.mapNotNull { repo ->
                        val cached = if (fetchNetwork) {
                            runCatching { fetchRepoIndex(context, repo.url) }.getOrNull()
                                ?: cachedRepoIndex(context, repo.url)
                        } else {
                            cachedRepoIndex(context, repo.url)
                        }
                        cached?.let { repo.url to it }
                    }.toMap()
                }
            }
            loadingRepos = false
            outcome.onSuccess { indexes ->
                repoIndexes = indexes
                // Fingerprint: percaya pertama kali, peringatkan bila berubah.
                repos.forEach { repo ->
                    val fingerprint = indexes[repo.url]?.index?.fingerprint
                        ?.takeIf { it.isNotBlank() } ?: return@forEach
                    when {
                        repo.trustedFingerprint.isNullOrBlank() ->
                            trustFingerprint(repo, fingerprint)
                        repo.trustedFingerprint != fingerprint ->
                            fingerprintWarning = repo to fingerprint
                    }
                }
                if (fetchNetwork && indexes.isEmpty()) {
                    repoError = "Index repo tidak bisa diambil. Periksa koneksi lalu coba lagi."
                }
            }.onFailure {
                repoError = rootMessage(it)
            }
        }
    }

    // Pertama dibuka: tampilkan cache, lalu ambil dari jaringan bila
    // belum ada cache atau cache sudah lebih dari 6 jam.
    LaunchedEffect(Unit) {
        refreshInstalled()
        val repos = appState.extensionRepos
        val cached = withContext(Dispatchers.IO) {
            repos.mapNotNull { repo ->
                cachedRepoIndex(context, repo.url)?.let { repo.url to it }
            }.toMap()
        }
        if (cached.isNotEmpty()) repoIndexes = cached
        val stale = System.currentTimeMillis() - 6 * 60 * 60 * 1000L
        if (repos.any { cached[it.url] == null || cached[it.url]!!.fetchedAt < stale }) {
            refreshRepos(fetchNetwork = true, repos = repos)
        }
    }
    fun install(item: AvailableExtension) {
        if (!canInstallPackages(context)) {
            installPermissionDialog = true
            return
        }
        installingPkg = item.extension.pkgName
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    prepareExtensionInstall(context, item.extension, item.fingerprint)
                }
            }
            installingPkg = null
            outcome.onSuccess { intent ->
                runCatching { context.startActivity(intent) }
                    .onFailure { onNotice("Installer tidak bisa dibuka: ${rootMessage(it)}") }
            }.onFailure {
                onNotice(it.message ?: "Gagal menyiapkan pemasangan ekstensi.")
            }
        }
    }

    // Setelah kembali dari installer sistem, daftar terpasang disegarkan.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshInstalled()
                // Antrean "Perbarui semuanya": lanjutkan satu per satu
                // setiap kembali dari installer sistem.
                if (installQueue.isNotEmpty()) {
                    val next = installQueue.first()
                    installQueue = installQueue.drop(1)
                    install(next)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }


    if (installPermissionDialog) {
        AlertDialog(
            onDismissRequest = { installPermissionDialog = false },
            title = { Text("Izin pasang aplikasi") },
            text = {
                Text(
                    "Android perlu izin khusus agar ZenRead bisa membuka installer " +
                        "untuk APK ekstensi. Izinkan \"Pasang aplikasi tidak dikenal\" " +
                        "untuk ZenRead di pengaturan, lalu kembali dan coba lagi. " +
                        "Pemasangan tetap selalu dikonfirmasi di installer sistem.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    installPermissionDialog = false
                    runCatching {
                        context.startActivity(unknownSourcesSettingsIntent(context))
                    }
                }) { Text("Buka pengaturan") }
            },
            dismissButton = {
                TextButton(onClick = { installPermissionDialog = false }) { Text("Batal") }
            },
        )
    }
    fingerprintWarning?.let { (repo, newFingerprint) ->
        AlertDialog(
            onDismissRequest = { fingerprintWarning = null },
            title = { Text("Fingerprint repo berubah") },
            text = {
                Text(
                    "Fingerprint kunci penandatangan repo ${repo.url} berubah dari " +
                        "yang pertama kali dipercaya. Ini bisa berarti repo berpindah " +
                        "pemilik kunci — atau repo palsu. Jangan pasang ekstensi dari " +
                        "repo ini sebelum yakin.\n\nFingerprint baru:\n$newFingerprint",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    trustFingerprint(repo, newFingerprint)
                    fingerprintWarning = null
                }) { Text("Saya percaya fingerprint baru") }
            },
            dismissButton = {
                TextButton(onClick = { fingerprintWarning = null }) { Text("Jangan percaya") }
            },
        )
    }

    if (showRepos) {
        RepoManager(
            appState = appState,
            repoIndexes = repoIndexes,
            loadingRepos = loadingRepos,
            repoError = repoError,
            newRepoUrl = newRepoUrl,
            onNewRepoUrl = { newRepoUrl = it },
            onBack = { showRepos = false },
            onRefresh = { refreshRepos(fetchNetwork = true) },
            onAddRepo = {
                val url = newRepoUrl.trim()
                if (url.startsWith("https://") &&
                    appState.extensionRepos.none { it.url == url }
                ) {
                    val repos = appState.extensionRepos + ExtensionRepo(url)
                    onUpdateState { state -> state.copy(extensionRepos = repos) }
                    newRepoUrl = ""
                    // Repo baru langsung dimuat dan daftarnya muncul.
                    refreshRepos(fetchNetwork = true, repos = repos)
                    showRepos = false
                } else {
                    onNotice("URL repo harus https dan belum terdaftar.")
                }
            },
            onDeleteRepo = { repo ->
                onUpdateState { state ->
                    state.copy(
                        extensionRepos = state.extensionRepos
                            .filterNot { it.url == repo.url },
                    )
                }
                repoIndexes = repoIndexes - repo.url
            },
            onNotice = onNotice,
        )
        return
    }

    val available = remember(repoIndexes, appState.extensionRepos) {
        appState.extensionRepos.flatMap { repo ->
            val cached = repoIndexes[repo.url] ?: return@flatMap emptyList()
            cached.index.extensions.map { ext ->
                AvailableExtension(ext, repo, cached.index.name, cached.index.fingerprint)
            }
        }
    }
    val installedByPkg = remember(installed) { installed.associateBy { it.pkgName } }
    val pending = remember(available, installed, search, hideNsfw) {
        pendingExtensionUpdates(available, installed, search, hideNsfw)
    }
    val pendingAll = remember(available, installed) {
        pendingExtensionUpdates(available, installed)
    }
    LaunchedEffect(pendingAll.size) { onPendingUpdatesChanged(pendingAll.size) }
    val groups = remember(available, search, hideNsfw, installedByPkg) {
        groupAvailableExtensions(
            available, search, hideNsfw,
            excludePkgs = installedByPkg.keys,
        )
    }
    val visibleInstalled = remember(installed, search, hideNsfw) {
        installed.filter { ext ->
            (!hideNsfw || !ext.nsfw) &&
                (search.isBlank() || ext.name.contains(search, ignoreCase = true))
        }
    }

    // Dialog roda gigi ekstensi terpasang: aktif/nonaktif, jelajahi, info.
    gearPkg?.let { pkg ->
        val extension = installedByPkg[pkg]
        if (extension != null) {
            val availableItem = available.firstOrNull { it.extension.pkgName == pkg }
            val hasUpdate = availableItem != null &&
                availableItem.extension.versionCode > extension.versionCode
            AlertDialog(
                onDismissRequest = { gearPkg = null },
                title = { Text(extension.name) },
                text = {
                    Column {
                        Text(
                            "${extension.pkgName}\nv${extension.versionName} · " +
                                "lib ${extension.libVersion ?: "?"}",
                            color = ZenMuted, fontSize = 12.sp,
                        )
                        if (extension.error != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                extension.error,
                                color = Color(0xFFFF9D8A), fontSize = 13.sp,
                            )
                        }
                        extension.sources.forEach { source ->
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${source.name} (${source.language})",
                                        fontSize = 14.sp,
                                    )
                                    if (source.isConfigurable) {
                                        Text(
                                            "Punya pengaturan sendiri; ZenRead memakai " +
                                                "nilai bawaannya.",
                                            color = ZenMuted, fontSize = 11.sp,
                                        )
                                    }
                                }
                                Switch(
                                    checked = source.id !in disabledSources,
                                    onCheckedChange = { onToggleSource(source.id, it) },
                                )
                            }
                            if (source.id !in disabledSources) {
                                OutlinedButton(
                                    onClick = {
                                        gearPkg = null
                                        onSelectSource(source.id)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Jelajahi ${source.name}") }
                            }
                        }
                        if (hasUpdate && availableItem != null) {
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    gearPkg = null
                                    install(availableItem)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Perbarui ke v${availableItem.extension.versionName}") }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { gearPkg = null }) { Text("Tutup") }
                },
            )
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Cari ekstensi…") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
            )
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "Menu ekstensi",
                        tint = ZenMuted,
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Tempat ekstensi") },
                        onClick = {
                            menuOpen = false
                            showRepos = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Segarkan daftar") },
                        onClick = {
                            menuOpen = false
                            refreshInstalled()
                            refreshRepos(fetchNetwork = true)
                        },
                    )
                }
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = !hideNsfw,
                    onClick = { hideNsfw = false },
                    label = { Text("Semua, termasuk 18+") },
                )
            }
            item {
                FilterChip(
                    selected = hideNsfw,
                    onClick = { hideNsfw = true },
                    label = { Text("Sembunyikan 18+") },
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (loadingRepos || loadingInstalled) {
                item {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            color = ZenAmber, modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Memuat ekstensi…",
                            color = ZenMuted, fontSize = 13.sp,
                        )
                    }
                }
            }
            if (repoError != null) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(repoError ?: "", color = Color(0xFFFF9D8A), fontSize = 13.sp)
                        TextButton(onClick = { refreshRepos(fetchNetwork = true) }) {
                            Text("Coba lagi")
                        }
                    }
                }
            }
            if (!loadingRepos && available.isEmpty() && repoError == null) {
                item {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Daftar ekstensi belum termuat.",
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Repo bawaan Keiyoushi dimuat otomatis; bila belum " +
                                "muncul, periksa koneksi lalu segarkan. Repo lain " +
                                "bisa ditambah dari menu titik tiga > Tempat ekstensi.",
                            color = ZenMuted, fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { refreshRepos(fetchNetwork = true) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Muat daftar ekstensi")
                        }
                    }
                }
            }
            if (available.isNotEmpty()) {
                item {
                    val fetchedAt = repoIndexes.values.maxOfOrNull { it.fetchedAt }
                    Text(
                        "${available.size} ekstensi dari " +
                            "${appState.extensionRepos.size} repo" +
                            (fetchedAt?.let {
                                " · index diambil " + SimpleDateFormat(
                                    "d MMM HH:mm", Locale("id", "ID"),
                                ).format(Date(it))
                            } ?: ""),
                        color = ZenMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            // Peringatan keamanan ringkas.
            item {
                Text(
                    "Ekstensi adalah kode pihak ketiga yang berjalan di dalam " +
                        "ZenRead. Pasang hanya dari repo yang Master percaya.",
                    color = ZenMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            // 1) Pembaruan tertunda.
            if (pending.isNotEmpty()) {
                item(key = "header-pending") {
                    Row(
                        Modifier.padding(
                            start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Pembaruan tertunda (${pending.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ZenAmber,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                val items = pending.map { it.item }
                                installQueue = items.drop(1)
                                items.firstOrNull()?.let { install(it) }
                            },
                        ) { Text("Perbarui semuanya") }
                    }
                }
                items(pending, key = { "pending|" + it.item.extension.pkgName }) { update ->
                    AvailableExtensionRow(
                        item = update.item,
                        installedExt = update.installed,
                        installing = installingPkg == update.item.extension.pkgName,
                        onInstall = { install(update.item) },
                        onGear = { gearPkg = update.installed.pkgName },
                    )
                }
            }
            // 2) Terpasang.
            if (visibleInstalled.isNotEmpty()) {
                item(key = "header-installed") {
                    Text(
                        "Terpasang (${visibleInstalled.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = ZenAmber,
                        modifier = Modifier.padding(
                            start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp,
                        ),
                    )
                }
                items(visibleInstalled, key = { "installed|" + it.pkgName }) { extension ->
                    val availableItem = available.firstOrNull {
                        it.extension.pkgName == extension.pkgName
                    }
                    InstalledExtensionRow(
                        extension = extension,
                        repoName = availableItem?.repoName,
                        languageLabel = shortLanguageLabel(
                            primaryExtensionLanguage(
                                availableItem?.extension?.languages
                                    ?: extension.sources.map { it.language }.toSet(),
                            ),
                        ),
                        onGear = { gearPkg = extension.pkgName },
                    )
                }
            } else if (!loadingInstalled && search.isBlank()) {
                item(key = "header-installed-empty") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(
                            "Terpasang",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ZenAmber,
                        )
                        Text(
                            "Belum ada ekstensi terpasang. Unduh dari daftar " +
                                "di bawah ini.",
                            color = ZenMuted, fontSize = 13.sp,
                        )
                    }
                }
            }
            // 3) Tersedia per bahasa (terpasang tidak diduplikasi).
            if (groups.isEmpty() && available.isNotEmpty() && search.isNotBlank()) {
                item {
                    Text(
                        "Tidak ada ekstensi lain yang cocok dengan pencarian ini.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            groups.forEach { (language, itemsInGroup) ->
                item(key = "header-$language") {
                    Text(
                        "${extensionLanguageLabel(language)} (${itemsInGroup.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = ZenAmber,
                        modifier = Modifier.padding(
                            start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp,
                        ),
                    )
                }
                items(
                    itemsInGroup,
                    key = { it.repo.url + "|" + it.extension.pkgName },
                ) { item ->
                    AvailableExtensionRow(
                        item = item,
                        installedExt = null,
                        installing = installingPkg == item.extension.pkgName,
                        onInstall = { install(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AvailableExtensionRow(
    item: AvailableExtension,
    installedExt: InstalledExtension?,
    installing: Boolean,
    onInstall: () -> Unit,
    onGear: (() -> Unit)? = null,
) {
    val ext = item.extension
    val hasUpdate = installedExt != null && ext.versionCode > installedExt.versionCode
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ZenSurface),
            contentAlignment = Alignment.Center,
        ) {
            if (ext.iconUrl != null) {
                val iconState = rememberPageBitmap(PageRef.Remote(ext.iconUrl), 96)
                if (iconState is BitmapState.Ready) {
                    Image(
                        bitmap = iconState.bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                    )
                } else {
                    Text(
                        ext.name.take(1).uppercase(),
                        color = ZenMuted,
                        fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Text(
                    ext.name.take(1).uppercase(),
                    color = ZenMuted,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                ext.name,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.repoName,
                color = ZenMuted, fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    shortLanguageLabel(primaryExtensionLanguage(ext.languages)) +
                        " • " + ext.versionName,
                    color = ZenMuted, fontSize = 12.sp,
                )
                if (ext.nsfw) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF5A2E35))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text("18+", color = Color(0xFFFFB3A7), fontSize = 11.sp)
                    }
                }
                if (hasUpdate) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Pembaruan (terpasang v${installedExt?.versionName})",
                        color = ZenAmber, fontSize = 12.sp,
                    )
                } else if (installedExt != null) {
                    Spacer(Modifier.width(8.dp))
                    Text("Terpasang", color = ZenMuted, fontSize = 12.sp)
                }
            }
        }
        if (onGear != null) {
            IconButton(onClick = onGear) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Pengaturan ${ext.name}",
                    tint = ZenMuted,
                )
            }
        }
        when {
            installing -> CircularProgressIndicator(
                color = ZenAmber, modifier = Modifier.size(22.dp),
            )
            installedExt == null || hasUpdate -> IconButton(onClick = onInstall) {
                DownloadIcon(
                    contentDescription = if (hasUpdate) {
                        "Perbarui ${ext.name}"
                    } else {
                        "Unduh dan pasang ${ext.name}"
                    },
                )
            }
            else -> Icon(
                Icons.Filled.CheckCircle,
                contentDescription = "${ext.name} sudah terpasang",
                tint = ZenMuted,
            )
        }
    }
}


/** Ikon aplikasi ekstensi terpasang dari PackageManager. */
@Composable
internal fun InstalledPackageIcon(pkgName: String, fallbackLetter: String) {
    val context = LocalContext.current
    val bitmap = remember(pkgName) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(pkgName)
            val bmp = android.graphics.Bitmap.createBitmap(
                96, 96, android.graphics.Bitmap.Config.ARGB_8888,
            )
            val canvas = android.graphics.Canvas(bmp)
            drawable.setBounds(0, 0, 96, 96)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }
    Box(
        Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ZenSurface),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
            )
        } else {
            Text(
                fallbackLetter.take(1).uppercase(),
                color = ZenMuted,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun InstalledExtensionRow(
    extension: InstalledExtension,
    repoName: String?,
    languageLabel: String,
    onGear: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { onGear() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InstalledPackageIcon(extension.pkgName, extension.name)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    extension.name,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    repoName ?: "Terpasang di perangkat",
                    color = ZenMuted, fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$languageLabel • ${extension.versionName}",
                        color = ZenMuted, fontSize = 12.sp,
                    )
                    if (extension.nsfw) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF5A2E35))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text("18+", color = Color(0xFFFFB3A7), fontSize = 11.sp)
                        }
                    }
                }
            }
            IconButton(onClick = onGear) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Pengaturan ${extension.name}",
                    tint = ZenMuted,
                )
            }
        }
        if (extension.error != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                extension.error,
                color = Color(0xFFFF9D8A), fontSize = 12.sp,
            )
        }
    }
}

/** Ikon unduh (panah ke bawah + garis) — tidak ada di material-icons-core. */
@Composable
private fun DownloadIcon(contentDescription: String) {
    Canvas(Modifier.size(24.dp)) {
        val stroke = size.minDimension * 0.09f
        val cx = size.width / 2f
        drawLine(
            color = ZenAmber,
            start = Offset(cx, size.height * 0.12f),
            end = Offset(cx, size.height * 0.62f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = ZenAmber,
            start = Offset(size.width * 0.28f, size.height * 0.42f),
            end = Offset(cx, size.height * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = ZenAmber,
            start = Offset(size.width * 0.72f, size.height * 0.42f),
            end = Offset(cx, size.height * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = ZenAmber,
            start = Offset(size.width * 0.18f, size.height * 0.86f),
            end = Offset(size.width * 0.82f, size.height * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
    // contentDescription diteruskan lewat semantics induk IconButton;
    // parameter dipertahankan agar maksud ikon jelas di titik panggil.
    @Suppress("UNUSED_EXPRESSION")
    contentDescription
}

@Composable
private fun RepoManager(
    appState: AppState,
    repoIndexes: Map<String, CachedRepoIndex>,
    loadingRepos: Boolean,
    repoError: String?,
    newRepoUrl: String,
    onNewRepoUrl: (String) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onAddRepo: () -> Unit,
    onDeleteRepo: (ExtensionRepo) -> Unit,
    onNotice: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Kembali ke daftar ekstensi",
                )
            }
            Text(
                "Tempat ekstensi",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRefresh) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "Segarkan repo",
                    tint = ZenAmber,
                )
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Text(
                    "Repo adalah sumber daftar ekstensi (file index.pb). " +
                        "Menambah repo langsung memuat daftar ekstensinya. " +
                        "Ekstensi adalah kode pihak ketiga — tambahkan hanya " +
                        "repo yang Master percaya.",
                    color = ZenMuted, fontSize = 13.sp,
                )
            }
            if (loadingRepos) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = ZenAmber, modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Memuat index repo…", color = ZenMuted, fontSize = 13.sp)
                    }
                }
            }
            if (repoError != null) {
                item {
                    Column {
                        Text(repoError, color = Color(0xFFFF9D8A), fontSize = 13.sp)
                        TextButton(onClick = onRefresh) { Text("Coba lagi") }
                    }
                }
            }
            items(appState.extensionRepos, key = { it.url }) { repo ->
                val cached = repoIndexes[repo.url]
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = ZenSurface),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    cached?.index?.name ?: "Repo ekstensi",
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(repo.url, color = ZenMuted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { onDeleteRepo(repo) }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Hapus repo",
                                    tint = ZenMuted,
                                )
                            }
                        }
                        val fingerprint = cached?.index?.fingerprint
                            ?: repo.trustedFingerprint
                        if (!fingerprint.isNullOrBlank()) {
                            Text(
                                "Fingerprint: ${fingerprint.take(16)}…${fingerprint.takeLast(8)}",
                                color = ZenMuted, fontSize = 11.sp,
                            )
                        }
                        if (cached != null) {
                            Text(
                                "${cached.index.extensions.size} ekstensi · index diambil " +
                                    SimpleDateFormat("d MMM yyyy HH:mm", Locale("id", "ID"))
                                        .format(Date(cached.fetchedAt)),
                                color = ZenMuted, fontSize = 12.sp,
                            )
                        } else if (!loadingRepos) {
                            Text(
                                "Index belum termuat — ketuk ikon segarkan di atas.",
                                color = ZenMuted, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = newRepoUrl,
                    onValueChange = onNewRepoUrl,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("URL index.pb repo lain…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAddRepo,
                    enabled = newRepoUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Tambah repo")
                }
                Spacer(Modifier.height(4.dp))
                ApkFilePickerButton(onNotice)
            }
        }
    }
}

@Composable
private fun ApkFilePickerButton(onNotice: (String) -> Unit) {
    val context = LocalContext.current
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            if (!canInstallPackages(context)) {
                onNotice(
                    "Izinkan dulu \"Pasang aplikasi tidak dikenal\" untuk ZenRead " +
                        "di pengaturan Android.",
                )
                runCatching { context.startActivity(unknownSourcesSettingsIntent(context)) }
            } else {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }
                    .onFailure { onNotice("Installer tidak bisa dibuka: ${rootMessage(it)}") }
            }
        }
    }
    TextButton(
        onClick = { picker.launch(arrayOf("application/vnd.android.package-archive")) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Pasang ekstensi dari file APK…") }
}
