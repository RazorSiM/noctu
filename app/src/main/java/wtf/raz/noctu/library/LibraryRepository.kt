package wtf.raz.noctu.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import wtf.raz.noctu.core.db.BookDao
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookSourceType
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.db.NoctuDatabase
import wtf.raz.noctu.opds.OpdsBookEntry
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

enum class LibraryFilter(val label: String) {
    ALL("All"),
    READING("Reading"),
    UNREAD("Unread"),
    FINISHED("Finished"),
}

enum class LibrarySort(val label: String) {
    RECENTLY_READ("Recently read"),
    TITLE("Title"),
    AUTHOR("Author"),
    SERIES("Series"),
    PROGRESS("Progress"),
}

data class LibraryCounts(
    val all: Int = 0,
    val reading: Int = 0,
    val unread: Int = 0,
    val finished: Int = 0,
)

/** Single source of truth for Library Books, manual imports, Linked Folder scans, and safe deletion. */
class LibraryRepository(
    private val context: Context,
    private val database: NoctuDatabase,
    private val bookStorage: BookStorage,
) {
    private val bookDao: BookDao = database.bookDao()
    private val scanMutex = Mutex()

    fun observeBooks(
        filter: LibraryFilter,
        query: String,
        sort: LibrarySort = LibrarySort.RECENTLY_READ,
    ): Flow<List<BookEntity>> {
        val trimmed = query.trim()
        return bookDao.observeVisibleBooks().map { books ->
            val filtered = books.filter { book ->
                val matchesFilter = when (filter) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.READING -> book.status == BookStatus.READING
                    LibraryFilter.UNREAD -> book.status == BookStatus.UNREAD
                    LibraryFilter.FINISHED -> book.status == BookStatus.FINISHED
                }
                val matchesQuery = trimmed.isEmpty() ||
                    book.title.contains(trimmed, ignoreCase = true) ||
                    book.author.contains(trimmed, ignoreCase = true)
                matchesFilter && matchesQuery
            }
            when (sort) {
                LibrarySort.RECENTLY_READ -> filtered
                LibrarySort.TITLE -> filtered.sortedBy { it.title.lowercase() }
                LibrarySort.AUTHOR -> filtered.sortedWith(compareBy({ it.author.lowercase() }, { it.title.lowercase() }))
                LibrarySort.SERIES -> filtered.sortedWith(
                    compareBy<BookEntity>(
                        { it.series.isNullOrBlank() },
                        { it.series?.lowercase().orEmpty() },
                        { it.seriesIndex ?: Float.MAX_VALUE },
                        { it.title.lowercase() },
                    ),
                )
                LibrarySort.PROGRESS -> filtered.sortedWith(
                    compareByDescending<BookEntity> { it.progressPercent }.thenBy { it.title.lowercase() },
                )
            }
        }
    }

    suspend fun setBookFinished(book: BookEntity, finished: Boolean) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (finished) {
            bookDao.updateProgress(
                bookId = book.id,
                chapterIndex = book.currentChapterIndex,
                charOffset = book.currentCharOffset,
                progressPercent = 1f,
                status = BookStatus.FINISHED,
                lastReadAt = now,
            )
        } else {
            bookDao.updateProgress(
                bookId = book.id,
                chapterIndex = 0,
                charOffset = 0,
                progressPercent = 0f,
                status = BookStatus.UNREAD,
                lastReadAt = book.lastReadAt ?: now,
            )
        }
    }

    fun observeCounts(): Flow<LibraryCounts> = bookDao.observeVisibleBooks().map { books ->
        LibraryCounts(
            all = books.size,
            reading = books.count { it.status == BookStatus.READING },
            unread = books.count { it.status == BookStatus.UNREAD },
            finished = books.count { it.status == BookStatus.FINISHED },
        )
    }

    suspend fun importFromUri(uri: Uri): BookEntity = withContext(Dispatchers.IO) {
        registerManagedBook(bookStorage.importManagedEpub(uri))
    }

    suspend fun registerDownloadedFile(
        stagedFile: File,
        fileName: String,
        catalogId: String? = null,
        catalogEntryId: String? = null,
        catalogDownloadUrl: String? = null,
        fallbackSeries: String? = null,
        fallbackSeriesIndex: Float? = null,
    ): BookEntity = withContext(Dispatchers.IO) {
        registerManagedBook(
            imported = bookStorage.finalizeManagedFile(stagedFile = stagedFile, originalFileName = fileName),
            catalogId = catalogId,
            catalogEntryId = catalogEntryId,
            catalogDownloadUrl = catalogDownloadUrl,
            fallbackSeries = fallbackSeries,
            fallbackSeriesIndex = fallbackSeriesIndex,
        )
    }

    suspend fun refreshManagedBook(
        existingBook: BookEntity,
        stagedFile: File,
        fileName: String,
        catalogEntry: OpdsBookEntry? = null,
        catalogId: String? = null,
    ): BookEntity = withContext(Dispatchers.IO) {
        val imported = bookStorage.finalizeManagedFile(stagedFile = stagedFile, originalFileName = fileName)
        val series = imported.series ?: catalogEntry?.series ?: existingBook.series
        val seriesIndex = imported.seriesIndex ?: catalogEntry?.seriesIndex ?: existingBook.seriesIndex
        val resolvedCatalogId = catalogId ?: existingBook.catalogId
        val resolvedEntryId = catalogEntry?.id ?: existingBook.catalogEntryId
        val resolvedDownloadUrl = catalogEntry?.epubDownloadUrl ?: existingBook.catalogDownloadUrl
        database.withTransaction {
            bookDao.updateRefreshedBook(
                bookId = existingBook.id,
                fileUri = imported.fileUri,
                title = imported.title,
                author = imported.author,
                coverPath = imported.coverPath,
                partialMd5 = imported.partialMd5,
                filenameHash = imported.filenameHash,
                totalCharLength = imported.totalCharLength,
                series = series,
                seriesIndex = seriesIndex,
                catalogId = resolvedCatalogId,
                catalogEntryId = resolvedEntryId,
                catalogDownloadUrl = resolvedDownloadUrl,
            )
        }
        bookStorage.deleteManagedFiles(
            existingBook.fileUri,
            existingBook.coverPath.takeIf { imported.coverPath != null && it != imported.coverPath },
        )
        bookDao.getById(existingBook.id) ?: existingBook.copy(
            fileUri = imported.fileUri,
            title = imported.title,
            author = imported.author,
            coverPath = imported.coverPath ?: existingBook.coverPath,
            partialMd5 = imported.partialMd5,
            filenameHash = imported.filenameHash,
            totalCharLength = imported.totalCharLength,
            series = series,
            seriesIndex = seriesIndex,
            catalogId = resolvedCatalogId,
            catalogEntryId = resolvedEntryId,
            catalogDownloadUrl = resolvedDownloadUrl,
        )
    }

    private suspend fun registerManagedBook(
        imported: ImportedEpubMetadata,
        catalogId: String? = null,
        catalogEntryId: String? = null,
        catalogDownloadUrl: String? = null,
        fallbackSeries: String? = null,
        fallbackSeriesIndex: Float? = null,
    ): BookEntity {
        val existing = bookDao.findImportDuplicate(imported.partialMd5)
        if (existing != null) {
            bookStorage.deleteManagedFiles(imported.fileUri, imported.coverPath)
            if (existing.hidden) {
                bookDao.markHidden(existing.id, false)
                return existing.copy(hidden = false)
            }
            return existing
        }

        val entity = BookEntity(
            id = imported.id,
            sourceType = BookSourceType.MANAGED,
            fileUri = imported.fileUri,
            title = imported.title,
            author = imported.author,
            coverPath = imported.coverPath,
            partialMd5 = imported.partialMd5,
            filenameHash = imported.filenameHash,
            totalCharLength = imported.totalCharLength,
            lastReadAt = System.currentTimeMillis(),
            series = imported.series ?: fallbackSeries,
            seriesIndex = imported.seriesIndex ?: fallbackSeriesIndex,
            catalogId = catalogId,
            catalogEntryId = catalogEntryId,
            catalogDownloadUrl = catalogDownloadUrl,
        )
        database.withTransaction {
            bookDao.upsert(entity)
        }
        return entity
    }

    suspend fun scanLinkedFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            val scan = collectEpubUrisInTree(treeUri)
            val known = bookDao.getLinkedBooks()
            val knownByUri = known.associateBy { it.fileUri }
            val readable = HashSet<String>()
            val verifiedMissing = HashSet<String>()
            val inspected = ArrayList<ImportedEpubMetadata>()
            var complete = scan.complete

            val retainedCovers = HashSet<String>()
            var addedCount = 0
            var committed = false
            try {
                for ((uri, displayName) in scan.documents.values) {
                    coroutineContext.ensureActive()
                    val existing = knownByUri[uri.toString()]
                    if (existing?.contentSha256 != null) {
                        if (canRead(uri)) {
                            readable += existing.fileUri
                        } else {
                            verifiedMissing += existing.fileUri
                            complete = false
                        }
                        continue
                    }
                    try {
                        inspected += bookStorage.inspectLinkedEpub(uri, displayName)
                        if (existing != null) readable += existing.fileUri
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        if (existing != null) verifiedMissing += existing.fileUri
                        complete = false
                    }
                }

                val unseen = known.filter { it.fileUri !in scan.documents }
                val unseenUris = unseen.mapTo(HashSet()) { it.fileUri }
                if (!scan.complete) {
                    for (book in unseen.filter { it.folderLinked && belongsToTree(it.fileUri, treeUri) }) {
                        if (canRead(Uri.parse(book.fileUri))) readable += book.fileUri
                        else verifiedMissing += book.fileUri
                    }
                }

                // Match both sides of the scan before updating any URI. A second copy on either
                // side leaves the old history attached to its original Book.
                val fresh = inspected.filter { it.fileUri !in knownByUri }
                val candidates = fresh.associateWith { meta -> unseen.filter { it.matches(meta) } }
                val claimed = candidates.values.flatten().groupingBy { it.id }.eachCount()
                database.withTransaction {
                    known.forEach { book ->
                        val inTree = belongsToTree(book.fileUri, treeUri)
                        val found = book.fileUri in readable
                        val lost = book.fileUri in verifiedMissing || (scan.complete && book.fileUri in unseenUris)
                        if (lost) bookStorage.invalidateLinkedCache(book.fileUri)
                        val available = found || (book.available && !lost)
                        val linked = found || (book.folderLinked && inTree)
                        if (available != book.available || linked != book.folderLinked) {
                            bookDao.updateLinkedAvailability(book.id, available, linked)
                        }
                    }
                    for (meta in inspected) {
                        val exact = knownByUri[meta.fileUri]
                        val matches = candidates[meta].orEmpty()
                        val moved = matches.singleOrNull()?.takeIf { complete && claimed[it.id] == 1 }
                        val restored = exact ?: moved
                        if (restored != null) {
                            bookDao.restoreLinkedBook(
                                restored.id, meta.fileUri, meta.filenameHash, meta.contentSha256,
                                meta.coverPath.takeIf { restored.coverPath == null },
                            )
                            if (restored.coverPath == null) meta.coverPath?.let(retainedCovers::add)
                        } else if ((complete || matches.isEmpty()) && !bookDao.hasManagedCopy(meta.partialMd5)) {
                            bookDao.upsert(
                                BookEntity(
                                    id = meta.id,
                                    sourceType = BookSourceType.LINKED,
                                    fileUri = meta.fileUri,
                                    title = meta.title,
                                    author = meta.author,
                                    coverPath = meta.coverPath,
                                    partialMd5 = meta.partialMd5,
                                    filenameHash = meta.filenameHash,
                                    totalCharLength = meta.totalCharLength,
                                    contentSha256 = meta.contentSha256,
                                    series = meta.series,
                                    seriesIndex = meta.seriesIndex,
                                ),
                            )
                            meta.coverPath?.let(retainedCovers::add)
                            addedCount++
                        }
                    }
                }
                committed = true
            } finally {
                inspected.filter { !committed || it.coverPath !in retainedCovers }.forEach {
                    bookStorage.deleteManagedFiles(it.fileUri, it.coverPath)
                }
            }
            addedCount
        }
    }

    suspend fun unlinkFolderBooks() = withContext(Dispatchers.IO) {
        scanMutex.withLock { bookDao.unlinkFolderBooks() }
    }

    suspend fun deleteBook(
        book: BookEntity,
        deleteUnderlyingLinkedFile: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            val current = bookDao.getById(book.id) ?: return@withLock
            when (current.sourceType) {
                BookSourceType.MANAGED -> {
                    bookStorage.deleteManagedFiles(current.fileUri, current.coverPath)
                    database.withTransaction {
                        database.syncQueueDao().deleteForBook(current.id)
                        bookDao.deleteById(current.id)
                    }
                }
                BookSourceType.LINKED -> {
                    if (deleteUnderlyingLinkedFile) {
                        val uri = Uri.parse(current.fileUri)
                        val deleted = try {
                            DocumentsContract.deleteDocument(context.contentResolver, uri)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            false
                        }
                        if (!deleted || canRead(uri)) {
                            throw IOException("Could not delete the EPUB from the Linked Folder. The provider may deny deletion.")
                        }
                        bookStorage.invalidateLinkedCache(current.fileUri)
                        bookDao.updateLinkedAvailability(current.id, available = false, linked = current.folderLinked)
                    }
                    bookDao.markHidden(current.id)
                }
            }
        }
    }

    suspend fun findMatchingBook(title: String, author: String): BookEntity? = withContext(Dispatchers.IO) {
        bookDao.getVisibleBooks().firstOrNull { it.matchesCatalogBook(title, author) }
    }

    private fun BookEntity.matches(meta: ImportedEpubMetadata): Boolean =
        if (contentSha256 != null) contentSha256 == meta.contentSha256
        else partialMd5 == meta.partialMd5 && title == meta.title && author == meta.author &&
            totalCharLength == meta.totalCharLength

    private fun belongsToTree(fileUri: String, treeUri: Uri): Boolean {
        val uri = Uri.parse(fileUri)
        return uri.authority == treeUri.authority &&
            runCatching { DocumentsContract.getTreeDocumentId(uri) == DocumentsContract.getTreeDocumentId(treeUri) }
                .getOrDefault(false)
    }

    private fun canRead(uri: Uri): Boolean = try {
        bookStorage.canReadLinkedEpub(uri)
    } catch (_: IOException) {
        false
    } catch (error: CancellationException) {
        throw error
    } catch (_: RuntimeException) {
        false
    }

    private data class FolderScan(
        val documents: Map<String, Pair<Uri, String>>,
        val complete: Boolean,
    )

    private suspend fun collectEpubUrisInTree(treeUri: Uri): FolderScan {
        val results = LinkedHashMap<String, Pair<Uri, String>>()
        val queue = ArrayDeque<String>()
        val visited = HashSet<String>()
        queue.add(DocumentsContract.getTreeDocumentId(treeUri))
        var complete = true

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )

        while (queue.isNotEmpty()) {
            coroutineContext.ensureActive()
            val parentId = queue.removeFirst()
            if (!visited.add(parentId)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            try {
                val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
                if (cursor == null) {
                    complete = false
                    continue
                }
                cursor.use {
                    val idCol = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)

                    while (it.moveToNext()) {
                        val docId = it.getString(idCol)
                        if (docId == null) {
                            complete = false
                            continue
                        }
                        val name = it.getString(nameCol).orEmpty()
                        val mime = it.getString(mimeCol).orEmpty()
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.addLast(docId)
                        } else if (name.endsWith(".epub", ignoreCase = true) || mime == "application/epub+zip") {
                            val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            results[uri.toString()] = uri to name
                        }
                    }
                    if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                        it.extras.containsKey(DocumentsContract.EXTRA_ERROR)
                    ) complete = false
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: RuntimeException) {
                complete = false
            }
        }
        return FolderScan(results, complete)
    }
}

internal fun BookEntity.matchesCatalogBook(title: String, author: String): Boolean {
    val trimmedAuthor = author.trim()
    return available &&
        this.title.equals(title.trim(), ignoreCase = true) &&
        (trimmedAuthor.isBlank() || trimmedAuthor == "Unknown author" || this.author.contains(trimmedAuthor, ignoreCase = true))
}

internal fun BookEntity.matchesCatalogEntry(entry: OpdsBookEntry, catalogId: String? = null): Boolean {
    if (!available) return false
    if (!catalogEntryId.isNullOrBlank() && catalogEntryId == entry.id &&
        (this.catalogId == null || catalogId == null || this.catalogId == catalogId)
    ) {
        return true
    }
    return matchesCatalogBook(entry.title, entry.author)
}
