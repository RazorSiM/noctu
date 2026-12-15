package wtf.raz.noctu.ui.catalogs

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.async.HttpFailure
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookSourceType
import wtf.raz.noctu.core.db.CatalogEntity
import wtf.raz.noctu.core.util.formatSeriesBadge
import wtf.raz.noctu.library.LibraryFilter
import wtf.raz.noctu.library.matchesCatalogEntry
import wtf.raz.noctu.opds.CatalogAuth
import wtf.raz.noctu.opds.DownloadState
import wtf.raz.noctu.opds.OpdsBookEntry
import wtf.raz.noctu.opds.OpdsFeed
import wtf.raz.noctu.ui.components.BottomNav
import wtf.raz.noctu.ui.components.ButtonSize
import wtf.raz.noctu.ui.components.ButtonTone
import wtf.raz.noctu.ui.components.CatalogBookRow
import wtf.raz.noctu.ui.components.CatalogRowAction
import wtf.raz.noctu.ui.components.ClothboundCover
import wtf.raz.noctu.ui.components.EditorialTabItem
import wtf.raz.noctu.ui.components.NoctuButton
import wtf.raz.noctu.ui.components.NoctuIcons
import wtf.raz.noctu.ui.components.NoctuSheetOverlay
import wtf.raz.noctu.ui.components.NoctuTab
import wtf.raz.noctu.ui.components.NoctuTextField
import wtf.raz.noctu.ui.components.consumeClicks
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import java.net.URI
import java.util.UUID


private data class OpdsFeedRequest(
    val catalog: CatalogEntity?,
    val url: String?,
    val query: String,
    val searchPageUrl: String?,
    val retryTick: Int,
)

private data class OpdsFeedEmission(
    val loading: Boolean,
    val feed: OpdsFeed?,
    val error: String?,
)

/** OPDS 1.2 & 2.0 Catalogs screen for browsing, searching, and downloading EPUBs. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@Composable
fun CatalogsScreen(
    container: AppContainer,
    onOpenBook: (String) -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val scope = rememberCoroutineScope()

    val catalogs by container.database.catalogDao().observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val libraryBooks by container.libraryRepository.observeBooks(LibraryFilter.ALL, "")
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val downloadStates by container.opdsDownloadManager.downloads
        .collectAsStateWithLifecycle(initialValue = emptyMap())

    var selectedCatalogId by remember { mutableStateOf<String?>(null) }
    val activeCatalog = catalogs.firstOrNull { it.id == selectedCatalogId } ?: catalogs.firstOrNull()
    val latestCatalog by rememberUpdatedState(activeCatalog)

    val urlStack = remember { mutableStateListOf<String>() }
    val searchPageStack = remember { mutableStateListOf<String>() }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var retryTick by remember { mutableIntStateOf(0) }
    var activeFeed by remember { mutableStateOf<OpdsFeed?>(null) }
    var isLoadingFeed by remember { mutableStateOf(false) }
    var feedError by remember { mutableStateOf<String?>(null) }
    var selectedEntry by remember { mutableStateOf<OpdsBookEntry?>(null) }
    var showServerSheet by remember { mutableStateOf(false) }
    var showAddCatalogSheet by remember { mutableStateOf(false) }
    val coverCache = remember(activeCatalog?.id) { mutableStateMapOf<String, ImageBitmap>() }

    val currentFeedUrl = urlStack.lastOrNull()

    LaunchedEffect(activeCatalog?.id) {
        urlStack.clear()
        searchPageStack.clear()
        searchQuery = ""
        searchVisible = false
        activeFeed = null
        selectedEntry = null
        feedError = null
        if (activeCatalog == null) {
            isLoadingFeed = false
            return@LaunchedEffect
        }
        urlStack.add(activeCatalog.baseUrl)
        var catalogSearchUrl: String? = null

        snapshotFlow {
            OpdsFeedRequest(latestCatalog, urlStack.lastOrNull(), searchQuery, searchPageStack.lastOrNull(), retryTick)
        }
            .debounce { req -> if (req.query.isNotEmpty() && req.searchPageUrl == null) 250L else 0L }
            .flatMapLatest { req ->
                flow {
                    val cat = req.catalog
                    val url = req.url
                    if (cat == null || url == null) {
                        emit(OpdsFeedEmission(false, null, null))
                        return@flow
                    }
                    emit(OpdsFeedEmission(loading = true, feed = null, error = null))
                    val trimmed = req.query.trim()
                    val emission = try {
                        val auth = readCatalogAuth(container, cat)
                        val searchUrl = catalogSearchUrl
                        val loaded = when {
                            trimmed.length >= 2 && req.searchPageUrl != null -> {
                                container.opdsClient.fetchFeed(req.searchPageUrl, auth)
                            }
                            trimmed.length >= 2 && searchUrl != null -> {
                                container.opdsClient.search(searchUrl, trimmed, auth)
                            }
                            else -> {
                                container.opdsClient.fetchFeed(url, auth).also { browseFeed ->
                                    browseFeed.searchUrl?.let { catalogSearchUrl = it }
                                }
                            }
                        }
                        OpdsFeedEmission(loading = false, feed = loaded, error = null)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (error: Exception) {
                        OpdsFeedEmission(
                            loading = false,
                            feed = null,
                            error = (error as? HttpFailure)?.message ?: "Could not load Catalog. Check its configuration.",
                        )
                    }
                    emit(emission)
                }
            }
            .collectLatest { emission ->
                isLoadingFeed = emission.loading
                if (emission.feed != null) activeFeed = emission.feed
                feedError = emission.error
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.ground),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NoctuDimens.space5, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            if (catalogs.isEmpty()) showAddCatalogSheet = true else showServerSheet = true
                        },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = activeCatalog?.name ?: "Catalogs",
                            style = typography.sheetTitle.copy(fontSize = 22.sp),
                            color = colors.inkStrong,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            imageVector = NoctuIcons.ChevronDown,
                            contentDescription = "Switch catalog server",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (activeCatalog != null) {
                        val host = runCatching { URI.create(activeCatalog.baseUrl).host }.getOrNull()
                            ?: activeCatalog.baseUrl
                        Text(
                            text = host,
                            style = typography.uiMeta.copy(fontSize = 12.sp),
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (activeCatalog != null) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                            .clickable {
                                searchVisible = !searchVisible
                                if (!searchVisible) {
                                    searchQuery = ""
                                    searchPageStack.clear()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = NoctuIcons.Search,
                            contentDescription = "Search catalog",
                            tint = colors.ink,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            if (searchVisible && activeCatalog != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = NoctuDimens.space5)
                        .padding(bottom = 10.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                        .background(colors.surface)
                        .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusSm))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = NoctuIcons.Search,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(16.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search OPDS catalog…",
                                style = typography.uiSmall,
                                color = colors.inkMuted,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                searchPageStack.clear()
                            },
                            singleLine = true,
                            textStyle = typography.uiSmall.copy(color = colors.inkStrong),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (activeCatalog == null) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp)
                        .padding(bottom = 40.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(2.dp)
                            .background(colors.accent),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "No catalogs yet",
                        style = typography.sheetTitle.copy(fontSize = 24.sp),
                        color = colors.inkStrong,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Add your Calibre, Kavita, Komga, or self-hosted OPDS 1.2 / 2.0 server.",
                        style = typography.uiSmall.copy(fontSize = 14.sp, lineHeight = 22.sp),
                        color = colors.inkMuted,
                    )
                    Spacer(Modifier.height(28.dp))
                    NoctuButton(
                        label = "Add OPDS catalog",
                        onClick = { showAddCatalogSheet = true },
                        tone = ButtonTone.PRIMARY,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                val feed = activeFeed
                val inSearchMode = searchQuery.trim().length >= 2
                val canGoBack = if (inSearchMode) searchPageStack.isNotEmpty() else urlStack.size > 1
                val showNavigationAsList =
                    feed != null && feed.entries.isEmpty() && feed.navigationLinks.isNotEmpty()
                if (canGoBack || (feed != null && !showNavigationAsList && feed.navigationLinks.isNotEmpty())) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = NoctuDimens.space5),
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        if (canGoBack) {
                            EditorialTabItem(
                                label = "← Back",
                                active = false,
                                onClick = {
                                    if (inSearchMode && searchPageStack.isNotEmpty()) {
                                        searchPageStack.removeAt(searchPageStack.lastIndex)
                                    } else if (urlStack.size > 1) {
                                        urlStack.removeAt(urlStack.lastIndex)
                                    }
                                },
                            )
                        }
                        if (!showNavigationAsList) {
                            feed?.navigationLinks?.forEach { nav ->
                                EditorialTabItem(
                                    label = nav.title,
                                    count = nav.count?.toString(),
                                    active = nav.href == currentFeedUrl,
                                    onClick = { urlStack.add(nav.href) },
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                }

                when {
                    feedError != null && feed == null -> {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(text = feedError!!, style = typography.uiSmall, color = colors.danger)
                                NoctuButton(
                                    label = "Retry",
                                    onClick = { retryTick++ },
                                    tone = ButtonTone.SECONDARY,
                                    size = ButtonSize.SM,
                                )
                            }
                        }
                    }

                    isLoadingFeed && feed == null -> {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(text = "Loading catalog…", style = typography.uiSmall, color = colors.inkMuted)
                        }
                    }

                    feed != null -> {
                        Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            if (isLoadingFeed) {
                                Text(
                                    text = "Loading…",
                                    style = typography.uiMeta,
                                    color = colors.inkMuted,
                                    modifier = Modifier.padding(horizontal = NoctuDimens.space5, vertical = 6.dp),
                                )
                            }
                            if (feedError != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = NoctuDimens.space5, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = feedError!!,
                                        style = typography.uiSmall,
                                        color = colors.danger,
                                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    )
                                    NoctuButton(
                                        label = "Retry",
                                        onClick = { retryTick++ },
                                        tone = ButtonTone.SECONDARY,
                                        size = ButtonSize.SM,
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                            }

                            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                if (showNavigationAsList) {
                                    itemsIndexed(
                                        feed.navigationLinks,
                                        key = { idx, nav -> "${nav.href}|$idx" },
                                    ) { _, nav ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    searchQuery = ""
                                                    searchPageStack.clear()
                                                    urlStack.add(nav.href)
                                                }
                                                .padding(horizontal = NoctuDimens.space5, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                                Text(
                                                    text = nav.title,
                                                    style = typography.uiBase,
                                                    color = colors.inkStrong,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (nav.count != null) {
                                                    Text(
                                                        text = "${nav.count} items",
                                                        style = typography.uiMeta,
                                                        color = colors.inkMuted,
                                                    )
                                                }
                                            }
                                            Icon(
                                                imageVector = NoctuIcons.ChevronRight,
                                                contentDescription = null,
                                                tint = colors.inkMuted,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                                    }
                                } else if (feed.entries.isEmpty()) {
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(36.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "No EPUB books in this section",
                                                style = typography.uiSmall,
                                                color = colors.inkMuted,
                                            )
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        feed.entries,
                                        key = { idx, entry -> "${entry.id}|${entry.epubDownloadUrl}|$idx" },
                                    ) { _, entry ->
                                        val matchingBook = findMatchingBookInLibrary(entry, libraryBooks, activeCatalog?.id)
                                        val dlState = downloadStates[entry.epubDownloadUrl]
                                        val completedBookId = (dlState as? DownloadState.Completed)
                                            ?.bookId
                                            ?.takeIf { id -> libraryBooks.any { it.id == id } }
                                        val rowAction = when {
                                            dlState is DownloadState.Downloading -> CatalogRowAction.Downloading(dlState.percent)
                                            matchingBook != null -> CatalogRowAction.Open
                                            completedBookId != null -> CatalogRowAction.Open
                                            else -> CatalogRowAction.Download
                                        }
                                        val metaLine = listOfNotNull(
                                            formatSeriesBadge(entry.series, entry.seriesIndex),
                                            entry.published?.take(4),
                                            entry.fileSizeLabel,
                                        ).joinToString("   ")
                                        val coverBitmap = rememberCatalogCover(
                                            coverUrl = entry.coverUrl,
                                            catalog = activeCatalog,
                                            container = container,
                                            cache = coverCache,
                                        )

                                        CatalogBookRow(
                                            title = entry.title,
                                            author = entry.author,
                                            meta = metaLine,
                                            coverBitmap = coverBitmap,
                                            downloadError = (dlState as? DownloadState.Failed)?.message,
                                            action = rowAction,
                                            onRowClick = { selectedEntry = entry },
                                            onActionClick = {
                                                if (matchingBook != null) {
                                                    onOpenBook(matchingBook.id)
                                                } else if (completedBookId != null) {
                                                    onOpenBook(completedBookId)
                                                } else {
                                                    scope.launch {
                                                        val auth = readCatalogAuth(container, activeCatalog)
                                                        container.opdsDownloadManager.downloadBook(entry, auth, activeCatalog.id)
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }

                                if (feed.nextPageUrl != null) {
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            NoctuButton(
                                                label = "Next page",
                                                onClick = {
                                                    if (inSearchMode) searchPageStack.add(feed.nextPageUrl)
                                                    else urlStack.add(feed.nextPageUrl)
                                                },
                                                tone = ButtonTone.SECONDARY,
                                                size = ButtonSize.SM,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            BottomNav(
                activeTab = NoctuTab.CATALOGS,
                onSelectTab = { tab ->
                    if (tab == NoctuTab.LIBRARY) onOpenLibrary()
                },
            )
        }

        // Book Detail Sheet
        selectedEntry?.let { entry ->
            val matchingBook = findMatchingBookInLibrary(entry, libraryBooks, activeCatalog?.id)
            val dlState = downloadStates[entry.epubDownloadUrl]
            val completedBookId = (dlState as? DownloadState.Completed)
                ?.bookId
                ?.takeIf { id -> libraryBooks.any { it.id == id } }
            val effectiveDownloadState =
                if (dlState is DownloadState.Completed && completedBookId == null) null else dlState
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.ground.copy(alpha = 0.7f))
                    .clickable { selectedEntry = null },
            ) {
                val detailCover = rememberCatalogCover(
                    coverUrl = entry.coverUrl,
                    catalog = activeCatalog,
                    container = container,
                    cache = coverCache,
                )
                BookDetailSheet(
                    entry = entry,
                    coverBitmap = detailCover,
                    catalogName = activeCatalog?.name ?: "OPDS",
                    matchingBook = matchingBook,
                    downloadState = effectiveDownloadState,
                    onAction = {
                        if (matchingBook != null) {
                            selectedEntry = null
                            onOpenBook(matchingBook.id)
                        } else if (completedBookId != null) {
                            selectedEntry = null
                            onOpenBook(completedBookId)
                        } else if (activeCatalog != null) {
                            scope.launch {
                                val auth = readCatalogAuth(container, activeCatalog)
                                container.opdsDownloadManager.downloadBook(entry, auth, activeCatalog.id)
                            }
                        }
                    },
                    onRefresh = if (matchingBook != null &&
                        matchingBook.sourceType == BookSourceType.MANAGED &&
                        activeCatalog != null
                    ) {
                        {
                            scope.launch {
                                val auth = readCatalogAuth(container, activeCatalog)
                                container.opdsDownloadManager.refreshBook(
                                    existingBook = matchingBook,
                                    downloadUrl = entry.epubDownloadUrl,
                                    entry = entry,
                                    basicAuth = auth,
                                    catalogId = activeCatalog.id,
                                )
                            }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .consumeClicks(),
                )
            }
        }
    }

    if (showServerSheet) {
        ServerSwitcherSheet(
            catalogs = catalogs,
            activeCatalogId = activeCatalog?.id,
            onSelect = {
                selectedCatalogId = it.id
                showServerSheet = false
            },
            onDelete = { cat ->
                scope.launch {
                    withContext(Dispatchers.IO) {
                        container.secretStore.removeSecret(catalogUserKey(cat.id))
                        container.secretStore.removeSecret(catalogPassKey(cat.id))
                    }
                    container.database.catalogDao().deleteById(cat.id)
                }
            },
            onAddNew = {
                showServerSheet = false
                showAddCatalogSheet = true
            },
            onDismiss = { showServerSheet = false },
        )
    }

    if (showAddCatalogSheet) {
        AddCatalogSheet(
            onDismiss = { showAddCatalogSheet = false },
            onSave = { name, url, user, pass ->
                scope.launch {
                    val id = UUID.randomUUID().toString()
                    val hasAuth = user.isNotBlank()
                    if (hasAuth) {
                        withContext(Dispatchers.IO) {
                            container.secretStore.putSecret(catalogUserKey(id), user)
                            container.secretStore.putSecret(catalogPassKey(id), pass)
                        }
                    }
                    container.database.catalogDao().upsert(
                        CatalogEntity(
                            id = id,
                            name = name.ifBlank { "OPDS Catalog" },
                            baseUrl = url.trim(),
                            hasAuth = hasAuth,
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                    selectedCatalogId = id
                    showAddCatalogSheet = false
                }
            },
        )
    }
}

@Composable
private fun rememberCatalogCover(
    coverUrl: String?,
    catalog: CatalogEntity?,
    container: AppContainer,
    cache: MutableMap<String, ImageBitmap>,
): ImageBitmap? {
    val cached = coverUrl?.let { cache[it] }
    val loaded by produceState<ImageBitmap?>(initialValue = cached, coverUrl, catalog?.id) {
        if (coverUrl.isNullOrBlank() || catalog == null) {
            value = null
            return@produceState
        }
        cache[coverUrl]?.let {
            value = it
            return@produceState
        }
        val bitmap = withContext(Dispatchers.IO) {
            val auth = readCatalogAuth(container, catalog)
            val bytes = container.opdsClient.fetchCoverBytes(coverUrl, auth) ?: return@withContext null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
        if (bitmap != null) {
            cache[coverUrl] = bitmap
        }
        value = bitmap
    }
    return loaded
}

@Composable
private fun BookDetailSheet(
    entry: OpdsBookEntry,
    coverBitmap: ImageBitmap?,
    catalogName: String,
    matchingBook: BookEntity?,
    downloadState: DownloadState?,
    onAction: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val sheetShape = RoundedCornerShape(topStart = NoctuDimens.radiusLg, topEnd = NoctuDimens.radiusLg)

    val ctaLabel = when {
        matchingBook != null || downloadState is DownloadState.Completed -> "Open in Reader"
        downloadState is DownloadState.Downloading -> "Downloading… ${downloadState.percent}%"
        else -> entry.fileSizeLabel?.let { "Download EPUB ($it)" } ?: "Download EPUB"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(sheetShape)
            .background(colors.surface)
            .border(1.dp, colors.border, sheetShape)
            .padding(horizontal = 22.dp, vertical = 10.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(NoctuDimens.radiusPill))
                .background(colors.border),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            ClothboundCover(
                title = entry.title,
                author = entry.author,
                coverBitmap = coverBitmap,
                width = 80.dp,
                height = 120.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = entry.title,
                    style = typography.sheetTitle.copy(fontSize = 21.sp),
                    color = colors.inkStrong,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.author,
                    style = typography.uiBase,
                    color = colors.inkMuted,
                )
                val metaLine = listOfNotNull(
                    formatSeriesBadge(entry.series, entry.seriesIndex),
                    entry.published?.take(4),
                    entry.fileSizeLabel,
                    entry.language?.uppercase(),
                ).joinToString("   ")
                if (metaLine.isNotEmpty()) {
                    Text(
                        text = metaLine,
                        style = typography.uiMeta.copy(fontSize = 12.sp),
                        color = colors.inkStatus,
                    )
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

        if (!entry.summary.isNullOrBlank()) {
            Text(
                text = entry.summary,
                style = typography.readingBody.copy(fontSize = 15.sp, lineHeight = 22.sp),
                color = colors.ink,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Catalog", style = typography.uiMeta, color = colors.inkMuted)
                Text(catalogName, style = typography.uiSmall, color = colors.inkStrong, maxLines = 1)
            }
            entry.publisher?.let { pub ->
                Column(modifier = Modifier.weight(1f)) {
                    Text("Publisher", style = typography.uiMeta, color = colors.inkMuted)
                    Text(pub, style = typography.uiSmall, color = colors.inkStrong, maxLines = 1)
                }
            }
        }

        if (downloadState is DownloadState.Failed) {
            Text(downloadState.message, style = typography.uiSmall, color = colors.danger)
        }

        NoctuButton(
            label = ctaLabel,
            onClick = onAction,
            tone = ButtonTone.PRIMARY,
            size = ButtonSize.MD,
            enabled = downloadState !is DownloadState.Downloading,
            modifier = Modifier.fillMaxWidth(),
        )
        if (onRefresh != null && downloadState !is DownloadState.Downloading) {
            NoctuButton(
                label = "Refresh EPUB",
                onClick = onRefresh,
                tone = ButtonTone.SECONDARY,
                size = ButtonSize.MD,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ServerSwitcherSheet(
    catalogs: List<CatalogEntity>,
    activeCatalogId: String?,
    onSelect: (CatalogEntity) -> Unit,
    onDelete: (CatalogEntity) -> Unit,
    onAddNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    NoctuSheetOverlay(onDismiss = onDismiss) {
        Text(text = "Catalog servers", style = typography.sheetTitle, color = colors.inkStrong)
        Spacer(Modifier.height(8.dp))
        catalogs.forEachIndexed { idx, cat ->
            val selected = cat.id == activeCatalogId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(cat) }
                    .padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = cat.name,
                        style = typography.uiBase.copy(
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = colors.inkStrong,
                    )
                    Text(
                        text = cat.baseUrl,
                        style = typography.uiMeta.copy(fontSize = 12.sp),
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = NoctuIcons.Check,
                        contentDescription = "Active",
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = NoctuIcons.Close,
                        contentDescription = "Remove server",
                        tint = colors.inkMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onDelete(cat) },
                    )
                }
            }
            if (idx < catalogs.lastIndex) {
                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
            }
        }
        Spacer(Modifier.height(16.dp))
        NoctuButton(
            label = "Add OPDS server",
            onClick = onAddNew,
            tone = ButtonTone.PRIMARY,
            size = ButtonSize.MD,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AddCatalogSheet(
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, user: String, pass: String) -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    NoctuSheetOverlay(onDismiss = onDismiss) {
        Text(text = "Add OPDS server", style = typography.sheetTitle, color = colors.inkStrong)
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NoctuTextField(value = name, onValueChange = { name = it }, label = "Name", placeholder = "Home Calibre")
            NoctuTextField(
                value = url,
                onValueChange = { url = it },
                label = "Server URL",
                placeholder = "http://192.168.1.10:8083/opds",
            )
            NoctuTextField(
                value = username,
                onValueChange = { username = it },
                label = "Username",
                placeholder = "Optional",
            )
            NoctuTextField(
                value = password,
                onValueChange = { password = it },
                label = "Password",
                placeholder = "Optional",
                isPassword = true,
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            NoctuButton("Cancel", onDismiss, tone = ButtonTone.GHOST, size = ButtonSize.MD)
            Spacer(Modifier.width(8.dp))
            NoctuButton(
                label = "Save",
                onClick = { onSave(name, url, username, password) },
                tone = ButtonTone.PRIMARY,
                size = ButtonSize.MD,
                enabled = url.trim().toHttpUrlOrNull() != null,
            )
        }
    }
}

private fun findMatchingBookInLibrary(
    entry: OpdsBookEntry,
    books: List<BookEntity>,
    catalogId: String? = null,
): BookEntity? = books.firstOrNull { it.matchesCatalogEntry(entry, catalogId) }

private suspend fun readCatalogAuth(container: AppContainer, catalog: CatalogEntity): CatalogAuth {
    if (!catalog.hasAuth) return CatalogAuth(catalog.baseUrl)
    return withContext(Dispatchers.IO) {
        val user = container.secretStore.getSecret(catalogUserKey(catalog.id))
        val pass = container.secretStore.getSecret(catalogPassKey(catalog.id)).orEmpty()
        CatalogAuth(catalog.baseUrl, user, pass)
    }
}

private fun catalogUserKey(catalogId: String) = "catalog_user_$catalogId"
private fun catalogPassKey(catalogId: String) = "catalog_pass_$catalogId"
