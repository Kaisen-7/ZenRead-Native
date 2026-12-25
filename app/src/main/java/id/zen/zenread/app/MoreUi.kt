package id.zen.zenread.app

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tab Lainnya v1.0: tentang, statistik, mode reader, backup & restore,
 * impor Mihon, kategori, unduhan, AniList, dan notifikasi chapter baru.
 */
@Composable
internal fun MoreScreen(
    favoriteCount: Int,
    readCount: Int,
    localCount: Int,
    sourceCount: Int,
    readerMode: ReaderMode,
    onReaderModeChange: (ReaderMode) -> Unit,
    prefs: Prefs,
    appState: AppState,
    onUpdateState: ((AppState) -> AppState) -> Unit,
    downloads: List<DownloadedChapter>,
    onDeleteDownload: (DownloadedChapter) -> Unit,
    checkingUpdates: Boolean,
    onCheckUpdates: () -> Unit,
    onDataRestored: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingBackup by remember { mutableStateOf<BackupData?>(null) }
    var pendingMihon by remember { mutableStateOf<MihonBackup?>(null) }
    var newCategoryName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<Category?>(null) }
    var renameText by remember { mutableStateOf("") }
    var tokenText by remember { mutableStateOf(prefs.anilistToken) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val now = Calendar.getInstance()
                        val json = buildBackupJson(
                            favorites = prefs.favorites,
                            readChapters = prefs.readChapters,
                            history = prefs.history,
                            rawEntries = prefs.snapshotForBackup(),
                            state = prefs.appState,
                            exportedAt = "%04d-%02d-%02d".format(
                                now.get(Calendar.YEAR),
                                now.get(Calendar.MONTH) + 1,
                                now.get(Calendar.DAY_OF_MONTH),
                            ),
                        )
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("Tidak bisa menulis file tujuan.")
                    }
                }
                onNotice(
                    outcome.fold(
                        onSuccess = {
                            "Backup tersimpan. Token AniList tidak ikut di dalam file."
                        },
                        onFailure = { "Ekspor gagal: ${it.message}" },
                    ),
                )
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: throw IllegalArgumentException("File tidak bisa dibaca.")
                        parseBackupJson(text)
                    }
                }
                outcome.onSuccess { pendingBackup = it }
                    .onFailure { onNotice(it.message ?: "Impor backup gagal.") }
            }
        }
    }

    val mihonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)
                            ?.use { it.readBytes() }
                            ?: throw IllegalArgumentException("File tidak bisa dibaca.")
                        parseMihonBackup(bytes)
                    }
                }
                outcome.onSuccess { pendingMihon = it }
                    .onFailure { onNotice(it.message ?: "Impor Mihon gagal.") }
            }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            onNotice(
                "Izin notifikasi ditolak. Badge \"Baru\" tetap tampil di " +
                    "Perpustakaan, tetapi notifikasi Android tidak muncul.",
            )
        }
    }

    fun applyBackup(backup: BackupData, replace: Boolean) {
        val entries = backup.rawEntries.toMutableMap()
        if (replace) {
            entries["favorites"] = backup.favorites
            entries["read_chapters"] = backup.readChapters
            entries["history"] = backup.history.joinToString("\n")
            prefs.restoreFromBackup(entries, replace = true)
            prefs.appState = backup.state
        } else {
            prefs.restoreFromBackup(entries, replace = false)
            prefs.favorites = prefs.favorites + backup.favorites
            prefs.readChapters = prefs.readChapters + backup.readChapters
            prefs.history = (backup.history + prefs.history).distinct().take(50)
            prefs.appState = mergeStates(prefs.appState, backup.state)
        }
        pendingBackup = null
        onDataRestored()
        onNotice(
            "Backup diterapkan (${if (replace) "timpa" else "gabung"}). " +
                "Catatan: izin folder lokal mungkin perlu diberikan ulang " +
                "di perangkat ini bila sumber lokal tidak terbaca.",
        )
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Lainnya", "Pengaturan dan data ZenRead")
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MoreCard {
                    Text("ZenRead Native v1.0.0", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Pembaca manga & manhwa dari nol (Kotlin + Jetpack " +
                            "Compose): file lokal CBZ/folder, sumber online " +
                            "MangaDex, unduh offline, kategori, backup, impor " +
                            "Mihon, tautan AniList, dan notifikasi chapter baru.",
                        color = ZenMuted,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Judul favorit: $favoriteCount · Chapter terbaca: " +
                            "$readCount · Judul lokal: $localCount dari " +
                            "$sourceCount sumber",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                }
            }
            item {
                MoreCard {
                    Text("Mode reader bawaan", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Dipakai untuk judul yang belum pernah diatur sendiri; " +
                            "mode per judul mengalahkan bawaan ini.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    ReaderModeSelector(selected = readerMode, onSelect = onReaderModeChange)
                }
            }
            item {
                MoreCard {
                    Text("Backup & restore", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Ekspor favorit, riwayat, progres, kategori, judul " +
                            "online tersimpan, tautan AniList, dan pengaturan " +
                            "ke satu file JSON. Token AniList tidak pernah ikut.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                val now = Calendar.getInstance()
                                exportLauncher.launch(
                                    backupFileName(
                                        now.get(Calendar.YEAR),
                                        now.get(Calendar.MONTH) + 1,
                                        now.get(Calendar.DAY_OF_MONTH),
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Ekspor backup") }
                        OutlinedButton(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf("application/json", "text/plain", "*/*"),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Impor backup") }
                    }
                }
            }
            item {
                MoreCard {
                    Text("Impor backup Mihon", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Pilih file .tachibk dari Mihon/Tachiyomi. Judul, " +
                            "kategori, dan jumlah chapter terbaca diimpor " +
                            "sebagai entri \"Impor Mihon\"; isinya dicocokkan " +
                            "ke MangaDex dari halaman detailnya.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { mihonLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pilih file .tachibk") }
                }
            }
            item {
                MoreCard {
                    Text("Kategori perpustakaan", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    if (appState.categories.isEmpty()) {
                        Text(
                            "Belum ada kategori. Contoh: Manhwa, Manga, Selesai.",
                            color = ZenMuted,
                            fontSize = 13.sp,
                        )
                    }
                    appState.categories.forEach { category ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(category.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${comicsInCategory(appState, category.id).size} judul",
                                    color = ZenMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            TextButton(onClick = {
                                renameTarget = category
                                renameText = category.name
                            }) { Text("Ubah nama") }
                            IconButton(onClick = {
                                onUpdateState { deleteCategory(it, category.id) }
                                onNotice(
                                    "Kategori \"${category.name}\" dihapus. " +
                                        "Judul di dalamnya tidak ikut terhapus.",
                                )
                            }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Hapus kategori ${category.name}",
                                    tint = ZenMuted,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newCategoryName,
                            onValueChange = { newCategoryName = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Nama kategori baru…") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                onUpdateState { addCategory(it, newCategoryName) }
                                newCategoryName = ""
                            },
                            enabled = newCategoryName.isNotBlank(),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Text("Buat")
                        }
                    }
                }
            }
            item {
                MoreCard {
                    Text("Unduhan offline", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    if (downloads.isEmpty()) {
                        Text(
                            "Belum ada chapter terunduh. Unduh dari halaman " +
                                "detail judul online.",
                            color = ZenMuted,
                            fontSize = 13.sp,
                        )
                    } else {
                        Text(
                            "${downloads.size} chapter · total " +
                                formatBytes(downloads.sumOf { it.sizeBytes }),
                            color = ZenMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
            items(downloads, key = { it.chapterKey }) { download ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = ZenSurface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                download.comicTitle,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${download.chapterTitle} · ${download.pageCount} " +
                                    "halaman · ${formatBytes(download.sizeBytes)}",
                                color = ZenMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onDeleteDownload(download) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Hapus unduhan ${download.chapterTitle}",
                                tint = ZenMuted,
                            )
                        }
                    }
                }
            }
            item {
                MoreCard {
                    Text("AniList", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Tautan AniList per judul diatur dari halaman detail " +
                            "(pencarian tanpa login). Token pribadi opsional di " +
                            "bawah ini hanya untuk sinkron progres chapter " +
                            "terbaca; disimpan lokal saja dan tidak pernah " +
                            "masuk backup.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = tokenText,
                        onValueChange = { tokenText = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Token AniList (opsional)…") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                prefs.anilistToken = tokenText
                                onNotice(
                                    if (tokenText.isBlank()) {
                                        "Token AniList dihapus dari perangkat."
                                    } else {
                                        "Token AniList tersimpan lokal."
                                    },
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Simpan token") }
                        if (tokenText.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    tokenText = ""
                                    prefs.anilistToken = ""
                                    onNotice("Token AniList dihapus dari perangkat.")
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Hapus token") }
                        }
                    }
                }
            }
            item {
                MoreCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Notifikasi chapter baru", fontWeight = FontWeight.Bold)
                            Text(
                                "Cek judul online favorit saat aplikasi dibuka " +
                                    "(maks 1x per 6 jam) dan tampilkan badge " +
                                    "\"Baru\" + notifikasi. Bukan pemantauan " +
                                    "latar 24 jam.",
                                color = ZenMuted,
                                fontSize = 13.sp,
                            )
                        }
                        Switch(
                            checked = appState.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateState {
                                    it.copy(notificationsEnabled = enabled)
                                }
                                if (enabled && Build.VERSION.SDK_INT >= 33 &&
                                    !hasNotificationPermission(context)
                                ) {
                                    notificationPermission.launch(
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    )
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = !checkingUpdates,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (checkingUpdates) {
                            CircularProgressIndicator(
                                color = ZenAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Cek chapter baru sekarang")
                    }
                }
            }
            item {
                MoreCard {
                    Text("Batasan v1.0", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "• Sumber online adalah modul internal (MangaDex), " +
                            "bukan ekstensi APK terpisah ala Mihon.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                    Text(
                        "• Judul impor Mihon belum bisa dibaca sampai " +
                            "dicocokkan ke sumber online/lokal.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                    Text(
                        "• Notifikasi chapter baru hanya dicek saat aplikasi " +
                            "dibuka atau tombol cek ditekan.",
                        color = ZenMuted,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }

    pendingBackup?.let { backup ->
        AlertDialog(
            onDismissRequest = { pendingBackup = null },
            title = { Text("Impor backup ZenRead") },
            text = {
                Text(
                    "Backup ${backup.exportedAt.ifBlank { "tanpa tanggal" }}: " +
                        "${backup.favorites.size} favorit, " +
                        "${backup.readChapters.size} chapter terbaca, " +
                        "${backup.state.categories.size} kategori, " +
                        "${backup.state.savedComics.size} judul tersimpan.\n\n" +
                        "Gabung: data backup melengkapi data sekarang. " +
                        "Timpa: data sekarang diganti isi backup " +
                        "(token AniList tetap dipertahankan).",
                )
            },
            confirmButton = {
                Button(onClick = { applyBackup(backup, replace = false) }) {
                    Text("Gabung")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { applyBackup(backup, replace = true) }) {
                        Text("Timpa")
                    }
                    TextButton(onClick = { pendingBackup = null }) { Text("Batal") }
                }
            },
        )
    }

    pendingMihon?.let { backup ->
        AlertDialog(
            onDismissRequest = { pendingMihon = null },
            title = { Text("Impor dari Mihon") },
            text = {
                Text(
                    "Ditemukan ${backup.titles.size} judul, " +
                        "${backup.categoryNames.size} kategori, dan " +
                        "${backup.totalReadChapters} chapter terbaca.\n\n" +
                        "Judul masuk Perpustakaan berlabel \"Impor Mihon\" " +
                        "sebagai metadata; untuk membacanya, cocokkan ke " +
                        "MangaDex dari halaman detail judul tersebut.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateState { state ->
                        var next = state
                        backup.categoryNames.forEach { name ->
                            next = addCategory(next, name)
                        }
                        val saved = backup.titles.map { it.toSavedComic() }
                        val assignments = next.assignments.toMutableMap()
                        backup.titles.zip(saved).forEach { (title, comic) ->
                            val ids = title.categoryNames.mapNotNull { name ->
                                next.categories.firstOrNull {
                                    it.name.equals(name, ignoreCase = true)
                                }?.id
                            }.toSet()
                            if (ids.isNotEmpty()) {
                                assignments[comic.id] =
                                    (assignments[comic.id] ?: emptySet()) + ids
                            }
                        }
                        next.copy(
                            savedComics = (saved + next.savedComics)
                                .distinctBy { it.id },
                            assignments = assignments,
                        )
                    }
                    pendingMihon = null
                    onNotice(
                        "${backup.titles.size} judul Mihon diimpor ke Perpustakaan.",
                    )
                }) { Text("Impor") }
            },
            dismissButton = {
                TextButton(onClick = { pendingMihon = null }) { Text("Batal") }
            },
        )
    }

    renameTarget?.let { category ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Ubah nama kategori") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateState { renameCategory(it, category.id, renameText) }
                        renameTarget = null
                    },
                    enabled = renameText.isNotBlank(),
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun MoreCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ZenSurface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}
