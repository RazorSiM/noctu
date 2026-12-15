package wtf.raz.noctu.kosync

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import wtf.raz.noctu.core.async.HttpFailure
import wtf.raz.noctu.core.async.KeyedMutex
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.db.NoctuDatabase
import wtf.raz.noctu.core.db.SyncObservationEntity
import wtf.raz.noctu.core.db.SyncQueueEntity
import wtf.raz.noctu.core.prefs.AppPreferences
import wtf.raz.noctu.core.prefs.AppPreferencesRepository
import wtf.raz.noctu.core.prefs.KoSyncHashMode
import wtf.raz.noctu.core.security.SecretStore
import wtf.raz.noctu.core.util.formatRemoteTimestamp
import wtf.raz.noctu.core.util.sha256Hex
import wtf.raz.noctu.epub.EpubParser
import wtf.raz.noctu.library.BookStorage
import wtf.raz.noctu.renderer.KoSyncLocationMapper
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Coordinates race-free KOReader `kosync` pull/push operations per book via [KeyedMutex],
 * evaluates Sync Conflicts, and manages the offline WorkManager retry queue.
 */
class KoSyncCoordinator(
    private val context: Context,
    private val database: NoctuDatabase,
    private val appPreferences: AppPreferencesRepository,
    private val secretStore: SecretStore,
    private val client: KoSyncClient,
    private val bookMutex: KeyedMutex<String>,
    private val bookStorage: BookStorage? = null,
    private val scheduleOfflineWork: (bookId: String) -> Unit = { id ->
        enqueueDefaultWork(context, id)
    },
) {
    sealed interface PullOutcome {
        data object NotConfigured : PullOutcome
        data object NoRemoteProgress : PullOutcome
        data object UpToDate : PullOutcome
        data class AutoJump(val percent: Float, val xpointer: String?, val deviceName: String) : PullOutcome
        data class Conflict(val prompt: SyncConflictPrompt) : PullOutcome
        data class Error(val message: String) : PullOutcome
    }

    data class LibrarySyncSummary(val pulled: Int, val pushed: Int, val errors: Int)

    suspend fun testConnection(): Result<Unit> {
        val prefs = appPreferences.preferences.first()
        val passMd5 = secretStore.getSecret(KOSYNC_PASSWORD_MD5_KEY).orEmpty()
        if (prefs.koSyncServerUrl.isBlank() || prefs.koSyncUsername.isBlank() || passMd5.isBlank()) {
            return Result.failure(IllegalStateException("Enter server URL, username, and password first."))
        }
        return client.testAuth(prefs.koSyncServerUrl, prefs.koSyncUsername, passMd5)
    }

    suspend fun pullOnOpen(
        book: BookEntity,
        estimatedTotalPages: Int,
        currentPercentOverride: Float? = null,
    ): PullOutcome = pull(book, estimatedTotalPages, currentPercentOverride, alwaysConfirm = false)

    suspend fun pullFromServer(book: BookEntity, estimatedTotalPages: Int): PullOutcome =
        pull(book, estimatedTotalPages, currentPercentOverride = null, alwaysConfirm = true)

    private val json = Json { ignoreUnknownKeys = true }
    private val queue get() = database.syncQueueDao()
    private val observations get() = database.syncObservationDao()

    private class Destination(
        val prefs: AppPreferences,
        val key: String,
        val password: String,
        val document: String,
    ) {
        fun owns(item: SyncQueueEntity): Boolean = key == item.destination && document == item.docHash
    }

    private sealed interface Replay {
        data object Done : Replay
        data object Held : Replay
        data class Retry(val error: Throwable) : Replay
    }

    private suspend fun pull(
        book: BookEntity,
        estimatedTotalPages: Int,
        currentPercentOverride: Float?,
        alwaysConfirm: Boolean,
    ): PullOutcome = bookMutex.withLock(book.id) {
        val target = destination(book) ?: return@withLock PullOutcome.NotConfigured
        val pending = queue.getForBook(book.id)
        val remote = read(target).getOrElse {
            return@withLock PullOutcome.Error(it.message ?: "Sync pull failed")
        }
        if (!stillConfigured(book, target)) return@withLock PullOutcome.NotConfigured

        val held = pending != null && (
            pending.held || !target.owns(pending) || conflicts(pending, remote) ||
                (alwaysConfirm && remote != null && !sameProgress(pending, remote))
            )
        val remoteDevice = remote?.device?.takeIf { it.isNotBlank() } ?: "KOReader"
        database.withTransaction {
            observe(book.id, target, snapshot(remote))
            if (held && !pending.held) queue.upsert(pending.copy(held = true))
            if (remote != null) {
                database.bookDao().updateSyncMeta(book.id, System.currentTimeMillis(), remoteDevice)
            }
        }
        if (remote == null) {
            return@withLock when {
                held -> PullOutcome.Error("Local progress is held. Choose Upload this device’s progress to publish it.")
                alwaysConfirm -> PullOutcome.NoRemoteProgress
                else -> PullOutcome.UpToDate
            }
        }

        val remotePct = remote.percentage?.coerceIn(0f, 1f) ?: return@withLock PullOutcome.UpToDate
        val localPct = (currentPercentOverride ?: book.progressPercent).coerceIn(0f, 1f)
        val ahead = remotePct > localPct + 0.005f
        val earlierOnAnotherDevice = remotePct < localPct - 0.005f &&
            remote.deviceId != deviceId(book.id) && remote.device != target.prefs.koSyncDeviceName
        val jumpAutomatically = ahead && target.prefs.koSyncAutoJumpRemoteAhead
        val compareOnOpen = pending == null && (earlierOnAnotherDevice || (ahead && !jumpAutomatically))
        return@withLock when {
            held || alwaysConfirm || compareOnOpen ->
                PullOutcome.Conflict(
                    SyncConflictPrompt(
                        deviceName = remoteDevice,
                        remotePercent = remotePct,
                        remoteEstimatedPage = (remotePct * estimatedTotalPages.coerceAtLeast(1))
                            .roundToInt().coerceAtLeast(1),
                        remoteXPointer = remote.progress,
                        timestampLabel = formatRemoteTimestamp(remote.timestamp),
                        destination = target.key,
                        documentHash = target.document,
                    ),
                )
            pending == null && jumpAutomatically -> PullOutcome.AutoJump(remotePct, remote.progress, remoteDevice)
            else -> PullOutcome.UpToDate
        }
    }

    suspend fun acceptServerProgress(book: BookEntity, prompt: SyncConflictPrompt): Boolean =
        bookMutex.withLock(book.id) {
            if (!isCurrentPrompt(book, prompt)) return@withLock false
            queue.deleteForBook(book.id)
            true
        }

    suspend fun keepLocalProgress(book: BookEntity, prompt: SyncConflictPrompt): Boolean =
        bookMutex.withLock(book.id) {
            if (!isCurrentPrompt(book, prompt)) return@withLock false
            queue.getForBook(book.id)?.let { queue.upsert(it.copy(held = true)) }
            true
        }

    suspend fun pushProgress(
        book: BookEntity,
        xpointer: String,
        percentage: Float,
        explicitlyAuthorized: Boolean = false,
        prompt: SyncConflictPrompt? = null,
    ): Result<Unit> = bookMutex.withLock(book.id) {
        val target = destination(book)
            ?: return@withLock Result.failure(HttpFailure("Configure a Sync Server to upload Reading Progress"))
        if (prompt != null && (prompt.destination != target.key || prompt.documentHash != target.document)) {
            return@withLock Result.failure(settingsChanged())
        }
        val previous = queue.getForBook(book.id)
        if (!explicitlyAuthorized && previous != null && !target.owns(previous)) {
            queue.upsert(previous.copy(held = true))
            return@withLock Result.failure(heldUpload())
        }
        val baseline = if (!explicitlyAuthorized && previous != null) previous.baseline
            else observations.getSnapshot(book.id, target.key, target.document)
        val pending = SyncQueueEntity(
            bookId = book.id,
            docHash = target.document,
            progressXPointer = xpointer,
            percentage = percentage.coerceIn(0f, 1f),
            updatedAt = System.currentTimeMillis(),
            destination = target.key,
            baseline = baseline,
            held = !explicitlyAuthorized && previous?.held == true,
        )
        queue.upsert(pending)
        val outcome = try {
            if (explicitlyAuthorized) send(book, target, pending) else replay(book, target, pending)
        } catch (error: CancellationException) {
            if (!pending.held) scheduleOfflineWork(book.id)
            throw error
        }
        when (outcome) {
            Replay.Done -> Result.success(Unit)
            Replay.Held -> Result.failure(heldUpload())
            is Replay.Retry -> {
                scheduleOfflineWork(book.id)
                Result.failure(outcome.error)
            }
        }
    }

    suspend fun flushOfflineQueue(): Int {
        var retryable = 0
        for (item in queue.getAllOnce()) {
            bookMutex.withLock(item.bookId) {
                val latest = queue.getForBook(item.bookId) ?: return@withLock
                val book = database.bookDao().getById(item.bookId)
                if (book == null) {
                    queue.deleteForBook(item.bookId)
                    return@withLock
                }
                val target = destination(book) ?: return@withLock
                if (replay(book, target, latest) is Replay.Retry) {
                    queue.incrementAttempts(item.bookId)
                    retryable++
                }
            }
        }
        return retryable
    }

    /** Two-way library sync: flushes outbound queue, then pulls remote progress for all visible books. */
    suspend fun syncLibrary(): LibrarySyncSummary {
        val pendingBefore = queue.getAllOnce().size
        val remainingRetryable = flushOfflineQueue()
        val pushed = (pendingBefore - remainingRetryable).coerceAtLeast(0)
        var pulled = 0
        var errors = remainingRetryable
        val books = withContext(Dispatchers.IO) {
            database.bookDao().getVisibleBooks().filter { it.available }
        }
        for (book in books) {
            val res = syncBookFromLibrary(book.id)
            if (res.isSuccess) {
                if (res.getOrDefault(false)) pulled++
            } else {
                errors++
            }
        }
        return LibrarySyncSummary(pulled = pulled, pushed = pushed, errors = errors)
    }

    /** Flushes any pending non-held upload for [bookId], then pulls remote progress if ahead. */
    suspend fun syncSingleBook(bookId: String): Result<Unit> {
        bookMutex.withLock(bookId) {
            val latest = queue.getForBook(bookId)
            val book = database.bookDao().getById(bookId)
            if (latest != null && !latest.held && book != null) {
                val target = destination(book)
                if (target != null && replay(book, target, latest) is Replay.Retry) {
                    queue.incrementAttempts(bookId)
                    scheduleOfflineWork(bookId)
                }
            }
        }
        return syncBookFromLibrary(bookId).map { Unit }
    }

    /** Pushes finished (`1.0`) or unread (`0.0`) state to kosync when configured. */
    suspend fun pushBookStatus(book: BookEntity, finished: Boolean): Result<Unit> {
        val targetPct = if (finished) 1f else 0f
        val xpointer = withContext(Dispatchers.IO) {
            if (finished && bookStorage != null) {
                runCatching {
                    bookStorage.openArchive(book.fileUri).use { archive ->
                        val epub = EpubParser.parseBook(archive)
                        val lastDoc = epub.spine.size.coerceAtLeast(1)
                        "/body/DocFragment[$lastDoc]/body/p[1]/text().0"
                    }
                }.getOrDefault("/body/DocFragment[1]/body/p[1]/text().0")
            } else {
                "/body/DocFragment[1]/body/p[1]/text().0"
            }
        }
        return pushProgress(
            book = book,
            xpointer = xpointer,
            percentage = targetPct,
            explicitlyAuthorized = true,
        )
    }

    private suspend fun syncBookFromLibrary(bookId: String): Result<Boolean> = bookMutex.withLock(bookId) {
        val book = database.bookDao().getById(bookId) ?: return@withLock Result.success(false)
        val target = destination(book) ?: return@withLock Result.success(false)
        if (queue.getForBook(book.id) != null) return@withLock Result.success(false)

        val remote = read(target).getOrElse { return@withLock Result.failure(it) }
            ?: return@withLock Result.success(false)
        if (!stillConfigured(book, target)) return@withLock Result.success(false)

        val remoteDevice = remote.device?.takeIf { it.isNotBlank() } ?: "KOReader"
        val remotePct = remote.percentage?.coerceIn(0f, 1f)
        val shouldApply = remotePct != null && (
            remotePct > book.progressPercent + 0.005f ||
                (remotePct >= 0.995f && book.status != BookStatus.FINISHED)
            )

        val resolvedLoc = if (shouldApply && bookStorage != null) {
            withContext(Dispatchers.IO) {
                runCatching {
                    bookStorage.openArchive(book.fileUri).use { archive ->
                        val epub = EpubParser.parseBook(archive)
                        val counts = EpubParser.estimateChapterCharLengths(archive, epub.spine)
                        KoSyncLocationMapper.fromRemoteProgress(remote.progress, remotePct!!, counts)
                    }
                }.getOrNull()
            }
        } else {
            null
        }

        var updated = false
        database.withTransaction {
            observe(book.id, target, snapshot(remote))
            database.bookDao().updateSyncMeta(book.id, System.currentTimeMillis(), remoteDevice)
            if (shouldApply) {
                val pct = remotePct!!
                val newStatus = when {
                    pct >= 0.995f -> BookStatus.FINISHED
                    pct > 0f -> BookStatus.READING
                    else -> BookStatus.UNREAD
                }
                database.bookDao().updateProgress(
                    bookId = book.id,
                    chapterIndex = resolvedLoc?.chapterIndex ?: book.currentChapterIndex,
                    charOffset = resolvedLoc?.charOffset ?: book.currentCharOffset,
                    progressPercent = pct,
                    status = newStatus,
                    lastReadAt = remote.timestamp?.let { it * 1000L } ?: System.currentTimeMillis(),
                )
                updated = true
            }
        }
        Result.success(updated)
    }

    private suspend fun replay(book: BookEntity, target: Destination, pending: SyncQueueEntity): Replay {
        if (pending.held) return Replay.Held
        if (!target.owns(pending)) {
            queue.upsert(pending.copy(held = true))
            return Replay.Held
        }
        val remote = read(target).getOrElse { return Replay.Retry(it) }
        if (!stillConfigured(book, target)) return Replay.Retry(settingsChanged())
        val observed = snapshot(remote)
        if (conflicts(pending, remote)) {
            database.withTransaction {
                queue.upsert(pending.copy(held = true))
                observe(book.id, target, observed)
            }
            return Replay.Held
        }
        if (sameProgress(pending, remote)) {
            acknowledge(book, target, remote?.device.orEmpty(), observed)
            return Replay.Done
        }
        val checked = pending.copy(baseline = observed)
        database.withTransaction {
            observe(book.id, target, observed)
            queue.upsert(checked)
        }
        return send(book, target, checked)
    }

    private suspend fun send(book: BookEntity, target: Destination, pending: SyncQueueEntity): Replay {
        if (!stillConfigured(book, target)) return Replay.Retry(settingsChanged())
        val payload = KoSyncPushPayload(
            document = pending.docHash,
            progress = pending.progressXPointer,
            percentage = pending.percentage,
            device = target.prefs.koSyncDeviceName,
            deviceId = deviceId(book.id),
        )
        val stored = client.pushProgress(
            target.prefs.koSyncServerUrl, target.prefs.koSyncUsername, target.password, payload,
        ).getOrElse { return Replay.Retry(it) }
        val expected = KoSyncRemoteProgress(
            progress = payload.progress,
            percentage = payload.percentage,
            device = payload.device,
            deviceId = payload.deviceId,
        )
        val observed = if (stored == null) "upload:" + snapshot(expected) else snapshot(stored)
        acknowledge(book, target, payload.device, observed)
        return Replay.Done
    }

    private suspend fun acknowledge(book: BookEntity, target: Destination, device: String, snapshot: String) {
        database.withTransaction {
            queue.deleteForBook(book.id)
            if (database.bookDao().getById(book.id) != null) {
                observe(book.id, target, snapshot)
                database.bookDao().updateSyncMeta(book.id, System.currentTimeMillis(), device)
            }
        }
    }

    private fun conflicts(item: SyncQueueEntity, remote: KoSyncRemoteProgress?): Boolean =
        remote != null && !sameProgress(item, remote) && !matchesBaseline(item.baseline, remote)

    private fun sameProgress(item: SyncQueueEntity, remote: KoSyncRemoteProgress?): Boolean {
        val remotePct = remote?.percentage ?: return false
        return remote.progress == item.progressXPointer &&
            abs(remotePct - item.percentage) < 0.0001f
    }

    private fun matchesBaseline(baseline: String?, remote: KoSyncRemoteProgress): Boolean {
        if (baseline == null) return false
        if (!baseline.startsWith("upload:")) return baseline == snapshot(remote)
        // Acknowledged PUTs have no server timestamp. The next GET can identify our write by
        // device and payload, then the full observed record becomes the baseline.
        val expected = runCatching {
            json.decodeFromString<KoSyncRemoteProgress>(baseline.removePrefix("upload:"))
        }.getOrNull() ?: return false
        val remotePct = remote.percentage ?: return false
        val expectedPct = expected.percentage ?: return false
        return remote.device == expected.device &&
            (remote.deviceId == null || remote.deviceId == expected.deviceId) &&
            remote.progress == expected.progress &&
            abs(remotePct - expectedPct) < 0.0001f
    }

    private fun snapshot(remote: KoSyncRemoteProgress?): String =
        remote?.let { json.encodeToString(it.copy(document = null)) } ?: "{}"

    private suspend fun observe(bookId: String, target: Destination, snapshot: String) {
        observations.upsert(SyncObservationEntity(bookId, target.key, target.document, snapshot))
    }

    private suspend fun read(target: Destination): Result<KoSyncRemoteProgress?> =
        client.pullProgress(target.prefs.koSyncServerUrl, target.prefs.koSyncUsername, target.password, target.document)

    private suspend fun destination(book: BookEntity): Destination? {
        val prefs = appPreferences.preferences.first()
        val password = secretStore.getSecret(KOSYNC_PASSWORD_MD5_KEY)
        if (!isConfigured(prefs, password)) return null
        val baseUrl = client.normalizeBaseUrl(prefs.koSyncServerUrl)
        val key = sha256Hex("$baseUrl\u0000${prefs.koSyncUsername}")
        val currentBook = database.bookDao().getById(book.id) ?: return null
        return Destination(prefs, key, password!!, selectDocHash(currentBook, prefs.koSyncHashMode))
    }

    private suspend fun stillConfigured(book: BookEntity, target: Destination): Boolean =
        destination(book)?.let { it.key == target.key && it.document == target.document && it.password == target.password } == true

    private suspend fun isCurrentPrompt(book: BookEntity, prompt: SyncConflictPrompt): Boolean =
        destination(book)?.let { it.key == prompt.destination && it.document == prompt.documentHash } == true

    private fun settingsChanged() = HttpFailure("Sync settings changed. Pull from server again.")
    private fun heldUpload() = HttpFailure("Reading Progress is held for this Book. Review its Sync Conflict.")

    private fun deviceId(bookId: String): String = "noctu-${bookId.take(8)}"

    private fun isConfigured(prefs: AppPreferences, passMd5: String?): Boolean =
        prefs.koSyncServerUrl.isNotBlank() &&
            prefs.koSyncUsername.isNotBlank() &&
            !passMd5.isNullOrBlank()

    private fun selectDocHash(book: BookEntity, mode: KoSyncHashMode): String = when (mode) {
        KoSyncHashMode.PARTIAL_MD5 -> book.partialMd5
        KoSyncHashMode.FILENAME -> book.filenameHash
    }

    companion object {
        const val KOSYNC_PASSWORD_MD5_KEY = "kosync_password_md5"

        private fun enqueueDefaultWork(context: Context, bookId: String) {
            val request = OneTimeWorkRequestBuilder<KoSyncFlushWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "kosync-push-$bookId",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
