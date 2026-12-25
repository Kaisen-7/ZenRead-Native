package id.zen.zenread.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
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
 * Bagian Ekstensi di Jelajah (v1.1): ekstensi Tachiyomi/Mihon terpasang,
 * repo ekstensi (index.pb, bawaan Keiyoushi), daftar tersedia, unduh +
 * pasang lewat installer sistem.
 */
@Composable
internal fun ExtensionSection(
    appState: AppState,
    onUpdateState: ((AppState) -> AppState) -> Unit,
    disabledSources: Set<String>,
    onToggleSource: (String, Boolean) -> Unit,
    onSourcesChanged: () -> Unit,
    onSelectSource: (String) -> Unit,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf<List<InstalledExtension>>(emptyList()) }
    var loadingInstalled by remember { mutableStateOf(false) }
    var repoIndexes by remember { mutableStateOf<Map<String, CachedRepoIndex>>(emptyMap()) }
    var loadingRepos by remember { mutableStateOf(false) }
    var repoError by remember { mutableStateOf<String?>(null) }
    var fingerprintWarning by remember { mutableStateOf<Pair<ExtensionRepo, String>?>(null) }
    var tab by remember { mutableStateOf("terpasang") }
    var search by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("id") }
    var showNsfw by remember { mutableStateOf(false) }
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

    fun refreshRepos(fetchNetwork: Boolean) {
        loadingRepos = true
        repoError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    appState.extensionRepos.mapNotNull { repo ->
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
                appState.extensionRepos.forEach { repo ->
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

    LaunchedEffect(Unit) {
        refreshInstalled()
        refreshRepos(fetchNetwork = false)
    }
    // Setelah kembali dari installer sistem, daftar terpasang disegarkan.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshInstalled()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun install(extension: RepoExtension, repo: ExtensionRepo, fingerprint: String) {
        if (!canInstallPackages(context)) {
            installPermissionDialog = true
            return
        }
        installingPkg = extension.pkgName
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { prepareExtensionInstall(context, extension, fingerprint) }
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Ekstensi Mihon/Tachiyomi",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                refreshInstalled()
                refreshRepos(fetchNetwork = true)
            }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Segarkan ekstensi", tint = ZenAmber)
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = ZenSurface.copy(alpha = 0.55f)),
        ) {
            Text(
                "Ekstensi adalah kode pihak ketiga yang berjalan di dalam ZenRead " +
                    "dengan izin yang sama seperti aplikasi ini. Pasang hanya dari " +
                    "repo yang Master percaya. Repo bawaan: Keiyoushi.",
                color = ZenMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(16.dp),
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = tab == "terpasang",
                    onClick = { tab = "terpasang" },
                    label = { Text("Terpasang (${installed.size})") },
                )
            }
            item {
                FilterChip(
                    selected = tab == "tersedia",
                    onClick = {
                        tab = "tersedia"
                        if (repoIndexes.isEmpty()) refreshRepos(fetchNetwork = true)
                    },
                    label = { Text("Tersedia") },
                )
            }
            item {
                FilterChip(
                    selected = tab == "repo",
                    onClick = { tab = "repo" },
                    label = { Text("Repo") },
                )
            }
        }

        when (tab) {
            "terpasang" -> {
                if (loadingInstalled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = ZenAmber, modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Memindai ekstensi terpasang…", color = ZenMuted, fontSize = 13.sp)
                    }
                } else if (installed.isEmpty()) {
                    Text(
                        "Belum ada ekstensi Tachiyomi/Mihon terpasang di perangkat ini. " +
                            "Lihat tab Tersedia untuk memasang dari repo Keiyoushi.",
                        color = ZenMuted, fontSize = 13.sp,
                    )
                }
                installed.forEach { extension ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = ZenSurface),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                extension.name +
                                    if (extension.nsfw) " · NSFW" else "",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${extension.pkgName} · v${extension.versionName} · " +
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
                                Spacer(Modifier.height(8.dp))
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
                                        onClick = { onSelectSource(source.id) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text("Jelajahi ${source.name}") }
                                }
                            }
                        }
                    }
                }
            }

            "tersedia" -> {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Cari ekstensi…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("id", "all", "en", "semua")) { lang ->
                        FilterChip(
                            selected = language == lang,
                            onClick = { language = lang },
                            label = {
                                Text(
                                    when (lang) {
                                        "id" -> "Indonesia"
                                        "all" -> "Semua bahasa (all)"
                                        "en" -> "Inggris"
                                        else -> "Semua"
                                    },
                                )
                            },
                        )
                    }
                    item {
                        FilterChip(
                            selected = showNsfw,
                            onClick = { showNsfw = !showNsfw },
                            label = { Text("Tampilkan NSFW") },
                        )
                    }
                }
                if (loadingRepos) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = ZenAmber, modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Mengambil index repo…", color = ZenMuted, fontSize = 13.sp)
                    }
                }
                if (repoError != null) {
                    Text(repoError ?: "", color = Color(0xFFFF9D8A), fontSize = 13.sp)
                    TextButton(onClick = { refreshRepos(fetchNetwork = true) }) {
                        Text("Coba lagi")
                    }
                }
                val installedByPkg = installed.associateBy { it.pkgName }
                appState.extensionRepos.forEach { repo ->
                    val cached = repoIndexes[repo.url] ?: return@forEach
                    val index = cached.index
                    val filtered = index.extensions.filter { ext ->
                        (showNsfw || !ext.nsfw) &&
                            (language == "semua" || language in ext.languages) &&
                            (search.isBlank() ||
                                ext.name.contains(search, ignoreCase = true) ||
                                ext.pkgName.contains(search, ignoreCase = true))
                    }.sortedWith(
                        compareByDescending<RepoExtension> { "id" in it.languages }
                            .thenBy { it.name.lowercase() },
                    )
                    Text(
                        "${index.name} · ${filtered.size} ekstensi · index diambil " +
                            SimpleDateFormat("d MMM HH:mm", Locale("id", "ID"))
                                .format(Date(cached.fetchedAt)),
                        color = ZenMuted, fontSize = 12.sp,
                    )
                    if (filtered.size > 60) {
                        Text(
                            "Menampilkan 60 pertama; persempit dengan pencarian/bahasa.",
                            color = ZenMuted, fontSize = 12.sp,
                        )
                    }
                    filtered.take(60).forEach { ext ->
                        val installedExt = installedByPkg[ext.pkgName]
                        val hasUpdate = installedExt != null &&
                            ext.versionCode > installedExt.versionCode
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = ZenSurface),
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (ext.iconUrl != null) {
                                    val iconState = rememberPageBitmap(
                                        PageRef.Remote(ext.iconUrl), 96,
                                    )
                                    Box(Modifier.size(40.dp)) {
                                        if (iconState is BitmapState.Ready) {
                                            Image(
                                                bitmap = iconState.bitmap.asImageBitmap(),
                                                contentDescription = null,
                                                modifier = Modifier.size(40.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        ext.name + if (ext.nsfw) " · NSFW" else "",
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${ext.languages.joinToString("/")} · " +
                                            "v${ext.versionName} · lib ${ext.libVersion}",
                                        color = ZenMuted, fontSize = 12.sp,
                                    )
                                    Text(
                                        when {
                                            hasUpdate -> "Pembaruan tersedia " +
                                                "(terpasang v${installedExt?.versionName})"
                                            installedExt != null -> "Terpasang"
                                            else -> "Belum terpasang"
                                        },
                                        color = if (hasUpdate) ZenAmber else ZenMuted,
                                        fontSize = 12.sp,
                                    )
                                }
                                when {
                                    installingPkg == ext.pkgName ->
                                        CircularProgressIndicator(
                                            color = ZenAmber, modifier = Modifier.size(20.dp),
                                        )
                                    installedExt == null || hasUpdate -> Button(
                                        onClick = {
                                            install(ext, repo, index.fingerprint)
                                        },
                                    ) { Text(if (hasUpdate) "Perbarui" else "Pasang") }
                                }
                            }
                        }
                    }
                }
                if (!loadingRepos && repoIndexes.isEmpty()) {
                    Text(
                        "Index repo belum diambil. Ketuk tombol segarkan di kanan atas.",
                        color = ZenMuted, fontSize = 13.sp,
                    )
                }
            }

            else -> {
                appState.extensionRepos.forEach { repo ->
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
                                IconButton(onClick = {
                                    onUpdateState { state ->
                                        state.copy(
                                            extensionRepos = state.extensionRepos
                                                .filterNot { it.url == repo.url },
                                        )
                                    }
                                }) {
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
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = newRepoUrl,
                    onValueChange = { newRepoUrl = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("URL index.pb repo lain…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                Button(
                    onClick = {
                        val url = newRepoUrl.trim()
                        if (url.startsWith("https://") &&
                            appState.extensionRepos.none { it.url == url }
                        ) {
                            onUpdateState { state ->
                                state.copy(
                                    extensionRepos = state.extensionRepos +
                                        ExtensionRepo(url),
                                )
                            }
                            newRepoUrl = ""
                            refreshRepos(fetchNetwork = true)
                        } else {
                            onNotice("URL repo harus https dan belum terdaftar.")
                        }
                    },
                    enabled = newRepoUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Tambah repo")
                }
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
