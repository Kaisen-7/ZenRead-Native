package id.zen.zenread.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Cek chapter baru untuk judul online favorit (v1.0).
 *
 * Pengecekan berjalan manual (tombol) atau otomatis saat aplikasi dibuka,
 * dibatasi maks 1x per 6 jam. Ini BUKAN pemantauan latar 24 jam: tidak
 * ada worker yang berjalan saat aplikasi tertutup.
 */
const val UPDATE_CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000

fun shouldAutoCheckUpdates(
    notificationsEnabled: Boolean,
    lastCheck: Long,
    now: Long,
): Boolean = notificationsEnabled && now - lastCheck >= UPDATE_CHECK_INTERVAL_MS

data class UpdateResult(
    val state: AppState,
    /** Judul yang baru ketahuan punya chapter baru. */
    val updatedTitles: List<Pair<Comic, Chapter>>,
    val checkedCount: Int,
    val errorCount: Int,
)

/**
 * Bandingkan chapter terbaru tiap judul online favorit dengan yang sudah
 * diketahui. Judul yang pertama kali dicek hanya dicatat (tidak dianggap
 * "baru"). Kerja jaringan — panggil dari background thread.
 */
fun checkForUpdates(
    state: AppState,
    favoriteOnlineComics: List<Comic>,
    now: Long,
): UpdateResult {
    var known = state.knownLatestChapter
    var badges = state.newChapterBadges
    var saved = state.savedComics
    val updated = mutableListOf<Pair<Comic, Chapter>>()
    var errors = 0
    for (comic in favoriteOnlineComics) {
        val source = SourceRegistry.byId(comic.sourceId) ?: continue
        val fresh = runCatching { source.detail(comic) }.getOrNull()
        if (fresh == null) {
            errors++
            continue
        }
        val latest = chaptersOf(fresh).maxByOrNull {
            it.numberLabel?.toDoubleOrNull() ?: it.number.toDouble()
        } ?: continue
        val previousKnown = known[comic.id]
        if (previousKnown != null && previousKnown != latest.key) {
            badges = badges + comic.id
            updated += fresh to latest
        }
        known = known + (comic.id to latest.key)
        // Segarkan metadata tersimpan supaya daftar chapter ikut terbaru.
        saved = saved.map { if (it.id == comic.id) SavedComic.fromComic(fresh) else it }
    }
    return UpdateResult(
        state = state.copy(
            knownLatestChapter = known,
            newChapterBadges = badges,
            savedComics = saved,
            lastUpdateCheck = now,
        ),
        updatedTitles = updated,
        checkedCount = favoriteOnlineComics.size,
        errorCount = errors,
    )
}

private const val CHANNEL_ID = "zenread_chapter_baru"

fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

/** Tampilkan notifikasi chapter baru (bila izin diberikan). */
fun notifyNewChapters(context: Context, updated: List<Pair<Comic, Chapter>>) {
    if (updated.isEmpty() || !hasNotificationPermission(context)) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Chapter baru",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Chapter baru untuk judul online favorit" },
        )
    }
    val text = if (updated.size == 1) {
        val (comic, chapter) = updated.first()
        "${comic.title}: ${chapter.title} sudah terbit."
    } else {
        "${updated.size} judul favorit punya chapter baru: " +
            updated.joinToString(", ") { it.first.title }
    }
    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_notify_chat)
        .setContentTitle("Chapter baru di ZenRead")
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setAutoCancel(true)
        .build()
    runCatching {
        NotificationManagerCompat.from(context)
            .notify(1001, notification)
    }
}
