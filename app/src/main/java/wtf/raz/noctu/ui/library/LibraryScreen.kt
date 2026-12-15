package wtf.raz.noctu.ui.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookSourceType
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.prefs.AppPreferences
import wtf.raz.noctu.core.util.formatRelativeAge
import wtf.raz.noctu.core.util.formatSeriesBadge
import wtf.raz.noctu.library.LibraryCounts
import wtf.raz.noctu.library.LibraryFilter
import wtf.raz.noctu.library.LibrarySort
import wtf.raz.noctu.library.takePersistableTreePermission
import wtf.raz.noctu.ui.components.BookRow
import wtf.raz.noctu.ui.components.BookRowStatus
import wtf.raz.noctu.ui.components.BottomNav
import wtf.raz.noctu.ui.components.ButtonSize
import wtf.raz.noctu.ui.components.ButtonTone
import wtf.raz.noctu.ui.components.ClothboundCover
import wtf.raz.noctu.ui.components.EditorialTabItem
import wtf.raz.noctu.ui.components.NoctuButton
import wtf.raz.noctu.ui.components.NoctuIcons
import wtf.raz.noctu.ui.components.NoctuSheetOverlay
import wtf.raz.noctu.ui.components.NoctuTab
import wtf.raz.noctu.ui.components.SettingsRow
import wtf.raz.noctu.ui.components.SyncBadge
import wtf.raz.noctu.ui.components.SyncBadgeState
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import kotlin.math.roundToInt

/** Library home screen displaying on-device Books and empty-state onboarding. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@Composable
fun LibraryScreen(
    container: AppContainer,
    onOpenBook: (String) -> Unit,
    onOpenCatalogs: () -> Unit,
    onOpenSettings: () -> Unit,
    onManualSync: (suspend () -> Unit)? = null,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var sort by remember { mutableStateOf(LibrarySort.RECENTLY_READ) }
    var showSortSheet by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var activeBookForSheet by remember { mutableStateOf<BookEntity?>(null) }
    var isSyncing by remember { mutableStateOf(false) }

    val counts by container.libraryRepository.observeCounts()
        .collectAsStateWithLifecycle(initialValue = LibraryCounts())
    val appPrefs by container.appPreferences.preferences
        .collectAsStateWithLifecycle(initialValue = AppPreferences())

    val booksFlow = remember {
        snapshotFlow { Triple(filter, searchQuery, sort) }
            .debounce(150)
            .flatMapLatest { (activeFilter, query, activeSort) ->
                container.libraryRepository.observeBooks(activeFilter, query, activeSort)
            }
    }
    val books by booksFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                errorMessage = null
                try {
                    container.libraryRepository.importFromUri(uri)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Exception) {
                    errorMessage = err.message ?: "Could not import EPUB."
                }
            }
        }
    }

    val linkedFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            scope.launch {
                errorMessage = null
                context.takePersistableTreePermission(treeUri)
                container.appPreferences.update { it.copy(linkedFolderUri = treeUri.toString()) }
            }
        }
    }

    LifecycleResumeEffect(appPrefs.linkedFolderUri) {
        val scan = appPrefs.linkedFolderUri?.let { uri ->
            scope.launch {
                try {
                    container.libraryRepository.scanLinkedFolder(Uri.parse(uri))
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    errorMessage = "Could not scan the Linked Folder."
                }
            }
        }
        onPauseOrDispose { scan?.cancel() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.ground)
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
            Text(
                text = "Noctu",
                style = typography.wordmark,
                color = colors.inkStrong,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (counts.all > 0) {
                    HeaderIconButton(
                        icon = NoctuIcons.Search,
                        contentDescription = "Search library",
                        onClick = {
                            searchVisible = !searchVisible
                            if (!searchVisible) searchQuery = ""
                        },
                    )
                    HeaderIconButton(
                        icon = NoctuIcons.Plus,
                        contentDescription = "Import EPUB",
                        onClick = { importLauncher.launch(arrayOf("application/epub+zip", "application/octet-stream")) },
                    )
                }
                HeaderIconButton(
                    icon = NoctuIcons.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings,
                )
            }
        }

        if (searchVisible) {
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
                            text = "Filter by title or author…",
                            style = typography.uiSmall,
                            color = colors.inkMuted,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = typography.uiSmall.copy(color = colors.inkStrong),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = NoctuIcons.Close,
                        contentDescription = "Clear search",
                        tint = colors.inkMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { searchQuery = "" },
                    )
                }
            }
        }

        if (errorMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NoctuDimens.space5, vertical = 6.dp)
                    .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                    .background(colors.surfaceRaised)
                    .border(1.dp, colors.danger, RoundedCornerShape(NoctuDimens.radiusSm))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = errorMessage!!,
                    style = typography.uiSmall,
                    color = colors.danger,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = NoctuIcons.Close,
                    contentDescription = "Dismiss",
                    tint = colors.inkMuted,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { errorMessage = null },
                )
            }
        }

        if (counts.all == 0) {
            LibraryEmptyState(
                modifier = Modifier.weight(1f),
                onBrowseCatalog = onOpenCatalogs,
                onImportEpub = {
                    importLauncher.launch(arrayOf("application/epub+zip", "application/octet-stream"))
                },
                onChooseLinkedFolder = { linkedFolderLauncher.launch(null) },
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = NoctuDimens.space5),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                EditorialTabItem(
                    label = "All",
                    count = counts.all.toString(),
                    active = filter == LibraryFilter.ALL,
                    onClick = { filter = LibraryFilter.ALL },
                )
                EditorialTabItem(
                    label = "Reading",
                    count = counts.reading.toString(),
                    active = filter == LibraryFilter.READING,
                    onClick = { filter = LibraryFilter.READING },
                )
                EditorialTabItem(
                    label = "Unread",
                    count = counts.unread.toString(),
                    active = filter == LibraryFilter.UNREAD,
                    onClick = { filter = LibraryFilter.UNREAD },
                )
                EditorialTabItem(
                    label = "Finished",
                    count = counts.finished.toString(),
                    active = filter == LibraryFilter.FINISHED,
                    onClick = { filter = LibraryFilter.FINISHED },
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NoctuDimens.space5, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.clickable { showSortSheet = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = sort.label,
                        style = typography.uiMeta.copy(fontSize = 12.sp),
                        color = colors.inkMuted,
                    )
                    Icon(
                        imageVector = NoctuIcons.ChevronDown,
                        contentDescription = "Sort books",
                        tint = colors.inkMuted,
                        modifier = Modifier.size(13.dp),
                    )
                }
                val syncConfigured = appPrefs.koSyncServerUrl.isNotBlank()
                SyncBadge(
                    label = when {
                        isSyncing -> "Syncing…"
                        !syncConfigured -> "Local only"
                        else -> latestSyncLabel(books)
                    },
                    state = when {
                        isSyncing -> SyncBadgeState.PENDING
                        !syncConfigured -> SyncBadgeState.OFFLINE
                        else -> SyncBadgeState.SYNCED
                    },
                    modifier = if (onManualSync != null && syncConfigured) {
                        Modifier.clickable {
                            if (!isSyncing) {
                                scope.launch {
                                    isSyncing = true
                                    try {
                                        onManualSync()
                                    } catch (ce: CancellationException) {
                                        throw ce
                                    } catch (_: Exception) {
                                        errorMessage = "Sync failed. Check your connection."
                                    } finally {
                                        isSyncing = false
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

            if (books.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No matching books",
                        style = typography.uiSmall,
                        color = colors.inkMuted,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    items(books, key = { it.id }) { book ->
                        val coverBitmap by produceState<ImageBitmap?>(initialValue = null, book.coverPath) {
                            value = withContext(Dispatchers.IO) {
                                container.bookStorage.decodeCoverBitmap(book.coverPath)?.asImageBitmap()
                            }
                        }
                        val rowStatus = when (book.status) {
                            BookStatus.UNREAD -> BookRowStatus.UNREAD
                            BookStatus.READING -> BookRowStatus.READING
                            BookStatus.FINISHED -> BookRowStatus.FINISHED
                        }
                        val progressText = when (book.status) {
                            BookStatus.UNREAD -> "Unread"
                            BookStatus.FINISHED -> "Finished"
                            BookStatus.READING -> "${(book.progressPercent * 100f).roundToInt()}%"
                        }
                        val meta = if (book.available) buildBookMeta(book) else "Unavailable"

                        val authorDisplay = listOfNotNull(
                            book.author,
                            formatSeriesBadge(book.series, book.seriesIndex),
                        ).joinToString("  ·  ")

                        BookRow(
                            title = book.title,
                            author = authorDisplay,
                            progressLabel = progressText,
                            meta = meta,
                            progressFraction = if (book.status == BookStatus.FINISHED) 1f else book.progressPercent,
                            status = rowStatus,
                            coverBitmap = coverBitmap,
                            onClick = {
                                if (book.available) onOpenBook(book.id)
                                else errorMessage = "This Book is unavailable. Restore access to its EPUB and rescan the Linked Folder."
                            },
                            onLongClick = { activeBookForSheet = book },
                        )
                    }
                }
            }
        }

        BottomNav(
            activeTab = NoctuTab.LIBRARY,
            onSelectTab = { tab ->
                if (tab == NoctuTab.CATALOGS) onOpenCatalogs()
            },
        )
    }

    if (showSortSheet) {
        NoctuSheetOverlay(onDismiss = { showSortSheet = false }) {
            Text(text = "Sort library", style = typography.sheetTitle, color = colors.inkStrong)
            Spacer(Modifier.height(8.dp))
            LibrarySort.entries.forEachIndexed { idx, option ->
                val selected = option == sort
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            sort = option
                            showSortSheet = false
                        }
                        .padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = option.label,
                        style = typography.uiBase.copy(
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = if (selected) colors.inkStrong else colors.ink,
                    )
                    if (selected) {
                        Icon(
                            imageVector = NoctuIcons.Check,
                            contentDescription = "Selected",
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (idx < LibrarySort.entries.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                }
            }
        }
    }

    activeBookForSheet?.let { target ->
        val syncConfigured = appPrefs.koSyncServerUrl.isNotBlank()
        BookActionsSheet(
            book = target,
            container = container,
            syncConfigured = syncConfigured,
            onDismiss = { activeBookForSheet = null },
            onToggleFinished = {
                scope.launch {
                    val finished = target.status != BookStatus.FINISHED
                    container.libraryRepository.setBookFinished(target, finished = finished)
                    if (syncConfigured) {
                        launch {
                            container.koSyncCoordinator.pushBookStatus(target, finished = finished)
                        }
                    }
                    activeBookForSheet = null
                }
            },
            onSyncNow = if (syncConfigured) {
                {
                    activeBookForSheet = null
                    scope.launch {
                        isSyncing = true
                        try {
                            container.koSyncCoordinator.syncSingleBook(target.id)
                                .onFailure { errorMessage = "Sync failed. Check your connection." }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            errorMessage = "Sync failed. Check your connection."
                        } finally {
                            isSyncing = false
                        }
                    }
                }
            } else {
                null
            },
            onRefreshFromCatalog = if (target.sourceType == BookSourceType.MANAGED &&
                !target.catalogId.isNullOrBlank() &&
                !target.catalogDownloadUrl.isNullOrBlank()
            ) {
                {
                    activeBookForSheet = null
                    scope.launch {
                        val catalog = withContext(Dispatchers.IO) {
                            container.database.catalogDao().getById(target.catalogId)
                        }
                        if (catalog == null) {
                            errorMessage = "Catalog no longer configured."
                            return@launch
                        }
                        val auth = if (catalog.hasAuth) {
                            withContext(Dispatchers.IO) {
                                val user = container.secretStore.getSecret("catalog_user_${catalog.id}")
                                val pass = container.secretStore.getSecret("catalog_pass_${catalog.id}").orEmpty()
                                wtf.raz.noctu.opds.CatalogAuth(catalog.baseUrl, user, pass)
                            }
                        } else {
                            wtf.raz.noctu.opds.CatalogAuth(catalog.baseUrl)
                        }
                        container.opdsDownloadManager.refreshBook(
                            existingBook = target,
                            downloadUrl = target.catalogDownloadUrl,
                            basicAuth = auth,
                            catalogId = catalog.id,
                        ).onFailure {
                            errorMessage = it.message ?: "Could not refresh EPUB from catalog."
                        }
                    }
                }
            } else {
                null
            },
            onDelete = { deleteLinkedFile ->
                scope.launch {
                    try {
                        container.libraryRepository.deleteBook(target, deleteLinkedFile)
                        container.opdsDownloadManager.clearCompletedForBook(target.id)
                    } catch (error: java.io.IOException) {
                        errorMessage = error.message
                    } finally {
                        activeBookForSheet = null
                    }
                }
            },
        )
    }
}

@Composable
private fun HeaderIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(NoctuDimens.radiusSm))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = NoctuTheme.colors.ink,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun LibraryEmptyState(
    onBrowseCatalog: () -> Unit,
    onImportEpub: () -> Unit,
    onChooseLinkedFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography

    Column(
        modifier = modifier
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
            text = "No books yet",
            style = typography.sheetTitle.copy(fontSize = 24.sp),
            color = colors.inkStrong,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Connect an OPDS catalog, import EPUB files from your phone, or link a folder synced from another device.",
            style = typography.uiSmall.copy(fontSize = 14.sp, lineHeight = 22.sp),
            color = colors.inkMuted,
        )
        Spacer(Modifier.height(28.dp))

        NoctuButton(
            label = "Browse a catalog",
            onClick = onBrowseCatalog,
            tone = ButtonTone.PRIMARY,
            size = ButtonSize.MD,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))

        SettingsRow(
            title = "Import EPUB file",
            value = "",
            onClick = onImportEpub,
            showDivider = true,
        )
        SettingsRow(
            title = "Link a local folder",
            value = "",
            onClick = onChooseLinkedFolder,
            showDivider = false,
        )
    }
}

@Composable
private fun BookActionsSheet(
    book: BookEntity,
    container: AppContainer,
    syncConfigured: Boolean,
    onDismiss: () -> Unit,
    onToggleFinished: () -> Unit,
    onSyncNow: (() -> Unit)?,
    onRefreshFromCatalog: (() -> Unit)? = null,
    onDelete: (deleteUnderlyingLinkedFile: Boolean) -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    var deleteLinkedFile by remember { mutableStateOf(false) }
    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, book.coverPath) {
        value = withContext(Dispatchers.IO) {
            container.bookStorage.decodeCoverBitmap(book.coverPath)?.asImageBitmap()
        }
    }
    val statusText = when (book.status) {
        BookStatus.UNREAD -> "Unread"
        BookStatus.FINISHED -> "Finished"
        BookStatus.READING -> "${(book.progressPercent * 100f).roundToInt()}%"
    }
    val metaText = listOf(statusText, buildBookMeta(book)).joinToString("   ")

    NoctuSheetOverlay(onDismiss = onDismiss) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ClothboundCover(
                title = book.title,
                coverBitmap = coverBitmap,
                width = 42.dp,
                height = 63.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = book.title,
                    style = typography.bookTitle,
                    color = colors.inkStrong,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = book.author,
                    style = typography.uiSmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = metaText,
                    style = typography.uiMeta,
                    color = colors.inkStatus,
                    maxLines = 1,
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

        SheetActionRow(
            icon = NoctuIcons.CheckCircle,
            label = if (book.status == BookStatus.FINISHED) "Mark as unread" else "Mark as finished",
            onClick = onToggleFinished,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

        if (syncConfigured && onSyncNow != null) {
            SheetActionRow(
                icon = NoctuIcons.RefreshSync,
                label = "Sync progress now",
                trailing = book.lastSyncedAt?.let { "Last synced ${formatRelativeAge(it)}" },
                onClick = onSyncNow,
            )
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
        }

        if (onRefreshFromCatalog != null) {
            SheetActionRow(
                icon = NoctuIcons.RefreshSync,
                label = "Refresh EPUB from catalog",
                onClick = onRefreshFromCatalog,
            )
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onDelete(deleteLinkedFile) }
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = NoctuIcons.Trash,
                contentDescription = null,
                tint = colors.danger,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = if (book.sourceType == BookSourceType.LINKED && deleteLinkedFile) {
                    "Delete EPUB from device"
                } else {
                    "Remove from Library"
                },
                style = typography.uiBase,
                color = colors.danger,
            )
        }

        if (book.sourceType == BookSourceType.LINKED) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { deleteLinkedFile = !deleteLinkedFile }
                    .padding(start = 30.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(15.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (deleteLinkedFile) colors.danger else colors.ground)
                        .border(
                            1.dp,
                            if (deleteLinkedFile) colors.danger else colors.border,
                            RoundedCornerShape(3.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (deleteLinkedFile) {
                        Icon(
                            imageVector = NoctuIcons.Check,
                            contentDescription = null,
                            tint = colors.ground,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
                Text(
                    text = "Also delete EPUB from linked folder",
                    style = typography.uiMeta.copy(fontSize = 12.sp),
                    color = colors.inkMuted,
                )
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    trailing: String? = null,
) {
    val colors = NoctuTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = NoctuTheme.typography.uiBase,
                color = colors.inkStrong,
            )
        }
        if (!trailing.isNullOrEmpty()) {
            Text(
                text = trailing,
                style = NoctuTheme.typography.uiMeta.copy(fontSize = 12.sp),
                color = colors.inkMuted,
            )
        }
    }
}

private fun buildBookMeta(book: BookEntity): String {
    val syncAt = book.lastSyncedAt
    if (syncAt != null) {
        val device = book.lastSyncDevice?.take(12)?.takeIf { it.isNotBlank() } ?: "Synced"
        return "$device  ${formatRelativeAge(syncAt)}"
    }
    return when (book.sourceType) {
        BookSourceType.LINKED -> "Linked folder"
        BookSourceType.MANAGED -> book.lastReadAt?.let { formatRelativeAge(it) } ?: "On device"
    }
}

private fun latestSyncLabel(books: List<BookEntity>): String {
    val latest = books.mapNotNull { it.lastSyncedAt }.maxOrNull() ?: return "Ready to sync"
    return "Synced ${formatRelativeAge(latest)}"
}
