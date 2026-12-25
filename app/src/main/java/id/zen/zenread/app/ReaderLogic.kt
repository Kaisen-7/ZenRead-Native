package id.zen.zenread.app

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Logika murni reader ZenRead v0.3: mode baca, zona ketuk, zoom/pan,
 * pemetaan indeks pager, dan slider halaman. Dipisah dari Compose supaya
 * bisa diuji dengan unit test JVM.
 */

/** Mode baca reader. */
enum class ReaderMode(val label: String, val shortLabel: String) {
    VERTICAL("Vertikal (scroll)", "Vertikal"),
    HORIZONTAL_LTR("Horizontal kiri ke kanan", "Kiri → kanan"),
    HORIZONTAL_RTL("Horizontal kanan ke kiri (manga)", "Kanan → kiri"),
    ;

    val isHorizontal: Boolean get() = this != VERTICAL
    val isRtl: Boolean get() = this == HORIZONTAL_RTL

    companion object {
        fun fromName(name: String?): ReaderMode =
            entries.firstOrNull { it.name == name } ?: VERTICAL
    }
}

/** Aksi dari ketukan satu jari di reader. */
enum class TapAction { PREVIOUS_PAGE, NEXT_PAGE, TOGGLE_CHROME }

/**
 * Petakan posisi ketuk horizontal (0 = tepi kiri, 1 = tepi kanan) ke aksi.
 * Mode vertikal: ketuk di mana saja tampil/sembunyi UI (perilaku v0.2).
 * Horizontal LTR: kiri = sebelumnya, kanan = berikutnya.
 * Horizontal RTL (manga): kiri = berikutnya, kanan = sebelumnya.
 * Zona tengah (30%–70%) selalu tampil/sembunyi UI.
 */
fun tapActionFor(mode: ReaderMode, xFraction: Float): TapAction {
    if (!mode.isHorizontal) return TapAction.TOGGLE_CHROME
    val x = xFraction.coerceIn(0f, 1f)
    return when {
        x < 0.3f -> if (mode.isRtl) TapAction.NEXT_PAGE else TapAction.PREVIOUS_PAGE
        x > 0.7f -> if (mode.isRtl) TapAction.PREVIOUS_PAGE else TapAction.NEXT_PAGE
        else -> TapAction.TOGGLE_CHROME
    }
}

const val MIN_ZOOM = 1f
const val MAX_ZOOM = 4f
const val DOUBLE_TAP_ZOOM = 2f

/** Batasi skala zoom ke rentang yang didukung. */
fun clampZoom(scale: Float): Float = scale.coerceIn(MIN_ZOOM, MAX_ZOOM)

/** Skala tujuan ketuk dua kali: dari 1x masuk, dari ter-zoom kembali 1x. */
fun doubleTapTargetZoom(currentScale: Float): Float =
    if (currentScale > MIN_ZOOM + 0.05f) MIN_ZOOM else DOUBLE_TAP_ZOOM

/**
 * Batasi offset pan (translasi) supaya halaman ter-zoom tidak hilang dari
 * layar. Halaman dianggap memenuhi kontainer [width] x [height] pada skala
 * 1 dengan origin transformasi di tengah, jadi offset maksimum adalah
 * setengah kelebihan ukuran hasil zoom di tiap sumbu.
 */
fun clampPanOffset(
    offsetX: Float,
    offsetY: Float,
    width: Float,
    height: Float,
    scale: Float,
): Pair<Float, Float> {
    val s = clampZoom(scale)
    val maxX = (width * (s - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (height * (s - 1f) / 2f).coerceAtLeast(0f)
    // + 0f menormalkan -0.0 menjadi 0.0.
    return offsetX.coerceIn(-maxX, maxX) + 0f to offsetY.coerceIn(-maxY, maxY) + 0f
}

/**
 * Offset pan agar titik ketuk tetap di tempatnya setelah zoom ke [scale],
 * dengan origin transformasi di tengah kontainer. Hasilnya sudah di-clamp.
 */
fun zoomOffsetForPoint(
    tapX: Float,
    tapY: Float,
    width: Float,
    height: Float,
    scale: Float,
): Pair<Float, Float> {
    val s = clampZoom(scale)
    val offsetX = (tapX - width / 2f) * (1f - s)
    val offsetY = (tapY - height / 2f) * (1f - s)
    return clampPanOffset(offsetX, offsetY, width, height, s)
}

/**
 * Terapkan perubahan pinch/pan pada transformasi zoom saat ini.
 * [centroidX]/[centroidY] titik tengah cubit, [panX]/[panY] geseran jari,
 * [zoomChange] faktor perubahan jarak cubit. Mengembalikan
 * (skala baru, offsetX baru, offsetY baru) yang sudah di-clamp; skala 1
 * selalu menghasilkan offset nol.
 */
fun applyPinchPan(
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    centroidX: Float,
    centroidY: Float,
    panX: Float,
    panY: Float,
    zoomChange: Float,
    width: Float,
    height: Float,
): Triple<Float, Float, Float> {
    val newScale = clampZoom(scale * zoomChange)
    if (newScale <= MIN_ZOOM + 0.001f) return Triple(MIN_ZOOM, 0f, 0f)
    val appliedZoom = if (scale > 0f) newScale / scale else 1f
    // Titik di bawah centroid dipertahankan sebisa mungkin, lalu ditambah pan.
    val newOffsetX = offsetX * appliedZoom +
        (centroidX - width / 2f) * (1f - appliedZoom) + panX
    val newOffsetY = offsetY * appliedZoom +
        (centroidY - height / 2f) * (1f - appliedZoom) + panY
    val (clampedX, clampedY) = clampPanOffset(newOffsetX, newOffsetY, width, height, newScale)
    return Triple(newScale, clampedX, clampedY)
}

/**
 * Pemetaan posisi baca (0 = halaman pertama, [pageCount] = kartu akhir
 * chapter) ke indeks pager. RTL membalik urutan indeks supaya halaman
 * berikutnya berada di sisi kiri: geser ke kanan / ketuk kiri maju,
 * seperti manga. LTR dan vertikal memakai indeks apa adanya.
 */
fun pagerIndexForPosition(mode: ReaderMode, position: Int, pageCount: Int): Int {
    val total = pageCount + 1 // halaman + kartu akhir chapter
    val pos = position.coerceIn(0, pageCount)
    return if (mode.isRtl) total - 1 - pos else pos
}

/** Kebalikan [pagerIndexForPosition]. */
fun positionForPagerIndex(mode: ReaderMode, pagerIndex: Int, pageCount: Int): Int {
    val total = pageCount + 1
    val index = pagerIndex.coerceIn(0, total - 1)
    return if (mode.isRtl) total - 1 - index else index
}

/**
 * Nilai slider (0..1) untuk posisi halaman. LTR: kiri = awal, kanan =
 * akhir. RTL: kanan = awal, kiri = akhir, mengikuti arah baca manga.
 * Posisi kartu akhir chapter diperlakukan sebagai halaman terakhir.
 */
fun sliderValueForPosition(mode: ReaderMode, position: Int, pageCount: Int): Float {
    if (pageCount <= 1) return if (mode.isRtl) 1f else 0f
    val page = position.coerceIn(0, pageCount - 1)
    val fraction = page.toFloat() / (pageCount - 1).toFloat()
    return if (mode.isRtl) 1f - fraction else fraction
}

/** Kebalikan [sliderValueForPosition]: halaman tujuan dari nilai slider. */
fun positionForSliderValue(mode: ReaderMode, value: Float, pageCount: Int): Int {
    if (pageCount <= 1) return 0
    val fraction = if (mode.isRtl) 1f - value.coerceIn(0f, 1f) else value.coerceIn(0f, 1f)
    return (fraction * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
}

/** Apakah dua skala zoom dianggap sama (untuk menentukan status ter-zoom). */
fun isZoomed(scale: Float): Boolean = abs(scale - MIN_ZOOM) > 0.01f
