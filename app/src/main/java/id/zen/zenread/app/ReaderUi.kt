package id.zen.zenread.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * Reader ZenRead v0.3: tiga mode (vertikal scroll, horizontal kiri-ke-kanan,
 * horizontal kanan-ke-kiri gaya manga), zoom cubit/ketuk dua kali + pan di
 * mode horizontal, zona ketuk, slider lompat halaman, dan posisi halaman
 * terakhir per chapter yang tersimpan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderScreen(
    comic: Comic,
    chapter: Chapter,
    prefs: Prefs,
    globalMode: ReaderMode,
    onGlobalModeChange: (ReaderMode) -> Unit,
    onBack: () -> Unit,
    onOpenChapter: (Chapter) -> Unit,
    onMarkRead: (Chapter) -> Unit,
) {
    val pageCount = chapter.pageCount.coerceAtLeast(1)
    val chapters = remember(comic.id) { chaptersOf(comic) }
    val chapterIndex = chapters.indexOfFirst { it.key == chapter.key }
    val previous = chapters.getOrNull(chapterIndex - 1)
    val next = chapters.getOrNull(chapterIndex + 1)
    val scope = rememberCoroutineScope()

    var chromeVisible by remember(chapter.key) { mutableStateOf(true) }
    var settingsOpen by remember(chapter.key) { mutableStateOf(false) }
    // Mode per judul mengalahkan global; mengganti mode di reader menyimpan
    // keduanya (per judul + bawaan global untuk judul berikutnya).
    var mode by remember(comic.id) {
        mutableStateOf(prefs.readerModeFor(comic.id) ?: globalMode)
    }
    // Posisi baca: 0 = halaman pertama, pageCount = kartu akhir chapter.
    var currentPosition by remember(chapter.key) {
        mutableIntStateOf(prefs.pagePosition(chapter.key).coerceIn(0, pageCount - 1))
    }
    var pageZoomed by remember(chapter.key, mode) { mutableStateOf(false) }
    var sliderPreview by remember(chapter.key, mode) { mutableStateOf<Float?>(null) }

    // Chapter ditandai terbaca + masuk riwayat begitu dibuka (perilaku v0.2).
    LaunchedEffect(chapter.key) { onMarkRead(chapter) }

    // Simpan posisi halaman terakhir (kartu akhir disimpan sebagai halaman
    // terakhir) supaya chapter yang sama lanjut dari posisi ini.
    LaunchedEffect(currentPosition, chapter.key) {
        prefs.setPagePosition(chapter.key, currentPosition.coerceIn(0, pageCount - 1))
    }

    // State scroll/pager dibuat ulang saat mode/chapter berganti, dimulai
    // dari posisi baca saat ini.
    val listState = remember(mode, chapter.key) {
        LazyListState(firstVisibleItemIndex = currentPosition.coerceIn(0, pageCount))
    }
    val pagerState = rememberPagerState(
        initialPage = pagerIndexForPosition(mode, currentPosition, pageCount),
        pageCount = { pageCount + 1 },
    )
    // PagerState tidak dibuat ulang saat mode/chapter berganti, jadi lompat
    // instan ke posisi baca saat ini; sinkronisasi posisi menunggu lompatan
    // ini selesai supaya indeks lama tidak menimpa posisi.
    var pagerSyncedFor by remember { mutableStateOf<Pair<ReaderMode, String>?>(null) }
    LaunchedEffect(mode, chapter.key) {
        if (mode.isHorizontal) {
            pagerState.scrollToPage(pagerIndexForPosition(mode, currentPosition, pageCount))
        }
        pagerSyncedFor = mode to chapter.key
    }

    // Sinkronkan posisi baca dari scroll vertikal / pager horizontal.
    val verticalIndex by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex }
    }
    LaunchedEffect(verticalIndex, mode, chapter.key) {
        if (mode == ReaderMode.VERTICAL) {
            currentPosition = verticalIndex.coerceIn(0, pageCount)
        }
    }
    LaunchedEffect(pagerState.currentPage, mode, chapter.key, pagerSyncedFor) {
        if (mode.isHorizontal && pagerSyncedFor == mode to chapter.key) {
            currentPosition = positionForPagerIndex(mode, pagerState.currentPage, pageCount)
            pageZoomed = false
        }
    }

    fun goToPosition(position: Int) {
        val target = position.coerceIn(0, pageCount)
        scope.launch {
            if (mode.isHorizontal) {
                pagerState.animateScrollToPage(pagerIndexForPosition(mode, target, pageCount))
            } else {
                listState.animateScrollToItem(target)
            }
        }
    }

    fun onTapAction(action: TapAction) {
        when (action) {
            TapAction.PREVIOUS_PAGE -> goToPosition(currentPosition - 1)
            TapAction.NEXT_PAGE -> goToPosition(currentPosition + 1)
            TapAction.TOGGLE_CHROME -> chromeVisible = !chromeVisible
        }
    }

    fun changeMode(newMode: ReaderMode) {
        mode = newMode
        pageZoomed = false
        prefs.setReaderModeFor(comic.id, newMode)
        onGlobalModeChange(newMode)
    }

    val displayPosition = sliderPreview
        ?.let { positionForSliderValue(mode, it, pageCount) }
        ?: currentPosition
    val displayPage = (displayPosition + 1).coerceAtMost(pageCount)

    Scaffold(
        containerColor = Color(0xFF06181E),
        topBar = {
            if (chromeVisible) {
                Column(Modifier.background(ZenBackground.copy(alpha = 0.95f))) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    comic.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    if (comic.isSample) {
                                        "Chapter ${chapter.number} · ${chapter.title}"
                                    } else {
                                        chapter.title
                                    },
                                    fontSize = 12.sp,
                                    color = ZenMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Kembali ke detail",
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { settingsOpen = !settingsOpen }) {
                                Icon(
                                    Icons.Filled.Settings,
                                    contentDescription = "Pengaturan reader",
                                    tint = if (settingsOpen) ZenAmber else Color.White,
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                        ),
                    )
                    if (settingsOpen) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                "Mode reader (tersimpan untuk judul ini)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            )
                            Spacer(Modifier.height(8.dp))
                            ReaderModeSelector(selected = mode, onSelect = { changeMode(it) })
                            Spacer(Modifier.height(8.dp))
                            Text(
                                when (mode) {
                                    ReaderMode.VERTICAL ->
                                        "Scroll ke bawah untuk lanjut. Ketuk halaman " +
                                            "untuk tampil/sembunyi UI."
                                    ReaderMode.HORIZONTAL_LTR ->
                                        "Geser atau ketuk sisi kanan untuk halaman " +
                                            "berikutnya, sisi kiri untuk sebelumnya. " +
                                            "Cubit / ketuk dua kali untuk zoom."
                                    ReaderMode.HORIZONTAL_RTL ->
                                        "Gaya manga: geser ke kanan atau ketuk sisi " +
                                            "kiri untuk halaman berikutnya. Cubit / " +
                                            "ketuk dua kali untuk zoom."
                                },
                                color = ZenMuted,
                                fontSize = 12.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (chromeVisible) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(ZenBackground.copy(alpha = 0.95f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Halaman $displayPage dari $pageCount",
                            color = ZenMuted,
                            fontSize = 12.sp,
                        )
                        Text(
                            mode.shortLabel,
                            color = ZenAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = sliderPreview
                            ?: sliderValueForPosition(mode, currentPosition, pageCount),
                        onValueChange = { sliderPreview = it },
                        onValueChangeFinished = {
                            sliderPreview?.let {
                                goToPosition(positionForSliderValue(mode, it, pageCount))
                            }
                            sliderPreview = null
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = ZenAmber,
                            activeTrackColor = ZenAmber,
                            inactiveTrackColor = ZenSurfaceVariant,
                        ),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { previous?.let(onOpenChapter) },
                            enabled = previous != null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = null,
                            )
                            Text("Sebelumnya")
                        }
                        Button(
                            onClick = { next?.let(onOpenChapter) },
                            enabled = next != null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Berikutnya")
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (mode == ReaderMode.VERTICAL) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                    items(pageCount, key = { it }) { index ->
                        val pageRef = chapter.pageRefs.getOrNull(index) ?: PageRef.Sample
                        if (pageRef is PageRef.Sample) {
                            ReaderPage(
                                comic = comic,
                                chapter = chapter,
                                page = index + 1,
                                onTap = { chromeVisible = !chromeVisible },
                            )
                        } else {
                            RealReaderPage(
                                pageRef = pageRef,
                                page = index + 1,
                                onTap = { chromeVisible = !chromeVisible },
                            )
                        }
                    }
                    item {
                        ChapterEndCard(
                            chapter = chapter,
                            next = next,
                            onOpenChapter = onOpenChapter,
                        )
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    // Saat halaman ter-zoom, swipe pager mati supaya pan
                    // satu jari tidak bentrok; kembali normal di skala 1x.
                    userScrollEnabled = !pageZoomed,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { pagerIndex ->
                    val position = positionForPagerIndex(mode, pagerIndex, pageCount)
                    if (position >= pageCount) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { chromeVisible = !chromeVisible },
                            contentAlignment = Alignment.Center,
                        ) {
                            ChapterEndCard(
                                chapter = chapter,
                                next = next,
                                onOpenChapter = onOpenChapter,
                            )
                        }
                    } else {
                        ZoomableReaderPage(
                            comic = comic,
                            chapter = chapter,
                            pageIndex = position,
                            mode = mode,
                            isCurrentPage = position == currentPosition,
                            onTapAction = { onTapAction(it) },
                            onZoomChanged = { pageZoomed = it },
                        )
                    }
                }
            }
        }
    }
}

/** Pilihan mode reader, dipakai di panel reader dan tab Lainnya. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderModeSelector(
    selected: ReaderMode,
    onSelect: (ReaderMode) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ReaderMode.entries.forEach { entry ->
            FilterChip(
                selected = entry == selected,
                onClick = { onSelect(entry) },
                label = { Text(entry.shortLabel, fontSize = 12.sp) },
            )
        }
    }
}

/** Kartu akhir chapter, dipakai di semua mode. */
@Composable
private fun ChapterEndCard(
    chapter: Chapter,
    next: Chapter?,
    onOpenChapter: (Chapter) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Akhir: ${chapter.title}",
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (next != null) {
                "Berikutnya: ${next.title}"
            } else {
                "Ini chapter terakhir."
            },
            color = ZenMuted,
        )
        if (next != null) {
            Spacer(Modifier.height(14.dp))
            Button(onClick = { onOpenChapter(next) }) {
                Text("Baca: ${next.title}")
            }
        }
    }
}

/**
 * Satu halaman mode horizontal dengan zoom: cubit dua jari (1x–4x), pan
 * satu jari saat ter-zoom, ketuk dua kali zoom masuk/keluar di titik ketuk,
 * dan zona ketuk kiri/tengah/kanan. Zoom reset saat halaman berganti.
 * Detektor transformasi hanya mengonsumsi sentuhan dua jari atau pan saat
 * ter-zoom, jadi swipe pager dan ketukan biasa tidak tertelan.
 */
@Composable
private fun ZoomableReaderPage(
    comic: Comic,
    chapter: Chapter,
    pageIndex: Int,
    mode: ReaderMode,
    isCurrentPage: Boolean,
    onTapAction: (TapAction) -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    val scale = remember(chapter.key, pageIndex) { mutableFloatStateOf(MIN_ZOOM) }
    val offsetX = remember(chapter.key, pageIndex) { mutableFloatStateOf(0f) }
    val offsetY = remember(chapter.key, pageIndex) { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    // Zoom reset saat halaman tidak lagi aktif.
    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && isZoomed(scale.floatValue)) {
            scale.floatValue = MIN_ZOOM
            offsetX.floatValue = 0f
            offsetY.floatValue = 0f
            onZoomChanged(false)
        }
    }

    fun setZoom(newScale: Float, newOffsetX: Float, newOffsetY: Float) {
        scale.floatValue = newScale
        offsetX.floatValue = newOffsetX
        offsetY.floatValue = newOffsetY
        onZoomChanged(isZoomed(newScale))
    }

    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(chapter.key, pageIndex) {
                detectTapGestures(
                    onDoubleTap = { tap ->
                        val target = doubleTapTargetZoom(scale.floatValue)
                        if (target <= MIN_ZOOM) {
                            setZoom(MIN_ZOOM, 0f, 0f)
                        } else {
                            val (ox, oy) = zoomOffsetForPoint(
                                tap.x, tap.y,
                                containerSize.width.toFloat(),
                                containerSize.height.toFloat(),
                                target,
                            )
                            setZoom(target, ox, oy)
                        }
                    },
                    onTap = { tap ->
                        val width = containerSize.width.toFloat().coerceAtLeast(1f)
                        val action = tapActionFor(mode, tap.x / width)
                        // Saat ter-zoom, ketuk sisi tidak memindah halaman
                        // (menghindari lompat tak sengaja); tengah tetap UI.
                        if (!isZoomed(scale.floatValue) ||
                            action == TapAction.TOGGLE_CHROME
                        ) {
                            onTapAction(action)
                        }
                    },
                )
            }
            .pointerInput(chapter.key, pageIndex, "pinch-pan") {
                awaitPointerEventScope {
                    var previousCentroid: Offset? = null
                    var previousSpan = 0f
                    var previousSingle: Offset? = null
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        val width = containerSize.width.toFloat()
                        val height = containerSize.height.toFloat()
                        when {
                            pressed.size >= 2 -> {
                                val centroid = Offset(
                                    pressed.map { it.position.x }.average().toFloat(),
                                    pressed.map { it.position.y }.average().toFloat(),
                                )
                                val span = pressed.map {
                                    hypot(
                                        it.position.x - centroid.x,
                                        it.position.y - centroid.y,
                                    )
                                }.average().toFloat() * 2f
                                val prevCentroid = previousCentroid
                                if (prevCentroid != null && previousSpan > 0f && span > 0f) {
                                    val (newScale, newOx, newOy) = applyPinchPan(
                                        scale = scale.floatValue,
                                        offsetX = offsetX.floatValue,
                                        offsetY = offsetY.floatValue,
                                        centroidX = centroid.x,
                                        centroidY = centroid.y,
                                        panX = centroid.x - prevCentroid.x,
                                        panY = centroid.y - prevCentroid.y,
                                        zoomChange = span / previousSpan,
                                        width = width,
                                        height = height,
                                    )
                                    setZoom(newScale, newOx, newOy)
                                    pressed.forEach { it.consume() }
                                }
                                previousCentroid = centroid
                                previousSpan = span
                                previousSingle = null
                            }
                            pressed.size == 1 && isZoomed(scale.floatValue) -> {
                                val position = pressed[0].position
                                val prev = previousSingle
                                if (prev != null) {
                                    val (newScale, newOx, newOy) = applyPinchPan(
                                        scale = scale.floatValue,
                                        offsetX = offsetX.floatValue,
                                        offsetY = offsetY.floatValue,
                                        centroidX = position.x,
                                        centroidY = position.y,
                                        panX = position.x - prev.x,
                                        panY = position.y - prev.y,
                                        zoomChange = 1f,
                                        width = width,
                                        height = height,
                                    )
                                    setZoom(newScale, newOx, newOy)
                                    pressed[0].consume()
                                }
                                previousSingle = position
                                previousCentroid = null
                                previousSpan = 0f
                            }
                            else -> {
                                previousCentroid = null
                                previousSpan = 0f
                                previousSingle = null
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.floatValue
                    scaleY = scale.floatValue
                    translationX = offsetX.floatValue
                    translationY = offsetY.floatValue
                },
            contentAlignment = Alignment.Center,
        ) {
            val pageRef = chapter.pageRefs.getOrNull(pageIndex) ?: PageRef.Sample
            if (pageRef is PageRef.Sample) {
                ReaderPage(
                    comic = comic,
                    chapter = chapter,
                    page = pageIndex + 1,
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(0.68f),
                )
            } else {
                RealReaderPage(
                    pageRef = pageRef,
                    page = pageIndex + 1,
                    modifier = Modifier.fillMaxSize(),
                    horizontal = true,
                )
            }
        }
    }
}
