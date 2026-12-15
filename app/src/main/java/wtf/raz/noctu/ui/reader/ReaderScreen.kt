package wtf.raz.noctu.ui.reader

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.prefs.AppPreferences
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.core.prefs.resolvedTheme
import wtf.raz.noctu.kosync.KoSyncCoordinator.PullOutcome
import wtf.raz.noctu.kosync.SyncConflictPrompt
import wtf.raz.noctu.renderer.PageElement
import wtf.raz.noctu.renderer.PageHitTester
import wtf.raz.noctu.renderer.TapAction
import wtf.raz.noctu.renderer.TapZoneMapper
import wtf.raz.noctu.renderer.ViewportSpec
import wtf.raz.noctu.ui.components.StatusLine
import wtf.raz.noctu.ui.theme.NoctuTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fullscreen OLED Reader screen supporting native pagination, dim Status Line,
 * thumb-first Tap Zones, volume keys, left-edge Extra-Dim brightness, and sheets/overlays.
 */
@Composable
fun ReaderScreen(
    bookId: String,
    container: AppContainer,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val volumeDispatcher = LocalVolumeKeyDispatcher.current

    val layoutPrefs by container.layoutPreferences.preferences
        .collectAsStateWithLifecycle(initialValue = LayoutPreferences())
    val appPrefsState by container.appPreferences.preferences
        .collectAsStateWithLifecycle(initialValue = null)
    val appPrefs = appPrefsState ?: AppPreferences()
    val latestAutoSync by rememberUpdatedState(appPrefsState?.koSyncAutoSync == true)

    val controller = remember(bookId) {
        ReaderController(bookId = bookId, container = container, scope = scope)
    }
    val state by controller.state.collectAsStateWithLifecycle()

    var navInitialTab by remember { mutableStateOf(NavSheetTab.CONTENTS) }
    var manualSyncRunning by remember(controller) { mutableStateOf(false) }
    var brightnessDragPreview by remember { mutableStateOf<Float?>(null) }
    var isDraggingBrightness by remember { mutableStateOf(false) }
    val brightnessOverride = if (isDraggingBrightness) brightnessDragPreview else appPrefs.brightnessOverride
    var brightnessHudVisible by remember { mutableStateOf(false) }

    val isSystemDark = isSystemInDarkTheme()
    val resolvedTheme = layoutPrefs.resolvedTheme(isSystemDark)
    LaunchedEffect(isSystemDark) {
        controller.updateSystemDark(isSystemDark)
    }

    fun persistBrightness(value: Float?) {
        val clamped = value?.coerceIn(0.01f, 1f)
        brightnessDragPreview = clamped
        scope.launch {
            container.appPreferences.update { it.copy(brightnessOverride = clamped) }
        }
    }

    val sync = container.koSyncCoordinator
    val heldUpload by remember(container, bookId) {
        container.database.syncQueueDao().observeHeld(bookId).distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    var keptHere by remember(controller) { mutableStateOf(false) }

    fun submitAutomaticProgress() {
        if (!latestAutoSync) return
        val book = controller.state.value.book ?: return
        val progress = controller.takeAutoPushIfNeeded() ?: return
        scope.launch(NonCancellable) {
            sync.pushProgress(book, progress.xpointer, progress.percentage)
        }
    }

    suspend fun pullProgress(manual: Boolean) {
        val current = controller.state.value
        val book = current.book ?: return
        val outcome = if (manual) sync.pullFromServer(book, current.estimatedTotalPages)
        else sync.pullOnOpen(book, current.estimatedTotalPages, current.progressPercent)
        when (outcome) {
            is PullOutcome.AutoJump -> {
                controller.jumpToRemoteProgress(outcome.percent, outcome.xpointer)
                val pct = (outcome.percent * 100f).roundToInt()
                controller.showSyncNotice("Synced from ${outcome.deviceName} ($pct%)", isError = false)
            }
            is PullOutcome.Conflict -> controller.showSyncConflict(outcome.prompt)
            is PullOutcome.Error -> controller.showSyncNotice(outcome.message, isError = true)
            PullOutcome.NotConfigured -> if (manual) {
                controller.showSyncNotice("Configure a Sync Server in Settings", isError = true)
            }
            PullOutcome.NoRemoteProgress -> if (manual) {
                controller.showSyncNotice("The Sync Server has no Reading Progress for this Book", isError = false)
            }
            PullOutcome.UpToDate -> Unit
        }
    }

    fun runManualSync(action: suspend () -> Unit) {
        if (manualSyncRunning) return
        manualSyncRunning = true
        controller.dismissSyncNotice()
        scope.launch {
            try {
                action()
            } finally {
                manualSyncRunning = false
            }
        }
    }

    suspend fun uploadProgress(prompt: SyncConflictPrompt?) {
        val book = controller.state.value.book ?: return
        val progress = controller.currentKoSyncProgress() ?: return
        val upload = sync.pushProgress(book, progress.xpointer, progress.percentage, explicitlyAuthorized = true, prompt = prompt)
        if (upload.isSuccess) {
            controller.markProgressSubmitted(progress)
            controller.dismissSyncConflict()
            val pct = (progress.percentage * 100f).roundToInt()
            controller.showSyncNotice("Uploaded Reading Progress ($pct%)", isError = false)
        } else {
            controller.showSyncNotice(upload.exceptionOrNull()?.message ?: "Sync upload failed", isError = true)
        }
    }

    DisposableEffect(controller) {
        onDispose {
            submitAutomaticProgress()
            controller.close()
        }
    }

    LaunchedEffect(state.book?.id, appPrefsState?.koSyncAutoSync, heldUpload == true) {
        val loadedPrefs = appPrefsState ?: return@LaunchedEffect
        if (controller.state.value.syncConflict != null || keptHere || manualSyncRunning) return@LaunchedEffect
        if (loadedPrefs.koSyncAutoSync || heldUpload == true) pullProgress(manual = false)
    }

    LaunchedEffect(state.syncNotice) {
        val notice = state.syncNotice ?: return@LaunchedEffect
        if (!notice.isError) {
            delay(2500)
            controller.dismissSyncNotice()
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                controller.flushProgressSyncNow()
                submitAutomaticProgress()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(volumeDispatcher, appPrefs.volumeKeysTurnPages, state.activeSheet) {
        if (volumeDispatcher != null && appPrefs.volumeKeysTurnPages && state.activeSheet == ActiveReaderSheet.NONE) {
            volumeDispatcher.listener = { isDown ->
                if (isDown) controller.nextPage() else controller.prevPage()
                true
            }
        } else {
            volumeDispatcher?.listener = null
        }
        onDispose {
            volumeDispatcher?.listener = null
        }
    }

    LaunchedEffect(brightnessHudVisible, brightnessOverride) {
        if (brightnessHudVisible) {
            delay(1300)
            brightnessHudVisible = false
        }
    }

    // Apply Android window brightness for values above Extra-Dim threshold (0.35..1.0),
    // or restore system auto-brightness when brightnessOverride is cleared.
    LaunchedEffect(brightnessOverride) {
        val level = brightnessOverride
        val window = context.findActivity()?.window ?: return@LaunchedEffect
        val lp = window.attributes
        lp.screenBrightness = when {
            level == null -> -1f
            level <= 0.35f -> 0.01f
            else -> ((level - 0.35f) / 0.65f).coerceIn(0.01f, 1f)
        }
        window.attributes = lp
    }
    DisposableEffect(Unit) {
        onDispose {
            val window = context.findActivity()?.window ?: return@onDispose
            val lp = window.attributes
            lp.screenBrightness = -1f
            window.attributes = lp
        }
    }

    NoctuTheme(theme = resolvedTheme) {
        val colors = NoctuTheme.colors
        val density = LocalDensity.current
        val systemStatus = rememberSystemStatus()
        ImmersiveBarsEffect(hudVisible = state.hudVisible || state.activeSheet != ActiveReaderSheet.NONE)

        // Ensure top margin clears top display cutouts even when the status bar is hidden.
        val topCutoutPadding = maxOf(
            WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding(),
            36.dp,
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.ground),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(top = topCutoutPadding),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    val widthPx = constraints.maxWidth
                    val heightPx = constraints.maxHeight
                    val viewport = remember(widthPx, heightPx, density) {
                        ViewportSpec(
                            widthPx = widthPx,
                            heightPx = heightPx,
                            density = density.density,
                            scaledDensity = density.fontScale * density.density,
                        )
                    }
                    LaunchedEffect(viewport) {
                        controller.updateViewport(viewport)
                    }

                    val hMarginPx = with(density) { layoutPrefs.horizontalMarginDp.dp.toPx() }
                    val vMarginPx = with(density) { layoutPrefs.verticalMarginDp.dp.toPx() }

                    var dragAccumX by remember { mutableFloatStateOf(0f) }
                    var leftEdgeDragging by remember { mutableStateOf(false) }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(
                                state.currentPage,
                                state.activeSheet,
                                state.hudVisible,
                                state.wordLookup,
                                appPrefs.tapZonePreset,
                                layoutPrefs.horizontalMarginDp,
                                layoutPrefs.verticalMarginDp,
                            ) {
                                detectTapGestures(
                                    onLongPress = { offset ->
                                        if (state.activeSheet != ActiveReaderSheet.NONE || state.hudVisible) {
                                            return@detectTapGestures
                                        }
                                        val page = state.currentPage ?: return@detectTapGestures
                                        val hit = PageHitTester.hitTest(
                                            page = page,
                                            xPx = offset.x,
                                            yPx = offset.y,
                                            horizontalMarginPx = hMarginPx,
                                            verticalMarginPx = vMarginPx,
                                        )
                                        if (hit is PageHitTester.HitResult.WordHit) {
                                            controller.openWordLookup(hit.word, hit.boundsPx)
                                        }
                                    },
                                    onTap = { offset ->
                                        if (state.activeSheet != ActiveReaderSheet.NONE) {
                                            controller.dismissSheet()
                                            return@detectTapGestures
                                        }
                                        if (state.wordLookup != null) {
                                            controller.dismissWordLookup()
                                            return@detectTapGestures
                                        }
                                        val page = state.currentPage
                                        if (!state.hudVisible && page != null) {
                                            when (
                                                val hit = PageHitTester.hitTest(
                                                    page = page,
                                                    xPx = offset.x,
                                                    yPx = offset.y,
                                                    horizontalMarginPx = hMarginPx,
                                                    verticalMarginPx = vMarginPx,
                                                )
                                            ) {
                                                is PageHitTester.HitResult.FootnoteHit -> {
                                                    controller.openFootnote(hit.href, hit.fragmentId)
                                                    return@detectTapGestures
                                                }
                                                is PageHitTester.HitResult.InternalLinkHit -> {
                                                    controller.openInternalLink(hit.href, hit.fragmentId)
                                                    return@detectTapGestures
                                                }
                                                is PageHitTester.HitResult.ImageHit -> {
                                                    controller.openImageViewer(hit.href, hit.alt)
                                                    return@detectTapGestures
                                                }
                                                else -> Unit
                                            }
                                        }

                                        val xFrac = if (size.width > 0) offset.x / size.width else 0.5f
                                        val yFrac = if (size.height > 0) offset.y / size.height else 0.5f
                                        when (TapZoneMapper.resolveTap(xFrac, yFrac, appPrefs.tapZonePreset)) {
                                            TapAction.NEXT_PAGE -> if (state.hudVisible) controller.toggleHud() else controller.nextPage()
                                            TapAction.PREV_PAGE -> if (state.hudVisible) controller.toggleHud() else controller.prevPage()
                                            TapAction.TOGGLE_HUD -> controller.toggleHud()
                                        }
                                    },
                                )
                            }
                            .pointerInput(state.activeSheet, state.hudVisible) {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        dragAccumX = 0f
                                        leftEdgeDragging = startOffset.x < (48f * density.density) &&
                                            state.activeSheet == ActiveReaderSheet.NONE
                                        if (leftEdgeDragging) {
                                            isDraggingBrightness = true
                                            brightnessDragPreview = appPrefs.brightnessOverride ?: 0.55f
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        if (leftEdgeDragging) {
                                            val delta = -dragAmount.y / (size.height.coerceAtLeast(1) * 0.7f)
                                            val current = brightnessDragPreview ?: appPrefs.brightnessOverride ?: 0.55f
                                            brightnessDragPreview = (current + delta).coerceIn(0.01f, 1f)
                                            brightnessHudVisible = true
                                        } else {
                                            dragAccumX += dragAmount.x
                                        }
                                    },
                                    onDragEnd = {
                                        if (leftEdgeDragging) {
                                            val finalLevel = brightnessDragPreview
                                            isDraggingBrightness = false
                                            if (finalLevel != null) persistBrightness(finalLevel)
                                        } else if (state.activeSheet == ActiveReaderSheet.NONE && !state.hudVisible) {
                                            val threshold = 48f * density.density
                                            if (dragAccumX < -threshold) controller.nextPage()
                                            else if (dragAccumX > threshold) controller.prevPage()
                                        }
                                        leftEdgeDragging = false
                                    },
                                    onDragCancel = {
                                        isDraggingBrightness = false
                                        leftEdgeDragging = false
                                    },
                                )
                            },
                    ) {
                        when {
                            state.isLoading -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Opening…",
                                        style = NoctuTheme.typography.uiSmall,
                                        color = colors.inkMuted,
                                    )
                                }
                            }
                            state.error != null -> {
                                Box(
                                    Modifier.fillMaxSize().padding(32.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = state.error!!,
                                        style = NoctuTheme.typography.uiBase,
                                        color = colors.danger,
                                    )
                                }
                            }
                            else -> {
                                ReaderPageCanvas(
                                    page = state.currentPage,
                                    horizontalMarginPx = hMarginPx,
                                    verticalMarginPx = vMarginPx,
                                    imageBitmaps = state.imageBitmaps,
                                    dimImages = appPrefs.dimImagesInDarkThemes && resolvedTheme.isDark,
                                    highlightedWordBounds = state.wordLookup?.boundsPx,
                                )
                            }
                        }
                    }
                }

                if (appPrefs.statusLineVisible) {
                    val leftText = buildList {
                        if (appPrefs.statusShowChapterLeft) add("${state.pagesLeftInChapter} left in ch.")
                        if (appPrefs.statusShowTimeLeft) {
                            state.estimatedMinutesLeftInChapter?.let { add("~${it}m") }
                        }
                    }.joinToString(" · ")
                    val pctInt = (state.progressPercent * 100f).roundToInt()
                    val centerText = if (appPrefs.statusShowBookProgress) {
                        "${state.estimatedBookPage} / ${state.estimatedTotalPages}   $pctInt%"
                    } else {
                        ""
                    }
                    val rightParts = buildList {
                        if (appPrefs.statusShowBattery) add("${systemStatus.batteryPercent}%")
                        if (appPrefs.statusShowClock) add(systemStatus.timeText)
                    }
                    StatusLine(
                        chapterText = leftText,
                        bookText = centerText,
                        metaText = rightParts.joinToString("  "),
                        progressFraction = state.progressPercent,
                        showProgressBar = appPrefs.statusShowProgressBar,
                    )
                }
            }

            // Extra-Dim OLED black scrim below Android minimum screen brightness
            val currentBrightness = brightnessOverride
            if (currentBrightness != null && currentBrightness < 0.35f) {
                val extraDimAlpha = ((0.35f - currentBrightness) / 0.35f * 0.72f).coerceIn(0f, 0.72f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = extraDimAlpha)),
                )
            }

            if (brightnessHudVisible) {
                val displayBrightness = currentBrightness ?: 0.55f
                ExtraDimPill(
                    levelFraction = displayBrightness,
                    isExtraDim = displayBrightness <= 0.35f,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 6.dp),
                )
            }

            state.returnPageNumber?.let { returnPage ->
                ReturnLinkChip(
                    returnPageNumber = returnPage,
                    onClick = { controller.popReturnLocation() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 72.dp),
                )
            }

            state.footnotePopup?.let { fn ->
                FootnotePopupCard(
                    footnote = fn,
                    onDismiss = { controller.dismissFootnote() },
                    onJumpToEndnotes = { controller.jumpToFootnoteSource(fn.targetHref, fn.fragmentId) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 66.dp),
                )
            }

            state.wordLookup?.let { lookup ->
                WordLookupCard(
                    word = lookup.word,
                    onLookup = {
                        val processIntent = Intent(Intent.ACTION_PROCESS_TEXT).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_PROCESS_TEXT, lookup.word)
                            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                        }
                        try {
                            context.startActivity(Intent.createChooser(processIntent, "Look up \"${lookup.word}\""))
                        } catch (_: ActivityNotFoundException) {
                            val webIntent = Intent(Intent.ACTION_WEB_SEARCH).apply {
                                putExtra(SearchManager.QUERY, "define ${lookup.word}")
                            }
                            runCatching { context.startActivity(webIntent) }.onFailure {
                                controller.showSyncNotice("No dictionary or search app available", isError = true)
                            }
                        }
                        controller.dismissWordLookup()
                    },
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Noctu word", lookup.word))
                        controller.dismissWordLookup()
                    },
                    onSearchInBook = {
                        controller.dismissWordLookup()
                        navInitialTab = NavSheetTab.SEARCH
                        controller.updateSearchQuery(lookup.word)
                        controller.openSheet(ActiveReaderSheet.NAVIGATION)
                    },
                    onDismiss = { controller.dismissWordLookup() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 66.dp),
                )
            }

            if (state.hudVisible && state.activeSheet == ActiveReaderSheet.NONE) {
                ReaderHudOverlay(
                    state = state,
                    onBack = onBack,
                    onToggleBookmark = { controller.toggleCurrentPageBookmark() },
                    manualSyncRunning = manualSyncRunning,
                    onManualSync = { pullOnly ->
                        runManualSync {
                            if (pullOnly) pullProgress(manual = true)
                            else uploadProgress(controller.state.value.syncConflict)
                        }
                    },
                    onOpenSearch = {
                        navInitialTab = NavSheetTab.SEARCH
                        controller.openSheet(ActiveReaderSheet.NAVIGATION)
                    },
                    onOpenContents = {
                        navInitialTab = NavSheetTab.CONTENTS
                        controller.openSheet(ActiveReaderSheet.NAVIGATION)
                    },
                    onOpenLayout = { controller.openSheet(ActiveReaderSheet.LAYOUT) },
                    onOpenBrightness = { controller.openSheet(ActiveReaderSheet.BRIGHTNESS) },
                    onOpenBookmarks = {
                        navInitialTab = NavSheetTab.BOOKMARKS
                        controller.openSheet(ActiveReaderSheet.NAVIGATION)
                    },
                    onScrubToFraction = { controller.scrubToPercent(it) },
                )
            }

            state.syncConflict?.let { conflict ->
                SyncConflictCard(
                    conflict = conflict,
                    actionsEnabled = !manualSyncRunning,
                    error = state.syncNotice?.takeIf { it.isError }?.message,
                    onJumpToRemote = {
                        runManualSync {
                            val book = controller.state.value.book ?: return@runManualSync
                            if (sync.acceptServerProgress(book, conflict)) {
                                controller.jumpToRemoteProgress(conflict.remotePercent, conflict.remoteXPointer)
                            } else {
                                controller.showSyncNotice("Sync settings changed. Pull from server again.", isError = true)
                            }
                            controller.dismissSyncConflict()
                        }
                    },
                    onKeepHere = {
                        runManualSync {
                            val book = controller.state.value.book ?: return@runManualSync
                            keptHere = true
                            if (sync.keepLocalProgress(book, conflict)) {
                                controller.currentKoSyncProgress()?.let(controller::markProgressSubmitted)
                            } else {
                                controller.showSyncNotice("Sync settings changed. Pull from server again.", isError = true)
                            }
                            controller.dismissSyncConflict()
                        }
                    },
                    onUpload = { runManualSync { uploadProgress(conflict) } },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (state.hudVisible) 168.dp else 24.dp),
                )
            }

            state.syncNotice?.let { notice ->
                if (state.syncConflict == null) {
                    SyncNoticeBanner(
                        notice = notice,
                        onDismiss = { controller.dismissSyncNotice() },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = if (state.hudVisible) 64.dp else 12.dp),
                    )
                }
            }

            if (state.activeSheet == ActiveReaderSheet.LAYOUT) {
                val sampleExcerpt = remember(state.currentPage) {
                    val slice = state.currentPage?.elements?.filterIsInstance<PageElement.TextSlice>()?.firstOrNull()
                    if (slice == null) {
                        "Call me Ishmael. Some years ago—never mind how long precisely"
                    } else {
                        val start = slice.layout.getLineStart(slice.startLine)
                        val end = slice.layout.getLineEnd(minOf(slice.endLine, slice.startLine + 1))
                        slice.layout.text.subSequence(start, end).toString().trim().replace('\n', ' ')
                    }
                }
                LayoutBottomSheet(
                    prefs = layoutPrefs,
                    container = container,
                    sampleExcerpt = sampleExcerpt,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            if (state.activeSheet == ActiveReaderSheet.BRIGHTNESS) {
                BrightnessBottomSheet(
                    prefs = layoutPrefs,
                    container = container,
                    brightnessLevel = brightnessOverride ?: 0.55f,
                    matchSystemBrightness = brightnessOverride == null,
                    onBrightnessChange = { persistBrightness(it) },
                    onMatchSystemChange = { match ->
                        persistBrightness(if (match) null else 0.55f)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            if (state.activeSheet == ActiveReaderSheet.NAVIGATION) {
                NavigationBottomSheet(
                    state = state,
                    initialTab = navInitialTab,
                    onSelectTocEntry = { controller.jumpToTocEntry(it) },
                    onJumpToBookmark = { bm ->
                        controller.jumpToLocation(
                            wtf.raz.noctu.renderer.BookLocation(bm.chapterIndex, bm.charOffset),
                            pushReturnPoint = false,
                        )
                    },
                    onDeleteBookmark = { controller.deleteBookmark(it) },
                    onSearchQueryChange = { controller.updateSearchQuery(it) },
                    onSelectSearchMatch = { match ->
                        controller.jumpToLocation(
                            wtf.raz.noctu.renderer.BookLocation(match.chapterIndex, match.charOffset),
                            pushReturnPoint = true,
                        )
                    },
                    onJumpToPage = { controller.jumpToBookPage(it) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            state.imageViewer?.let { viewer ->
                FullscreenImageViewer(
                    viewer = viewer,
                    onDismiss = { controller.dismissImageViewer() },
                )
            }
        }
    }
}
