package wtf.raz.noctu.ui.catalogs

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
import wtf.raz.noctu.core.db.CatalogEntity
import wtf.raz.noctu.library.LibraryFilter
import wtf.raz.noctu.library.matchesCatalogBook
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
import wtf.raz.noctu.ui.components.NoctuButton
import wtf.raz.noctu.ui.components.NoctuFilterChip
import wtf.raz.noctu.ui.components.NoctuIcons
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
    var showServerDialog by remember { mutableStateOf(false) }
    var showAddCatalogDialog by remember { mutableStateOf(false) }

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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeCatalog?.name ?: "Catalogs",
                        style = typography.sheetTitle.copy(fontSize = 22.sp),
                        color = colors.inkStrong,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (activeCatalog != null) {
                        val host = runCatching { URI.create(activeCatalog.baseUrl).host }.getOrNull()
                            ?: activeCatalog.baseUrl
                        val proto = activeFeed?.protocolVersion ?: "OPDS"
                        Text(
                            text = "$host · $proto",
                            style = typography.uiMeta.copy(fontSize = 12.sp),
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(NoctuDimens.radiusPill))
                            .background(colors.surface)
                            .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusPill))
                            .clickable {
                                if (catalogs.isEmpty()) showAddCatalogDialog = true else showServerDialog = true
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (catalogs.isEmpty()) "+ Add" else "Servers",
                            style = typography.uiMeta.copy(fontSize = 12.sp),
                            color = colors.ink,
                        )
                    }
                    if (activeCatalog != null) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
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
                                modifier = Modifier.size(18.dp),
                            )
                        }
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
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = NoctuIcons.Globe,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = "No catalogs configured",
                            style = typography.sheetTitle,
                            color = colors.inkStrong,
                        )
                        Text(
                            text = "Add your Calibre, Kavita, Komga, or self-hosted OPDS 1.2 / 2.0 server.",
                            style = typography.uiSmall,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.height(6.dp))
                        NoctuButton(
                            label = "Add OPDS catalog",
                            onClick = { showAddCatalogDialog = true },
                            tone = ButtonTone.PRIMARY,
                        )
                    }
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
                            .padding(horizontal = NoctuDimens.space5)
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (canGoBack) {
                            NoctuFilterChip(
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
                                NoctuFilterChip(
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
                                        val matchingBook = findMatchingBookInLibrary(entry, libraryBooks)
                                        val dlState = downloadStates[entry.epubDownloadUrl]
                                        val completedBookId = (dlState as? DownloadState.Completed)
                                            ?.bookId
                                            ?.takeIf { id -> libraryBooks.any { it.id == id } }
                                        val rowAction = when {
                                            matchingBook != null -> CatalogRowAction.Open
                                            dlState is DownloadState.Downloading -> CatalogRowAction.Downloading(dlState.percent)
                                            completedBookId != null -> CatalogRowAction.Open
                                            else -> CatalogRowAction.Download
                                        }
                                        val metaLine = listOfNotNull(
                                            "EPUB",
                                            entry.fileSizeLabel,
                                            entry.published?.take(4),
                                        ).joinToString(" · ")

                                        CatalogBookRow(
                                            title = entry.title,
                                            author = entry.author,
                                            meta = metaLine,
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
                                                        container.opdsDownloadManager.downloadBook(entry, auth)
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
            val matchingBook = findMatchingBookInLibrary(entry, libraryBooks)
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
                BookDetailSheet(
                    entry = entry,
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
                                container.opdsDownloadManager.downloadBook(entry, auth)
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .consumeClicks(),
                )
            }
        }
    }

    if (showServerDialog) {
        ServerSwitcherDialog(
            catalogs = catalogs,
            activeCatalogId = activeCatalog?.id,
            onSelect = {
                selectedCatalogId = it.id
                showServerDialog = false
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
                showServerDialog = false
                showAddCatalogDialog = true
            },
            onDismiss = { showServerDialog = false },
        )
    }

    if (showAddCatalogDialog) {
        AddCatalogDialog(
            onDismiss = { showAddCatalogDialog = false },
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
                    showAddCatalogDialog = false
                }
            },
        )
    }
}

@Composable
private fun BookDetailSheet(
    entry: OpdsBookEntry,
    catalogName: String,
    matchingBook: BookEntity?,
    downloadState: DownloadState?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val sheetShape = RoundedCornerShape(topStart = NoctuDimens.radiusLg, topEnd = NoctuDimens.radiusLg)

    val ctaLabel = when {
        matchingBook != null || downloadState is DownloadState.Completed -> "Open in Reader"
        downloadState is DownloadState.Downloading -> "Downloading… ${downloadState.percent}%"
        else -> listOfNotNull("Download EPUB", entry.fileSizeLabel).joinToString(" · ")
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
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.Top,
        ) {
            ClothboundCover(
                title = entry.title,
                author = entry.author,
                width = 90.dp,
                height = 136.dp,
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetaTag("EPUB")
                    entry.fileSizeLabel?.let { MetaTag(it) }
                    entry.language?.let { MetaTag(it.uppercase()) }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

        if (!entry.summary.isNullOrBlank()) {
            Text(
                text = "About this book",
                style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.accent,
            )
            Text(
                text = entry.summary,
                style = typography.readingBody.copy(fontSize = 15.sp, lineHeight = 23.sp),
                color = colors.ink,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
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
    }
}

@Composable
private fun MetaTag(label: String) {
    val colors = NoctuTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(NoctuDimens.radiusPill))
            .background(colors.surfaceRaised)
            .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusPill))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(text = label, style = NoctuTheme.typography.uiMeta, color = colors.inkMuted)
    }
}

@Composable
private fun ServerSwitcherDialog(
    catalogs: List<CatalogEntity>,
    activeCatalogId: String?,
    onSelect: (CatalogEntity) -> Unit,
    onDelete: (CatalogEntity) -> Unit,
    onAddNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(NoctuDimens.radiusMd))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusMd))
                .padding(NoctuDimens.space5),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = "OPDS servers", style = typography.sheetTitle, color = colors.inkStrong)
            catalogs.forEach { cat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(cat) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cat.name,
                            style = typography.uiBase,
                            color = if (cat.id == activeCatalogId) colors.accent else colors.inkStrong,
                        )
                        Text(
                            text = cat.baseUrl,
                            style = typography.uiMeta,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = NoctuIcons.Close,
                        contentDescription = "Remove server",
                        tint = colors.inkMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onDelete(cat) },
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                NoctuButton("Close", onDismiss, tone = ButtonTone.GHOST, size = ButtonSize.SM)
                Spacer(Modifier.width(8.dp))
                NoctuButton("Add server", onAddNew, tone = ButtonTone.PRIMARY, size = ButtonSize.SM)
            }
        }
    }
}

@Composable
private fun AddCatalogDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, user: String, pass: String) -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(NoctuDimens.radiusMd))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusMd))
                .padding(NoctuDimens.space5),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = "Add OPDS catalog", style = typography.sheetTitle, color = colors.inkStrong)
            NoctuTextField(value = name, onValueChange = { name = it }, placeholder = "Name (e.g. Home Calibre)")
            NoctuTextField(value = url, onValueChange = { url = it }, placeholder = "http://192.168.1.10:8083/opds")
            NoctuTextField(value = username, onValueChange = { username = it }, placeholder = "Username (optional)")
            NoctuTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = "Password (optional)",
                isPassword = true,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                NoctuButton("Cancel", onDismiss, tone = ButtonTone.GHOST, size = ButtonSize.SM)
                Spacer(Modifier.width(8.dp))
                NoctuButton(
                    label = "Save",
                    onClick = { onSave(name, url, username, password) },
                    tone = ButtonTone.PRIMARY,
                    size = ButtonSize.SM,
                    enabled = url.trim().toHttpUrlOrNull() != null,
                )
            }
        }
    }
}

private fun findMatchingBookInLibrary(entry: OpdsBookEntry, books: List<BookEntity>): BookEntity? =
    books.firstOrNull { it.matchesCatalogBook(entry.title, entry.author) }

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
