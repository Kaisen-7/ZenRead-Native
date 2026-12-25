package id.zen.zenread.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Repo ekstensi ala Mihon (v1.1): index.pb adalah gzip protobuf berisi
 * daftar ekstensi yang tersedia untuk diunduh + dipasang lewat installer
 * sistem. Repo bawaan Keiyoushi atas pilihan Master; pengguna bisa
 * menambah repo lain.
 *
 * Keamanan: fingerprint kunci penandatangan repo ditampilkan dan
 * diingat pertama kali dipercaya; bila berubah, pengguna diperingatkan.
 * Tanda tangan APK yang diunduh diverifikasi terhadap fingerprint repo
 * sebelum installer dibuka. Pemasangan tidak pernah diam-diam —
 * installer sistem selalu meminta konfirmasi pengguna.
 */
data class ExtensionRepo(
    val url: String,
    /** Fingerprint SHA-256 (hex) yang pertama kali dipercaya pengguna. */
    val trustedFingerprint: String? = null,
) {
    companion object {
        val KEIYOUSHI = ExtensionRepo(
            "https://github.com/keiyoushi/extensions/raw/repo/index.pb",
        )
    }
}

data class RepoSource(
    val id: Long,
    val name: String,
    val language: String,
    val baseUrl: String,
)

data class RepoExtension(
    val name: String,
    val pkgName: String,
    val apkUrl: String,
    val iconUrl: String?,
    val libVersion: String,
    val versionCode: Long,
    val versionName: String,
    /** 0 aman, 1 campuran, 2 NSFW. */
    val contentWarning: Int,
    val sources: List<RepoSource>,
) {
    val nsfw: Boolean get() = contentWarning >= 2
    val languages: Set<String> get() = sources.map { it.language }.toSet()
}

data class RepoIndex(
    val name: String,
    val shortName: String,
    val fingerprint: String,
    val website: String?,
    val extensions: List<RepoExtension>,
)

// ---- Parser index.pb (murni, teruji unit test) ----

private typealias ProtoFields = List<Pair<Int, ProtoValue>>

private fun ProtoFields.str(field: Int): String? =
    firstOrNull { it.first == field }
        ?.let { (it.second as? ProtoValue.Bytes)?.value?.toString(Charsets.UTF_8) }

private fun ProtoFields.long(field: Int): Long? =
    firstOrNull { it.first == field }
        ?.let { (it.second as? ProtoValue.Varint)?.value }

private fun ProtoFields.messages(field: Int): List<ProtoFields> =
    filter { it.first == field }
        .mapNotNull { (it.second as? ProtoValue.Bytes)?.value }
        .map { ProtoReader(it).readAllFields() }

private fun parseRepoExtension(fields: ProtoFields): RepoExtension? {
    val pkg = fields.str(2)?.ifBlank { null } ?: return null
    val resources = fields.messages(3).firstOrNull()
    val sources = fields.messages(8).map { source ->
        RepoSource(
            id = source.long(1) ?: 0L,
            name = source.str(2).orEmpty(),
            language = source.str(3).orEmpty(),
            baseUrl = source.str(4).orEmpty(),
        )
    }
    return RepoExtension(
        name = fields.str(1).orEmpty().ifBlank { pkg },
        pkgName = pkg,
        apkUrl = resources?.str(1).orEmpty(),
        iconUrl = resources?.str(2),
        libVersion = fields.str(4).orEmpty(),
        versionCode = fields.long(5) ?: 0L,
        versionName = fields.str(6).orEmpty(),
        contentWarning = (fields.long(7) ?: 0L).toInt(),
        sources = sources,
    )
}

/**
 * Parse index.pb (gzip protobuf). Struktur: 1 nama repo, 2 nama singkat,
 * 3 fingerprint, 4 tautan (1 website), 101 daftar ekstensi (subfield 1
 * berulang). Per ekstensi: 1 nama, 2 package, 3 resources (1 APK, 2 ikon),
 * 4 libVersion, 5 versionCode, 6 versionName, 7 contentWarning,
 * 8 sumber berulang (1 id, 2 nama, 3 bahasa, 4 baseUrl).
 */
fun parseExtensionRepoIndex(bytes: ByteArray): RepoIndex {
    val raw = if (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
    } else {
        bytes
    }
    val root = ProtoReader(raw).readAllFields()
    val extensions = mutableListOf<RepoExtension>()
    for (container in root.messages(101)) {
        val nested = container.messages(1)
            .mapNotNull { parseRepoExtension(it) }
        if (nested.isNotEmpty()) {
            extensions += nested
        } else {
            parseRepoExtension(container)?.let { extensions += it }
        }
    }
    return RepoIndex(
        name = root.str(1).orEmpty().ifBlank { "Repo ekstensi" },
        shortName = root.str(2).orEmpty(),
        fingerprint = root.str(3).orEmpty().lowercase().replace(":", ""),
        website = root.messages(4).firstOrNull()?.str(1),
        extensions = extensions,
    )
}

// ---- Ambil + cache index ----

private fun repoCacheFile(context: Context, url: String): File {
    val dir = File(context.filesDir, "extension-repos").apply { mkdirs() }
    return File(dir, sha256Hex(url).take(24) + ".pb")
}

data class CachedRepoIndex(val index: RepoIndex, val fetchedAt: Long)

/** Index dari cache lokal (offline), null bila belum pernah diambil. */
fun cachedRepoIndex(context: Context, url: String): CachedRepoIndex? {
    val file = repoCacheFile(context, url)
    if (!file.exists() || file.length() == 0L) return null
    val index = runCatching { parseExtensionRepoIndex(file.readBytes()) }.getOrNull()
        ?: return null
    return CachedRepoIndex(index, file.lastModified())
}

/** Unduh index terbaru, simpan ke cache, lalu parse. Kerja jaringan. */
fun fetchRepoIndex(context: Context, url: String): CachedRepoIndex {
    val target = repoCacheFile(context, url)
    val tmp = File(target.parentFile, target.name + ".tmp")
    Net.downloadToFile(url, tmp)
    val index = try {
        parseExtensionRepoIndex(tmp.readBytes())
    } catch (e: Exception) {
        tmp.delete()
        throw NetworkException(
            "Index repo tidak bisa dibaca: ${e.message ?: "format tidak dikenal"}",
        )
    }
    if (!tmp.renameTo(target)) {
        tmp.copyTo(target, overwrite = true)
        tmp.delete()
    }
    target.setLastModified(System.currentTimeMillis())
    return CachedRepoIndex(index, target.lastModified())
}

// ---- Verifikasi tanda tangan + pasang ----

/** Fingerprint SHA-256 sertifikat penandatangan APK, hex huruf kecil. */
fun apkSigningFingerprint(context: Context, apkFile: File): String? {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        @Suppress("DEPRECATION")
        PackageManager.GET_SIGNATURES
    }
    val info = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return null
    val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val signing = info.signingInfo ?: return null
        if (signing.hasMultipleSigners()) {
            signing.apkContentsSigners
        } else {
            signing.signingCertificateHistory
        }
    } else {
        @Suppress("DEPRECATION")
        info.signatures
    } ?: return null
    val first = signatures.firstOrNull() ?: return null
    return MessageDigest.getInstance("SHA-256").digest(first.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

fun fingerprintMatches(apkFingerprint: String?, repoFingerprint: String): Boolean {
    if (repoFingerprint.isBlank()) return true
    if (apkFingerprint.isNullOrBlank()) return false
    return apkFingerprint.lowercase().replace(":", "") ==
        repoFingerprint.lowercase().replace(":", "")
}

/**
 * Unduh APK ekstensi ke cache, verifikasi tanda tangannya terhadap
 * fingerprint repo, lalu kembalikan intent installer sistem.
 * Melempar NetworkException bila unduhan/verifikasi gagal.
 * Kerja jaringan — panggil dari background thread.
 */
fun prepareExtensionInstall(
    context: Context,
    extension: RepoExtension,
    repoFingerprint: String,
): Intent {
    require(extension.apkUrl.isNotBlank()) { "Repo tidak memberi URL APK ekstensi ini." }
    val dir = File(context.cacheDir, "extension-apks").apply { mkdirs() }
    val apk = File(dir, extension.pkgName + ".apk")
    Net.downloadToFile(extension.apkUrl, apk)
    val fingerprint = apkSigningFingerprint(context, apk)
    if (!fingerprintMatches(fingerprint, repoFingerprint)) {
        apk.delete()
        throw NetworkException(
            "Tanda tangan APK ${extension.name} tidak cocok dengan fingerprint repo. " +
                "Pemasangan dibatalkan demi keamanan.",
        )
    }
    val uri = FileProvider.getUriForFile(
        context, "id.zen.zenread.native.fileprovider", apk,
    )
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** true bila ZenRead diizinkan memasang aplikasi dari sumber ini. */
fun canInstallPackages(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
        context.packageManager.canRequestPackageInstalls()

/** Intent ke pengaturan izin pasang aplikasi untuk ZenRead. */
fun unknownSourcesSettingsIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:" + context.packageName),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
