package id.zen.zenread.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dialog menetapkan judul ke banyak kategori sekaligus. */
@Composable
fun CategoryAssignDialog(
    categories: List<Category>,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var chosen by remember { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kategori judul ini") },
        text = {
            if (categories.isEmpty()) {
                Text(
                    "Belum ada kategori. Buat kategori dulu di tab Lainnya " +
                        "→ Kategori perpustakaan.",
                    color = ZenMuted,
                )
            } else {
                LazyColumn {
                    items(categories, key = { it.id }) { category ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    chosen = if (category.id in chosen) {
                                        chosen - category.id
                                    } else {
                                        chosen + category.id
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = category.id in chosen,
                                onCheckedChange = { checked ->
                                    chosen = if (checked) {
                                        chosen + category.id
                                    } else {
                                        chosen - category.id
                                    }
                                },
                            )
                            Text(category.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(chosen) }) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        },
    )
}

/** Kartu tautan AniList di detail judul. */
@Composable
fun AniListCard(
    link: AniListLink?,
    hasToken: Boolean,
    onSearch: () -> Unit,
    onUnlink: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ZenSurface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("AniList", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            if (link == null) {
                Text(
                    "Belum tertaut. Tautkan untuk melihat skor dan status " +
                        "AniList judul ini (pencarian tanpa login).",
                    color = ZenMuted,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onSearch) { Text("Cari & tautkan AniList") }
            } else {
                Text(link.title, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        link.score?.let { "Skor $it" },
                        link.status?.let { "Status $it" },
                    ).joinToString(" · ").ifBlank { "Tertaut ke AniList" },
                    color = ZenMuted,
                    fontSize = 13.sp,
                )
                Text(
                    if (hasToken) {
                        "Progres chapter terbaca disinkronkan ke AniList."
                    } else {
                        "Isi token AniList di tab Lainnya untuk sinkron " +
                            "progres otomatis; tanpa token tautan tetap tampil."
                    },
                    color = ZenAmber,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onSearch) { Text("Ganti tautan") }
                    TextButton(onClick = onUnlink) { Text("Lepas tautan") }
                }
            }
        }
    }
}

/** Dialog pencarian AniList (GraphQL publik, tanpa login). */
@Composable
fun AniListSearchDialog(
    initialQuery: String,
    onDismiss: () -> Unit,
    onPick: (AniListEntry) -> Unit,
) {
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<AniListEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun search() {
        loading = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { AniList.search(query) }
            }
            loading = false
            outcome.onSuccess {
                results = it
                if (it.isEmpty()) error = "Tidak ada hasil di AniList untuk kata itu."
            }.onFailure {
                error = it.message ?: "Gagal menghubungi AniList."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tautkan AniList") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Judul manga…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { search() },
                    enabled = !loading && query.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Cari di AniList") }
                if (loading) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = ZenAmber,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Menghubungi AniList…", color = ZenMuted, fontSize = 13.sp)
                    }
                }
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error ?: "", color = ZenAmber, fontSize = 13.sp)
                }
                if (results.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.height(260.dp)) {
                        items(results, key = { it.id }) { entry ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(entry) }
                                    .padding(vertical = 8.dp),
                            ) {
                                Text(
                                    entry.title,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOfNotNull(
                                        entry.score?.let { "Skor $it" },
                                        entry.status,
                                        entry.chapters?.let { "$it chapter" },
                                    ).joinToString(" · "),
                                    color = ZenMuted,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        },
    )
}
