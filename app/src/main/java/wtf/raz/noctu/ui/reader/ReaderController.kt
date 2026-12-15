package wtf.raz.noctu.ui.reader

import android.graphics.BitmapFactory
import android.graphics.RectF
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.db.BookmarkEntity
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.core.prefs.resolvedTheme
import wtf.raz.noctu.epub.BookBlock
import wtf.raz.noctu.epub.EpubArchive
import wtf.raz.noctu.epub.EpubBook
import wtf.raz.noctu.epub.EpubParser
import wtf.raz.noctu.epub.ParsedChapter
import wtf.raz.noctu.epub.TocEntry
import wtf.raz.noctu.epub.plainText
import wtf.raz.noctu.kosync.SyncConflictPrompt
import wtf.raz.noctu.renderer.BookLocation
import wtf.raz.noctu.renderer.ChapterPageCache
import wtf.raz.noctu.renderer.ChapterPaginator
import wtf.raz.noctu.renderer.KoSyncLocationMapper
import wtf.raz.noctu.renderer.PageElement
import wtf.raz.noctu.renderer.RenderedPage
import wtf.raz.noctu.renderer.TypefaceResolver
import wtf.raz.noctu.renderer.ViewportSpec
import wtf.raz.noctu.ui.theme.colorsForTheme
import java.io.Closeable
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

enum class ActiveReaderSheet { NONE, LAYOUT, BRIGHTNESS, NAVIGATION }

@Immutable
data class FootnotePopupState(
    val label: String,
    val body: String,
    val targetHref: String,
    val fragmentId: String,
)

@Immutable
data class ImageViewerState(
    val href: String,
    val alt: String,
    val bitmap: ImageBitmap?,
)

@Immutable
data class SyncNoticeState(
    val message: String,
    val isError: Boolean,
)

@Immutable
data class WordLookupState(
    val word: String,
    val boundsPx: RectF,
)

@Immutable
data class ReaderUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val book: BookEntity? = null,
    val epubBook: EpubBook? = null,
    val currentPage: RenderedPage? = null,
    val currentChapterIndex: Int = 0,
    val currentPageInChapter: Int = 0,
    val totalPagesInChapter: Int = 1,
    val pagesLeftInChapter: Int = 0,
    val estimatedBookPage: Int = 1,
    val estimatedTotalPages: Int = 1,
    val progressPercent: Float = 0f,
    val chapterTitle: String = "",
    val imageBitmaps: Map<String, ImageBitmap> = emptyMap(),
    val hudVisible: Boolean = false,
    val activeSheet: ActiveReaderSheet = ActiveReaderSheet.NONE,
    val isCurrentPageBookmarked: Boolean = false,
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val footnotePopup: FootnotePopupState? = null,
    val returnPageNumber: Int? = null,
    val imageViewer: ImageViewerState? = null,
    val searchQuery: String = "",
    val searchResults: List<InBookSearchMatch> = emptyList(),
    val isSearching: Boolean = false,
    val syncConflict: SyncConflictPrompt? = null,
    val syncNotice: SyncNoticeState? = null,
    val wordLookup: WordLookupState? = null,
    val estimatedMinutesLeftInChapter: Int? = null,
)

/**
 * Lifecycle-scoped controller driving native EPUB pagination, bookmarks, footnotes,
 * search, and progress persistence for a single open [BookEntity].
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ReaderController(
    private val bookId: String,
    private val container: AppContainer,
    private val scope: CoroutineScope,
) : Closeable {
    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private val viewportFlow = MutableStateFlow<ViewportSpec?>(null)
    private val systemDarkFlow = MutableStateFlow(true)
    private val searchQueryFlow = MutableStateFlow("")

    private var archive: EpubArchive? = null
    private var chapterCharCounts: List<Int> = emptyList()
    private var currentChapter: ParsedChapter? = null
    private var currentPages: List<RenderedPage> = emptyList()
    private var currentLocation: BookLocation = BookLocation(0, 0)
    private var readingAnchor: BookLocation = BookLocation(0, 0)
    private var hasUserNavigated: Boolean = false
    private var lastPushedLocation: BookLocation? = null
    private val returnStack = ArrayDeque<Pair<BookLocation, Int>>()
    private val paginationMutex = Mutex()
    private var navigationJob: Job? = null
    private val decodedImageCache = object : LruCache<String, ImageBitmap>(MAX_IMAGE_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }
    private var persistJob: Job? = null
    private val pageTurnIntervalsMs = ArrayDeque<Long>()
    private var lastPageTurnElapsedMs: Long? = null

    init {
        loadBook()
        observeBookmarks()
        observeRepagination()
        observeSearch()
    }

    private fun launchNavigation(block: suspend () -> Unit) {
        navigationJob?.cancel()
        navigationJob = scope.launch { block() }
    }

    fun updateViewport(viewport: ViewportSpec) {
        if (viewport.widthPx > 0 && viewport.heightPx > 0 && viewportFlow.value != viewport) {
            viewportFlow.value = viewport
        }
    }

    fun updateSystemDark(isDark: Boolean) {
        if (systemDarkFlow.value != isDark) {
            systemDarkFlow.value = isDark
        }
    }

    fun toggleHud() {
        _state.update {
            if (it.activeSheet != ActiveReaderSheet.NONE) {
                it.copy(activeSheet = ActiveReaderSheet.NONE, wordLookup = null)
            } else {
                it.copy(hudVisible = !it.hudVisible, footnotePopup = null, wordLookup = null)
            }
        }
    }

    fun openSheet(sheet: ActiveReaderSheet) {
        _state.update { it.copy(activeSheet = sheet, hudVisible = false, footnotePopup = null, wordLookup = null) }
    }

    fun dismissSheet() {
        _state.update { it.copy(activeSheet = ActiveReaderSheet.NONE) }
    }

    fun nextPage() {
        val pages = currentPages
        val epub = _state.value.epubBook ?: return
        val pageIdx = _state.value.currentPageInChapter
        recordForwardPageTurn()
        if (pageIdx + 1 < pages.size) {
            hasUserNavigated = true
            applyPage(pageIdx + 1)
        } else if (currentLocation.chapterIndex + 1 < epub.spine.size) {
            hasUserNavigated = true
            launchNavigation {
                loadAndPaginateChapter(
                    chapterIndex = currentLocation.chapterIndex + 1,
                    targetCharOffset = 0,
                    goToLastPage = false,
                )
            }
        }
    }

    fun prevPage() {
        val pageIdx = _state.value.currentPageInChapter
        if (pageIdx > 0) {
            hasUserNavigated = true
            applyPage(pageIdx - 1)
        } else if (currentLocation.chapterIndex > 0) {
            hasUserNavigated = true
            launchNavigation {
                loadAndPaginateChapter(
                    chapterIndex = currentLocation.chapterIndex - 1,
                    targetCharOffset = Int.MAX_VALUE,
                    goToLastPage = true,
                )
            }
        }
    }

    fun scrubToPercent(fraction: Float) {
        val counts = chapterCharCounts
        if (counts.isEmpty()) return
        val loc = KoSyncLocationMapper.fromPercentage(fraction, counts)
        jumpToLocation(loc, pushReturnPoint = false)
    }

    fun jumpToTocEntry(entry: TocEntry) {
        val epub = _state.value.epubBook ?: return
        val targetChapter = epub.spine.indexOfFirst { it.href == entry.href }
            .takeIf { it >= 0 } ?: return
        hasUserNavigated = true
        _state.update { it.copy(activeSheet = ActiveReaderSheet.NONE, hudVisible = false) }
        launchNavigation {
            val fragmentOffset = resolveFragmentOffset(targetChapter, entry.fragmentId)
            loadAndPaginateChapter(targetChapter, fragmentOffset, goToLastPage = false)
        }
    }

    fun jumpToBookPage(oneBasedPage: Int) {
        val total = _state.value.estimatedTotalPages.coerceAtLeast(1)
        val fraction = ((oneBasedPage - 1).toFloat() / total.toFloat()).coerceIn(0f, 1f)
        _state.update { it.copy(activeSheet = ActiveReaderSheet.NONE, hudVisible = false) }
        scrubToPercent(fraction)
    }

    fun jumpToLocation(
        location: BookLocation,
        pushReturnPoint: Boolean,
        markNavigated: Boolean = true,
    ) {
        if (pushReturnPoint) {
            returnStack.addLast(currentLocation to _state.value.estimatedBookPage)
        }
        if (markNavigated) {
            hasUserNavigated = true
        }
        launchNavigation {
            loadAndPaginateChapter(
                chapterIndex = location.chapterIndex.coerceAtLeast(0),
                targetCharOffset = location.charOffset.coerceAtLeast(0),
                goToLastPage = false,
            )
            _state.update {
                it.copy(
                    returnPageNumber = returnStack.lastOrNull()?.second,
                    activeSheet = ActiveReaderSheet.NONE,
                    hudVisible = false,
                )
            }
        }
    }

    fun jumpToRemoteProgress(percent: Float, xpointer: String?) {
        val counts = chapterCharCounts
        if (counts.isEmpty()) return
        val loc = KoSyncLocationMapper.fromRemoteProgress(xpointer, percent, counts)
        hasUserNavigated = false
        jumpToLocation(loc, pushReturnPoint = false, markNavigated = false)
    }

    fun popReturnLocation() {
        val previous = returnStack.removeLastOrNull() ?: return
        hasUserNavigated = true
        launchNavigation {
            loadAndPaginateChapter(previous.first.chapterIndex, previous.first.charOffset, goToLastPage = false)
            _state.update { it.copy(returnPageNumber = returnStack.lastOrNull()?.second) }
        }
    }

    fun toggleCurrentPageBookmark() {
        val book = _state.value.book ?: return
        val page = _state.value.currentPage ?: return
        val existing = _state.value.bookmarks.firstOrNull {
            it.chapterIndex == currentLocation.chapterIndex &&
                it.charOffset in page.startCharOffset..maxOf(page.startCharOffset, page.endCharOffset)
        }
        scope.launch(Dispatchers.IO) {
            if (existing != null) {
                container.database.bookmarkDao().deleteById(existing.id)
            } else {
                val chapterLabel = _state.value.chapterTitle.ifBlank { "Chapter ${currentLocation.chapterIndex + 1}" }
                container.database.bookmarkDao().insert(
                    BookmarkEntity(
                        id = UUID.randomUUID().toString(),
                        bookId = book.id,
                        chapterIndex = currentLocation.chapterIndex,
                        charOffset = page.startCharOffset,
                        label = "$chapterLabel  p. ${_state.value.estimatedBookPage}",
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    fun deleteBookmark(bookmarkId: String) {
        scope.launch(Dispatchers.IO) {
            container.database.bookmarkDao().deleteById(bookmarkId)
        }
    }

    fun openFootnote(href: String, fragmentId: String) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                val current = currentChapter
                if (current != null && (href == current.href || href.isBlank())) {
                    extractFootnoteText(current, fragmentId)?.let { return@withContext it }
                }
                val epub = _state.value.epubBook ?: return@withContext null
                val openArchive = archive ?: return@withContext null
                val targetItem = epub.spine.firstOrNull { it.href == href } ?: return@withContext null
                val parsed = runCatching { EpubParser.parseChapter(openArchive, targetItem, 0) }.getOrNull()
                parsed?.let { extractFootnoteText(it, fragmentId) }
            }
            _state.update {
                it.copy(
                    wordLookup = null,
                    footnotePopup = FootnotePopupState(
                        label = "Note",
                        body = text ?: "Footnote text unavailable in EPUB.",
                        targetHref = href,
                        fragmentId = fragmentId,
                    ),
                )
            }
        }
    }

    private fun extractFootnoteText(chapter: ParsedChapter, fragmentId: String): String? =
        chapter.footnotesById[fragmentId]
            ?: chapter.blocks.firstOrNull { it.htmlId == fragmentId }
                ?.plainText()?.trim()?.takeIf { it.isNotEmpty() }

    fun dismissFootnote() {
        _state.update { it.copy(footnotePopup = null) }
    }

    fun jumpToFootnoteSource(href: String, fragmentId: String) {
        _state.update { it.copy(footnotePopup = null) }
        openInternalLink(href, fragmentId)
    }

    fun openInternalLink(href: String, fragmentId: String?) {
        val epub = _state.value.epubBook ?: return
        val targetChapter = epub.spine.indexOfFirst { it.href == href }.takeIf { it >= 0 }
            ?: currentLocation.chapterIndex
        launchNavigation {
            val offset = resolveFragmentOffset(targetChapter, fragmentId)
            loadAndPaginateChapter(
                chapterIndex = targetChapter,
                targetCharOffset = offset,
                goToLastPage = false,
                pushReturnPoint = true,
            )
            _state.update {
                it.copy(
                    returnPageNumber = returnStack.lastOrNull()?.second,
                    activeSheet = ActiveReaderSheet.NONE,
                    hudVisible = false,
                )
            }
        }
    }

    fun openImageViewer(href: String, alt: String) {
        scope.launch {
            val fullBitmap = withContext(Dispatchers.IO) {
                val bytes = archive?.readBytes(href) ?: return@withContext null
                decodeDownsampledBitmap(bytes, maxWidth = 2048, maxHeight = 2048)
            }
            _state.update {
                it.copy(
                    imageViewer = ImageViewerState(
                        href = href,
                        alt = alt,
                        bitmap = fullBitmap ?: decodedImageCache.get(href),
                    ),
                )
            }
        }
    }

    fun dismissImageViewer() {
        _state.update { it.copy(imageViewer = null) }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        searchQueryFlow.value = query
    }

    fun showSyncConflict(prompt: SyncConflictPrompt) {
        _state.update { it.copy(syncConflict = prompt) }
    }

    fun dismissSyncConflict() {
        _state.update { it.copy(syncConflict = null) }
    }

    fun showSyncNotice(message: String, isError: Boolean) {
        _state.update { it.copy(syncNotice = SyncNoticeState(message = message, isError = isError)) }
    }

    fun dismissSyncNotice() {
        _state.update { it.copy(syncNotice = null) }
    }

    fun openWordLookup(word: String, boundsPx: RectF) {
        _state.update { it.copy(wordLookup = WordLookupState(word = word, boundsPx = boundsPx), footnotePopup = null) }
    }

    fun dismissWordLookup() {
        _state.update { it.copy(wordLookup = null) }
    }

    data class ReadingProgressUpload(
        val location: BookLocation,
        val xpointer: String,
        val percentage: Float,
    )

    fun takeAutoPushIfNeeded(): ReadingProgressUpload? {
        if (!hasUserNavigated || _state.value.syncConflict != null) return null
        if (readingAnchor == lastPushedLocation) return null
        val progress = currentKoSyncProgress() ?: return null
        // The coordinator durably queues this exact snapshot before contacting the server.
        markProgressSubmitted(progress)
        return progress
    }

    fun markProgressSubmitted(progress: ReadingProgressUpload) {
        lastPushedLocation = progress.location
    }

    fun currentKoSyncProgress(): ReadingProgressUpload? {
        val location = readingAnchor
        val chapter = currentChapter?.takeIf { it.spineIndex == location.chapterIndex } ?: return null
        val xpointer = KoSyncLocationMapper.toBestEffortXPointer(location, chapter)
        return ReadingProgressUpload(location, xpointer, _state.value.progressPercent)
    }

    fun flushProgressSyncNow() {
        val state = _state.value
        val book = state.book ?: return
        if (state.currentPage == null) return
        val pct = state.progressPercent
        val loc = readingAnchor
        val status = computeStatus(pct, loc)
        scope.launch(NonCancellable + Dispatchers.IO) {
            container.database.bookDao().updateProgress(
                bookId = book.id,
                chapterIndex = loc.chapterIndex,
                charOffset = loc.charOffset,
                progressPercent = pct,
                status = status,
                lastReadAt = System.currentTimeMillis(),
            )
        }
    }

    private fun loadBook() {
        scope.launch {
            try {
                val entity = withContext(Dispatchers.IO) {
                    container.database.bookDao().getById(bookId)
                } ?: error("Book not found")

                val loaded = withContext(Dispatchers.IO) {
                    val arch = container.bookStorage.openArchive(entity.fileUri)
                    val epub = EpubParser.parseBook(arch)
                    val counts = EpubParser.estimateChapterCharLengths(arch, epub.spine)
                    Triple(arch, epub, counts)
                }

                archive = loaded.first
                chapterCharCounts = loaded.third
                val initialChapter = entity.currentChapterIndex.coerceIn(0, loaded.second.spine.lastIndex)
                val initialLoc = BookLocation(initialChapter, entity.currentCharOffset.coerceAtLeast(0))
                currentLocation = initialLoc
                readingAnchor = initialLoc
                hasUserNavigated = false

                _state.update {
                    it.copy(
                        book = entity,
                        epubBook = loaded.second,
                        estimatedTotalPages = estimateTotalPages(loaded.third),
                        progressPercent = entity.progressPercent,
                    )
                }

                if (viewportFlow.value != null) {
                    loadAndPaginateChapter(
                        chapterIndex = readingAnchor.chapterIndex,
                        targetCharOffset = readingAnchor.charOffset,
                        goToLastPage = false,
                        updateAnchor = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Exception) {
                _state.update { it.copy(isLoading = false, error = t.message ?: "Unable to open EPUB") }
            }
        }
    }

    private fun observeBookmarks() {
        scope.launch {
            container.database.bookmarkDao().observeForBook(bookId).collectLatest { list ->
                _state.update { state ->
                    state.copy(
                        bookmarks = list,
                        isCurrentPageBookmarked = isPageBookmarked(state.currentPage, currentLocation.chapterIndex, list),
                    )
                }
            }
        }
    }

    private fun observeRepagination() {
        scope.launch {
            combine(
                container.layoutPreferences.preferences,
                viewportFlow,
                systemDarkFlow,
            ) { prefs, viewport, isSystemDark ->
                Triple(prefs, viewport, isSystemDark)
            }
                .distinctUntilChanged()
                .collectLatest { (prefs, viewport, isSystemDark) ->
                    if (viewport == null || _state.value.epubBook == null) return@collectLatest
                    navigationJob?.cancel()
                    val effectivePrefs = prefs.copy(theme = prefs.resolvedTheme(isSystemDark))
                    loadAndPaginateChapter(
                        chapterIndex = readingAnchor.chapterIndex,
                        targetCharOffset = readingAnchor.charOffset,
                        goToLastPage = false,
                        layoutPrefsOverride = effectivePrefs,
                        viewportOverride = viewport,
                        updateAnchor = false,
                    )
                }
        }
    }

    private fun observeSearch() {
        scope.launch {
            searchQueryFlow
                .debounce(220)
                .distinctUntilChanged()
                .flatMapLatest { query ->
                    flow {
                        val arch = archive
                        val epub = _state.value.epubBook
                        if (arch == null || epub == null || query.trim().length < 2) {
                            emit(false to emptyList())
                        } else {
                            emit(true to emptyList())
                            val matches = withContext(Dispatchers.Default) {
                                ReaderSearch.searchBook(arch, epub, query)
                            }
                            emit(false to matches)
                        }
                    }
                }
                .collectLatest { (searching, matches) ->
                    _state.update { it.copy(isSearching = searching, searchResults = matches) }
                }
        }
    }

    private suspend fun loadAndPaginateChapter(
        chapterIndex: Int,
        targetCharOffset: Int,
        goToLastPage: Boolean,
        layoutPrefsOverride: LayoutPreferences? = null,
        viewportOverride: ViewportSpec? = null,
        updateAnchor: Boolean = true,
        pushReturnPoint: Boolean = false,
    ) = paginationMutex.withLock {
        coroutineContext.ensureActive()
        val epub = _state.value.epubBook ?: return@withLock
        val openArchive = archive ?: return@withLock
        val viewport = viewportOverride ?: viewportFlow.value ?: return@withLock
        val rawPrefs = layoutPrefsOverride ?: container.layoutPreferences.preferences.first()
        val prefs = if (layoutPrefsOverride != null) {
            rawPrefs
        } else {
            rawPrefs.copy(theme = rawPrefs.resolvedTheme(systemDarkFlow.value))
        }
        val safeIdx = chapterIndex.coerceIn(0, epub.spine.lastIndex)
        val spineItem = epub.spine[safeIdx]

        if (pushReturnPoint) {
            returnStack.addLast(currentLocation to _state.value.estimatedBookPage)
            hasUserNavigated = true
        }

        val chapter = withContext(Dispatchers.Default) {
            val current = currentChapter
            if (current != null && current.spineIndex == safeIdx) {
                current
            } else {
                EpubParser.parseChapter(openArchive, spineItem, safeIdx)
            }
        }
        coroutineContext.ensureActive()
        currentChapter = chapter

        val cacheKey = ChapterPageCache.Key(bookId, safeIdx, prefs, viewport)
        val cachedPages = container.chapterPageCache.get(cacheKey)
        val pages = if (cachedPages != null) {
            cachedPages
        } else {
            withContext(Dispatchers.Default) {
                val typeface = TypefaceResolver.resolve(container.appContext, prefs)
                val colors = colorsForTheme(prefs.theme)
                val aspectMap = HashMap<String, Float>()
                for (block in chapter.blocks) {
                    if (block is BookBlock.ImageBlock) {
                        val bmp = loadOrDecodeImage(openArchive, block.href)
                        if (bmp != null && bmp.height > 0) {
                            aspectMap[block.href] = bmp.width.toFloat() / bmp.height.toFloat()
                        }
                    }
                }
                ChapterPaginator.paginate(
                    chapter = chapter,
                    layoutPrefs = prefs,
                    colors = colors,
                    viewport = viewport,
                    typeface = typeface,
                    imageAspectRatio = { href -> aspectMap[href] },
                    languageTag = epub.metadata.language,
                ).also { container.chapterPageCache.put(cacheKey, it) }
            }
        }
        coroutineContext.ensureActive()

        val targetPage = if (goToLastPage) {
            pages.lastIndex
        } else {
            ChapterPaginator.findPageIndexForOffset(pages, targetCharOffset)
        }
        val visibleSlices = pages.getOrNull(targetPage)?.elements
            ?.filterIsInstance<PageElement.ImageSlice>().orEmpty()
        if (visibleSlices.any { decodedImageCache.get(it.href) == null }) {
            withContext(Dispatchers.IO) {
                visibleSlices.forEach { slice -> loadOrDecodeImage(openArchive, slice.href) }
            }
        }
        coroutineContext.ensureActive()

        currentPages = pages
        applyPage(targetPage, updateAnchor = updateAnchor)
    }

    private fun applyPage(
        pageIndex: Int,
        updateAnchor: Boolean = true,
    ) {
        val pages = currentPages
        if (pages.isEmpty()) return
        val safePageIdx = pageIndex.coerceIn(0, pages.lastIndex)
        val page = pages[safePageIdx]
        currentLocation = BookLocation(page.chapterIndex, page.startCharOffset)
        if (updateAnchor) {
            readingAnchor = currentLocation
        }

        val epub = _state.value.epubBook
        val isFinalPageOfBook = epub != null &&
            page.chapterIndex == epub.spine.lastIndex &&
            safePageIdx == pages.lastIndex
        val isFinished = if (updateAnchor) isFinalPageOfBook else _state.value.progressPercent == 1f
        val pct = if (isFinished) {
            1f
        } else {
            KoSyncLocationMapper.toPercentage(readingAnchor, chapterCharCounts)
        }

        val totalEst = _state.value.estimatedTotalPages.coerceAtLeast(1)
        val estPage = (pct * totalEst).roundToInt().coerceIn(1, totalEst)
        val tocTitle = resolveTocTitle(epub, currentChapter, page.startCharOffset)
            ?: currentChapter?.title
            ?: "Chapter ${page.chapterIndex + 1}"

        val pageImages = page.elements
            .filterIsInstance<PageElement.ImageSlice>()
            .mapNotNull { slice -> decodedImageCache.get(slice.href)?.let { slice.href to it } }
            .toMap()

        val pagesLeft = (page.totalPagesInChapter - 1 - safePageIdx).coerceAtLeast(0)
        val estMinutesLeft = if (pagesLeft > 0 && pageTurnIntervalsMs.size >= 2) {
            val avgMs = pageTurnIntervalsMs.average()
            ((pagesLeft * avgMs) / 60_000.0).roundToInt().coerceAtLeast(1)
        } else {
            null
        }

        _state.update { state ->
            state.copy(
                isLoading = false,
                currentPage = page,
                currentChapterIndex = page.chapterIndex,
                currentPageInChapter = safePageIdx,
                totalPagesInChapter = page.totalPagesInChapter,
                pagesLeftInChapter = pagesLeft,
                estimatedBookPage = estPage,
                progressPercent = pct,
                chapterTitle = tocTitle,
                imageBitmaps = pageImages,
                isCurrentPageBookmarked = isPageBookmarked(page, page.chapterIndex, state.bookmarks),
                wordLookup = null,
                estimatedMinutesLeftInChapter = estMinutesLeft,
            )
        }

        schedulePersistProgress(readingAnchor, pct)
    }

    private fun recordForwardPageTurn() {
        val now = SystemClock.elapsedRealtime()
        val prev = lastPageTurnElapsedMs
        lastPageTurnElapsedMs = now
        if (prev != null) {
            val delta = now - prev
            if (delta in 2_000L..180_000L) {
                if (pageTurnIntervalsMs.size >= 10) pageTurnIntervalsMs.removeFirst()
                pageTurnIntervalsMs.addLast(delta)
            }
        }
    }

    private fun resolveTocTitle(
        epub: EpubBook?,
        chapter: ParsedChapter?,
        pageStartCharOffset: Int,
    ): String? {
        if (epub == null || chapter == null) return null
        val matching = epub.toc.filter { it.href == chapter.href }
        if (matching.isEmpty()) return null
        if (matching.size == 1) return matching.first().title
        val byOffset = matching.mapNotNull { entry ->
            val offset = if (entry.fragmentId == null) {
                0
            } else {
                chapter.blocks.firstOrNull { it.htmlId == entry.fragmentId }?.startCharOffset ?: return@mapNotNull null
            }
            entry.title to offset
        }
        return byOffset.lastOrNull { it.second <= pageStartCharOffset }?.first
            ?: matching.first().title
    }

    private fun schedulePersistProgress(location: BookLocation, percent: Float) {
        persistJob?.cancel()
        persistJob = scope.launch(Dispatchers.IO) {
            val status = computeStatus(percent, location)
            container.database.bookDao().updateProgress(
                bookId = bookId,
                chapterIndex = location.chapterIndex,
                charOffset = location.charOffset,
                progressPercent = percent,
                status = status,
                lastReadAt = System.currentTimeMillis(),
            )
        }
    }

    private fun computeStatus(percent: Float, location: BookLocation): BookStatus = when {
        percent >= 0.995f -> BookStatus.FINISHED
        percent > 0f || location.chapterIndex > 0 || location.charOffset > 0 -> BookStatus.READING
        else -> BookStatus.UNREAD
    }

    private suspend fun resolveFragmentOffset(chapterIndex: Int, fragmentId: String?): Int {
        if (fragmentId.isNullOrBlank()) return 0
        val epub = _state.value.epubBook ?: return 0
        val openArchive = archive ?: return 0
        val item = epub.spine.getOrNull(chapterIndex) ?: return 0
        val chapter = withContext(Dispatchers.Default) {
            EpubParser.parseChapter(openArchive, item, chapterIndex)
        }
        return chapter.blocks.firstOrNull { it.htmlId == fragmentId }?.startCharOffset ?: 0
    }

    private fun loadOrDecodeImage(openArchive: EpubArchive, href: String): ImageBitmap? {
        decodedImageCache.get(href)?.let { return it }
        val bytes = openArchive.readBytes(href) ?: return null
        val bmp = decodeDownsampledBitmap(bytes, maxWidth = 1200, maxHeight = 1600) ?: return null
        decodedImageCache.put(href, bmp)
        return bmp
    }

    private fun decodeDownsampledBitmap(
        bytes: ByteArray,
        maxWidth: Int,
        maxHeight: Int,
    ): ImageBitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (opts.outWidth / sample > maxWidth || opts.outHeight / sample > maxHeight) {
            sample *= 2
        }
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )?.asImageBitmap()
    }

    private fun isPageBookmarked(
        page: RenderedPage?,
        chapterIndex: Int,
        bookmarks: List<BookmarkEntity>,
    ): Boolean {
        if (page == null) return false
        return bookmarks.any {
            it.chapterIndex == chapterIndex &&
                it.charOffset in page.startCharOffset..maxOf(page.startCharOffset, page.endCharOffset)
        }
    }

    private fun estimateTotalPages(counts: List<Int>): Int =
        (counts.sumOf { it.toLong() } / 1600L).toInt().coerceAtLeast(1)

    override fun close() {
        flushProgressSyncNow()
        decodedImageCache.evictAll()
        runCatching { archive?.close() }
        archive = null
    }

    private companion object {
        const val MAX_IMAGE_CACHE_BYTES = 16 * 1024 * 1024
    }
}
