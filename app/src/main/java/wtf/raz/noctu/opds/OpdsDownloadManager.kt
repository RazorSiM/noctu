package wtf.raz.noctu.opds

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import wtf.raz.noctu.core.async.KeyedMutex
import wtf.raz.noctu.core.async.awaitResponse
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.epub.EpubException
import wtf.raz.noctu.library.BookStorage
import wtf.raz.noctu.library.LibraryRepository
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import wtf.raz.noctu.core.async.HttpFailure
import wtf.raz.noctu.core.async.safeHttpOperation
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Race-free OPDS EPUB downloader with per-URL deduplication, `.part` atomic staging,
 * and Room transaction registration.
 */
class OpdsDownloadManager(
    httpClient: OkHttpClient,
    private val bookStorage: BookStorage,
    private val libraryRepository: LibraryRepository,
    private val onBookRefreshed: (bookId: String) -> Unit = {},
) {
    private val httpClient = httpClient.forCatalogRequests()
    private val downloadMutex = KeyedMutex<String>()
    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()

    fun clearCompletedForBook(bookId: String) {
        _downloads.update { map ->
            map.filterValues { state ->
                !(state is DownloadState.Completed && state.bookId == bookId)
            }
        }
    }

    suspend fun downloadBook(
        entry: OpdsBookEntry,
        basicAuth: CatalogAuth? = null,
        catalogId: String? = null,
    ): Result<BookEntity> = runCatching {
        downloadMutex.withLock(entry.epubDownloadUrl) {
            val existingState = _downloads.value[entry.epubDownloadUrl]
            if (existingState is DownloadState.Completed) {
                libraryRepository.findMatchingBook(entry.title, entry.author)?.let { return@withLock it }
            }

            _downloads.update { it + (entry.epubDownloadUrl to DownloadState.Downloading(0)) }
            val stagedFile = bookStorage.createStagedFile("dl_${UUID.randomUUID()}.epub.part")

            try {
                downloadToStagedFile(entry.epubDownloadUrl, stagedFile, basicAuth)

                val safeName = entry.title.replace(SAFE_FILENAME_REGEX, "_") + ".epub"
                val registered = safeHttpOperation("Register downloaded EPUB") {
                    try {
                        libraryRepository.registerDownloadedFile(
                            stagedFile = stagedFile,
                            fileName = safeName,
                            catalogId = catalogId,
                            catalogEntryId = entry.id,
                            catalogDownloadUrl = entry.epubDownloadUrl,
                            fallbackSeries = entry.series,
                            fallbackSeriesIndex = entry.seriesIndex,
                        )
                    } catch (error: EpubException) {
                        throw HttpFailure(error.message ?: "Invalid EPUB file")
                    }
                }
                _downloads.update { it + (entry.epubDownloadUrl to DownloadState.Completed(registered.id)) }
                registered
            } catch (error: Exception) {
                stagedFile.delete()
                _downloads.update {
                    when (error) {
                        is CancellationException -> it - entry.epubDownloadUrl
                        is HttpFailure -> it + (entry.epubDownloadUrl to DownloadState.Failed(error.message.orEmpty()))
                        else -> it + (entry.epubDownloadUrl to DownloadState.Failed("Catalog download failed"))
                    }
                }
                throw error
            }
        }
    }.onFailure { if (it is CancellationException) throw it }

    /** Re-downloads an updated EPUB from its catalog URL and replaces the local file while preserving progress. */
    suspend fun refreshBook(
        existingBook: BookEntity,
        downloadUrl: String,
        entry: OpdsBookEntry? = null,
        basicAuth: CatalogAuth? = null,
        catalogId: String? = null,
    ): Result<BookEntity> = runCatching {
        downloadMutex.withLock(downloadUrl) {
            _downloads.update { it + (downloadUrl to DownloadState.Downloading(0)) }
            val stagedFile = bookStorage.createStagedFile("refresh_${UUID.randomUUID()}.epub.part")
            try {
                downloadToStagedFile(downloadUrl, stagedFile, basicAuth)
                val safeName = (entry?.title ?: existingBook.title).replace(SAFE_FILENAME_REGEX, "_") + ".epub"
                val updated = safeHttpOperation("Refresh EPUB") {
                    try {
                        libraryRepository.refreshManagedBook(
                            existingBook = existingBook,
                            stagedFile = stagedFile,
                            fileName = safeName,
                            catalogEntry = entry,
                            catalogId = catalogId ?: existingBook.catalogId,
                        )
                    } catch (error: EpubException) {
                        throw HttpFailure(error.message ?: "Invalid EPUB file")
                    }
                }
                onBookRefreshed(updated.id)
                _downloads.update { it + (downloadUrl to DownloadState.Completed(updated.id)) }
                updated
            } catch (error: Exception) {
                stagedFile.delete()
                _downloads.update {
                    when (error) {
                        is CancellationException -> it - downloadUrl
                        is HttpFailure -> it + (downloadUrl to DownloadState.Failed(error.message.orEmpty()))
                        else -> it + (downloadUrl to DownloadState.Failed("Catalog refresh failed"))
                    }
                }
                throw error
            }
        }
    }.onFailure { if (it is CancellationException) throw it }

    private suspend fun downloadToStagedFile(
        url: String,
        stagedFile: java.io.File,
        basicAuth: CatalogAuth?,
    ) {
        safeHttpOperation("Catalog download") {
            val request = Request.Builder().url(url)
                .tag(CatalogAuth::class.java, basicAuth)
                .build()
            httpClient.newCall(request).awaitResponse().use { resp ->
                resp.requireCatalogSuccess("Catalog download")
                val body = resp.body ?: throw HttpFailure("Catalog download returned an empty EPUB response")
                val totalBytes = body.contentLength()
                withContext(Dispatchers.IO) {
                    body.byteStream().use { input ->
                        FileOutputStream(stagedFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var lastReportedPct = -1
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buf)
                                if (read < 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                val pct = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                } else {
                                    50
                                }
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    _downloads.update {
                                        it + (url to DownloadState.Downloading(pct))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val SAFE_FILENAME_REGEX = Regex("[^A-Za-z0-9._-]")
    }
}
