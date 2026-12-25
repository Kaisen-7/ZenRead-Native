package id.zen.zenread.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uji logika murni reader v0.3: zona ketuk, zoom/pan, pager RTL, slider. */
class ReaderLogicTest {

    @Test
    fun tapZonesFollowModeDirection() {
        // Vertikal: ketuk di mana saja tampil/sembunyi UI.
        assertEquals(TapAction.TOGGLE_CHROME, tapActionFor(ReaderMode.VERTICAL, 0.05f))
        assertEquals(TapAction.TOGGLE_CHROME, tapActionFor(ReaderMode.VERTICAL, 0.5f))
        assertEquals(TapAction.TOGGLE_CHROME, tapActionFor(ReaderMode.VERTICAL, 0.95f))
        // LTR: kiri sebelumnya, tengah UI, kanan berikutnya.
        assertEquals(TapAction.PREVIOUS_PAGE, tapActionFor(ReaderMode.HORIZONTAL_LTR, 0.1f))
        assertEquals(TapAction.TOGGLE_CHROME, tapActionFor(ReaderMode.HORIZONTAL_LTR, 0.5f))
        assertEquals(TapAction.NEXT_PAGE, tapActionFor(ReaderMode.HORIZONTAL_LTR, 0.9f))
        // RTL manga: kiri berikutnya, tengah UI, kanan sebelumnya.
        assertEquals(TapAction.NEXT_PAGE, tapActionFor(ReaderMode.HORIZONTAL_RTL, 0.1f))
        assertEquals(TapAction.TOGGLE_CHROME, tapActionFor(ReaderMode.HORIZONTAL_RTL, 0.5f))
        assertEquals(TapAction.PREVIOUS_PAGE, tapActionFor(ReaderMode.HORIZONTAL_RTL, 0.9f))
        // Di luar rentang tetap aman.
        assertEquals(TapAction.PREVIOUS_PAGE, tapActionFor(ReaderMode.HORIZONTAL_LTR, -1f))
        assertEquals(TapAction.NEXT_PAGE, tapActionFor(ReaderMode.HORIZONTAL_LTR, 2f))
    }

    @Test
    fun zoomClampedAndDoubleTapToggles() {
        assertEquals(1f, clampZoom(0.5f), 0.001f)
        assertEquals(4f, clampZoom(9f), 0.001f)
        assertEquals(2.5f, clampZoom(2.5f), 0.001f)
        assertEquals(DOUBLE_TAP_ZOOM, doubleTapTargetZoom(1f), 0.001f)
        assertEquals(1f, doubleTapTargetZoom(2f), 0.001f)
        assertEquals(1f, doubleTapTargetZoom(4f), 0.001f)
        assertFalse(isZoomed(1f))
        assertTrue(isZoomed(1.5f))
    }

    @Test
    fun panOffsetClampedSoPageStaysOnScreen() {
        // Skala 1: tidak boleh ada offset.
        assertEquals(0f to 0f, clampPanOffset(500f, -500f, 1000f, 2000f, 1f))
        // Skala 2 pada kontainer 1000x2000: maks offset 500 x 1000.
        assertEquals(500f to -1000f, clampPanOffset(900f, -1500f, 1000f, 2000f, 2f))
        assertEquals(-500f to 1000f, clampPanOffset(-900f, 1500f, 1000f, 2000f, 2f))
        // Di dalam batas tidak berubah.
        assertEquals(120f to -80f, clampPanOffset(120f, -80f, 1000f, 2000f, 2f))
    }

    @Test
    fun pinchZoomKeepsWithinBoundsAndResetsAtOne() {
        // Cubit membesar dari 1x di tengah: skala naik, offset tetap nol.
        val (scale, ox, oy) = applyPinchPan(
            scale = 1f, offsetX = 0f, offsetY = 0f,
            centroidX = 500f, centroidY = 1000f,
            panX = 0f, panY = 0f, zoomChange = 2f,
            width = 1000f, height = 2000f,
        )
        assertEquals(2f, scale, 0.001f)
        assertEquals(0f, ox, 0.001f)
        assertEquals(0f, oy, 0.001f)
        // Pan berlebihan saat ter-zoom di-clamp.
        val (_, clampedX, clampedY) = applyPinchPan(
            scale = 2f, offsetX = 0f, offsetY = 0f,
            centroidX = 500f, centroidY = 1000f,
            panX = 5000f, panY = -5000f, zoomChange = 1f,
            width = 1000f, height = 2000f,
        )
        assertEquals(500f, clampedX, 0.001f)
        assertEquals(-1000f, clampedY, 0.001f)
        // Cubit mengecil sampai 1x: offset direset.
        val (resetScale, resetX, resetY) = applyPinchPan(
            scale = 1.5f, offsetX = 100f, offsetY = 100f,
            centroidX = 500f, centroidY = 1000f,
            panX = 0f, panY = 0f, zoomChange = 0.5f,
            width = 1000f, height = 2000f,
        )
        assertEquals(1f, resetScale, 0.001f)
        assertEquals(0f, resetX, 0.001f)
        assertEquals(0f, resetY, 0.001f)
        // Zoom tidak melewati 4x.
        val (maxScale, _, _) = applyPinchPan(
            scale = 3f, offsetX = 0f, offsetY = 0f,
            centroidX = 500f, centroidY = 1000f,
            panX = 0f, panY = 0f, zoomChange = 3f,
            width = 1000f, height = 2000f,
        )
        assertEquals(4f, maxScale, 0.001f)
    }

    @Test
    fun doubleTapOffsetKeepsTappedPoint() {
        // Ketuk tepat di tengah: offset nol.
        assertEquals(0f to 0f, zoomOffsetForPoint(500f, 1000f, 1000f, 2000f, 2f))
        // Ketuk kuadran kanan atas: halaman bergeser kiri/bawah ter-clamp.
        val (ox, oy) = zoomOffsetForPoint(750f, 500f, 1000f, 2000f, 2f)
        assertEquals(-250f, ox, 0.001f)
        assertEquals(500f, oy, 0.001f)
    }

    @Test
    fun pagerIndexReversedOnlyForRtl() {
        val pages = 10 // posisi 0..10 (10 = kartu akhir)
        for (pos in 0..pages) {
            assertEquals(pos, pagerIndexForPosition(ReaderMode.HORIZONTAL_LTR, pos, pages))
            assertEquals(pos, pagerIndexForPosition(ReaderMode.VERTICAL, pos, pages))
            assertEquals(pages - pos, pagerIndexForPosition(ReaderMode.HORIZONTAL_RTL, pos, pages))
            // Bolak-balik konsisten.
            assertEquals(
                pos,
                positionForPagerIndex(
                    ReaderMode.HORIZONTAL_RTL,
                    pagerIndexForPosition(ReaderMode.HORIZONTAL_RTL, pos, pages),
                    pages,
                ),
            )
        }
        // Halaman pertama RTL ada di indeks pager terakhir, kartu akhir di 0.
        assertEquals(10, pagerIndexForPosition(ReaderMode.HORIZONTAL_RTL, 0, pages))
        assertEquals(0, pagerIndexForPosition(ReaderMode.HORIZONTAL_RTL, 10, pages))
    }

    @Test
    fun sliderFollowsReadingDirection() {
        val pages = 11
        // LTR: awal di kiri slider, akhir di kanan.
        assertEquals(0f, sliderValueForPosition(ReaderMode.HORIZONTAL_LTR, 0, pages), 0.001f)
        assertEquals(1f, sliderValueForPosition(ReaderMode.HORIZONTAL_LTR, 10, pages), 0.001f)
        assertEquals(0, positionForSliderValue(ReaderMode.HORIZONTAL_LTR, 0f, pages))
        assertEquals(10, positionForSliderValue(ReaderMode.HORIZONTAL_LTR, 1f, pages))
        assertEquals(5, positionForSliderValue(ReaderMode.HORIZONTAL_LTR, 0.5f, pages))
        // RTL: awal di kanan slider, akhir di kiri.
        assertEquals(1f, sliderValueForPosition(ReaderMode.HORIZONTAL_RTL, 0, pages), 0.001f)
        assertEquals(0f, sliderValueForPosition(ReaderMode.HORIZONTAL_RTL, 10, pages), 0.001f)
        assertEquals(0, positionForSliderValue(ReaderMode.HORIZONTAL_RTL, 1f, pages))
        assertEquals(10, positionForSliderValue(ReaderMode.HORIZONTAL_RTL, 0f, pages))
        assertEquals(5, positionForSliderValue(ReaderMode.HORIZONTAL_RTL, 0.5f, pages))
        // Bolak-balik konsisten untuk semua halaman di kedua arah.
        for (mode in listOf(ReaderMode.HORIZONTAL_LTR, ReaderMode.HORIZONTAL_RTL, ReaderMode.VERTICAL)) {
            for (page in 0 until pages) {
                assertEquals(
                    page,
                    positionForSliderValue(mode, sliderValueForPosition(mode, page, pages), pages),
                )
            }
        }
        // Chapter satu halaman tidak membagi nol.
        assertEquals(0, positionForSliderValue(ReaderMode.HORIZONTAL_RTL, 0.3f, 1))
    }
}
