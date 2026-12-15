package wtf.raz.noctu.kosync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import wtf.raz.noctu.core.async.KeyedMutex
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookSourceType
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.db.NoctuDatabase
import wtf.raz.noctu.core.db.SyncQueueEntity
import java.util.concurrent.TimeUnit
import wtf.raz.noctu.core.prefs.AppPreferencesRepository
import wtf.raz.noctu.core.security.SecretStore

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KoSyncClientAndCoordinatorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var db: NoctuDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var prefsRepo: AppPreferencesRepository
    private lateinit var coordinator: KoSyncCoordinator
    private var scheduledWorkCount = 0

    private val fakeSecrets = object : SecretStore {
        private val map = HashMap<String, String>()
        override fun putSecret(key: String, value: String) { map[key] = value }
        override fun getSecret(key: String): String? = map[key]
        override fun removeSecret(key: String) { map.remove(key) }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        db = openDatabase()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        prefsRepo = AppPreferencesRepository(
            PreferenceDataStoreFactory.create(scope = scope) { tempFolder.newFile("app.preferences_pb") },
        )
        runBlocking {
            prefsRepo.update {
                it.copy(
                    koSyncServerUrl = server.url("/").toString().trimEnd('/'),
                    koSyncUsername = "raz",
                    koSyncDeviceName = "Pixel 11 Pro XL",
                )
            }
            fakeSecrets.putSecret(
                KoSyncCoordinator.KOSYNC_PASSWORD_MD5_KEY,
                KoSyncClient.md5Password("secret123"),
            )
        }
        coordinator = createCoordinator()
    }

    private fun openDatabase() = Room.databaseBuilder(
        RuntimeEnvironment.getApplication(),
        NoctuDatabase::class.java,
        tempFolder.root.resolve("sync.db").absolutePath,
    ).allowMainThreadQueries().build()

    private fun createCoordinator() = KoSyncCoordinator(
        context = RuntimeEnvironment.getApplication(),
        database = db,
        appPreferences = prefsRepo,
        secretStore = fakeSecrets,
        client = KoSyncClient(OkHttpClient()),
        bookMutex = KeyedMutex(),
        scheduleOfflineWork = { scheduledWorkCount++ },
    )

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        server.shutdown()
    }

    @Test
    fun pullDetectsRemoteAheadConflictAndAutoJumpModes() = runBlocking {
        val book = BookEntity(
            id = "b1",
            sourceType = BookSourceType.MANAGED,
            fileUri = "file:///b1.epub",
            title = "Moby-Dick",
            author = "Herman Melville",
            partialMd5 = "deadbeef1234",
            filenameHash = "namehash",
            totalCharLength = 10_000,
            progressPercent = 0.25f,
        )
        db.bookDao().upsert(book)

        val remoteJson = """
            {"document":"deadbeef1234","progress":"/body/DocFragment[4]/body/p[2]/text().0","percentage":0.42,"device":"Kobo Libra 2","timestamp":1795000000}
        """.trimIndent()
        server.enqueue(MockResponse().setBody(remoteJson))
        server.enqueue(MockResponse().setBody(remoteJson))

        val outcome1 = coordinator.pullOnOpen(book, estimatedTotalPages = 380)
        assertTrue(outcome1 is KoSyncCoordinator.PullOutcome.Conflict)
        val conflict = (outcome1 as KoSyncCoordinator.PullOutcome.Conflict).prompt
        assertEquals("Kobo Libra 2", conflict.deviceName)
        assertEquals(0.42f, conflict.remotePercent, 0.001f)

        val req = server.takeRequest()
        assertEquals("raz", req.getHeader("x-auth-user"))
        assertEquals(KoSyncClient.md5Password("secret123"), req.getHeader("x-auth-key"))

        prefsRepo.update { it.copy(koSyncAutoJumpRemoteAhead = true) }
        val outcome2 = coordinator.pullOnOpen(book, estimatedTotalPages = 380)
        assertTrue(outcome2 is KoSyncCoordinator.PullOutcome.AutoJump)
    }

    @Test
    fun manualPullOffersAnEarlierServerPositionWithoutUploading() = runBlocking {
        val book = BookEntity(
            id = "manual-pull",
            sourceType = BookSourceType.MANAGED,
            fileUri = "file:///manual-pull.epub",
            title = "Piranesi",
            author = "Susanna Clarke",
            partialMd5 = "book-hash",
            filenameHash = "filename-hash",
            totalCharLength = 5_000,
            progressPercent = 0.65f,
        )
        db.bookDao().upsert(book)
        prefsRepo.update { it.copy(koSyncAutoJumpRemoteAhead = true) }
        val xpointer = "/body/DocFragment[2]/body/p[1]/text().0"
        server.enqueue(
            MockResponse().setBody(
                """{"progress":"$xpointer","percentage":0.2,"device":"Kobo"}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(404))

        val outcome = coordinator.pullFromServer(book, estimatedTotalPages = 400)
        val prompt = (outcome as KoSyncCoordinator.PullOutcome.Conflict).prompt
        assertEquals("Kobo", prompt.deviceName)
        assertEquals(0.20f, prompt.remotePercent, 0.001f)
        assertEquals(80, prompt.remoteEstimatedPage)
        assertEquals(xpointer, prompt.remoteXPointer)
        assertEquals(0.65f, db.bookDao().getById(book.id)!!.progressPercent, 0.001f)
        assertEquals("GET", server.takeRequest().method)

        assertEquals(
            KoSyncCoordinator.PullOutcome.NoRemoteProgress,
            coordinator.pullFromServer(book, estimatedTotalPages = 400),
        )
        assertEquals("GET", server.takeRequest().method)
        assertEquals(2, server.requestCount)
        assertTrue(db.syncQueueDao().getAllOnce().isEmpty())
    }

    @Test
    fun failedPushQueuesOfflineAndDrainsOnFlush() = runBlocking {
        val book = BookEntity(
            id = "b1",
            sourceType = BookSourceType.MANAGED,
            fileUri = "file:///b1.epub",
            title = "Piranesi",
            author = "Susanna Clarke",
            partialMd5 = "hash99",
            filenameHash = "name99",
            totalCharLength = 5_000,
            progressPercent = 0.50f,
        )
        db.bookDao().upsert(book)

        server.enqueue(MockResponse().setResponseCode(503))
        val pushed = coordinator.pushProgress(book, "/body/DocFragment[2]/body/p[1]/text().0", 0.50f)
        assertTrue(pushed.isFailure)
        assertEquals(1, scheduledWorkCount)
        assertEquals(1, db.syncQueueDao().getAllOnce().size)

        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val remaining = coordinator.flushOfflineQueue()
        assertEquals(0, remaining)
        assertTrue(db.syncQueueDao().getAllOnce().isEmpty())
    }

    @Test
    fun testAuthNormalizesSuffixAndReportsOnlySafeStatus() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setHeader("WWW-Authenticate", "fixture-private-header")
                .setBody("""{"message":"fixture-private-response"}"""),
        )
        val client = KoSyncClient(OkHttpClient())
        val baseWithSuffix = server.url("/api/v1/koreader/users/auth").toString()
        val result = client.testAuth(
            serverUrl = baseWithSuffix,
            username = "raz",
            passwordMd5 = KoSyncClient.md5Password("secret123"),
        )
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("HTTP 401"))
        val diagnostic = result.exceptionOrNull()!!.stackTraceToString()
        assertFalse(diagnostic.contains("fixture-private"))
        assertFalse(diagnostic.contains(baseWithSuffix))
        assertFalse(diagnostic.contains(KoSyncClient.md5Password("secret123")))
        val req = server.takeRequest()
        assertEquals("/api/v1/koreader/users/auth", req.path)
    }

    @Test
    fun earlierConflictStaysHeldAfterRestartAndJumpDiscardsTheUpload() = runBlocking {
        val book = createBook()
        server.enqueue(remote("baseline", 0.3f, 100))
        coordinator.pullOnOpen(book, 100)
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(coordinator.pushProgress(book, "pixel-offline", 0.8f).isFailure)

        server.enqueue(remote("earlier-kobo", 0.2f, 101))
        assertEquals(0, coordinator.flushOfflineQueue())
        assertTrue(db.syncQueueDao().getForBook(book.id)!!.held)
        assertEquals(listOf("GET", "GET", "GET"), takeMethods(3))

        db.close()
        db = openDatabase()
        coordinator = createCoordinator()
        assertEquals(0, coordinator.flushOfflineQueue())
        assertEquals(3, server.requestCount)
        server.enqueue(remote("earlier-kobo", 0.2f, 101))
        val conflict = coordinator.pullOnOpen(book, 100) as KoSyncCoordinator.PullOutcome.Conflict
        assertEquals("Fixture KOReader", conflict.prompt.deviceName)
        assertEquals(0.2f, conflict.prompt.remotePercent)
        assertEquals("earlier-kobo", conflict.prompt.remoteXPointer)
        assertTrue(coordinator.acceptServerProgress(book, conflict.prompt))
        assertNull(db.syncQueueDao().getForBook(book.id))
        assertEquals(0, coordinator.flushOfflineQueue())
        assertEquals(listOf("GET"), takeMethods(1))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun unknownDivergentProgressIsHeldAndKeepHereLeavesPublishingExplicit() = runBlocking {
        val book = createBook()
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(coordinator.pushProgress(book, "offline", 0.3f).isFailure)
        server.enqueue(remote("later-kobo", 0.9f, 200))
        server.enqueue(remote("later-kobo", 0.9f, 200))
        assertEquals(0, coordinator.flushOfflineQueue())
        val conflict = coordinator.pullFromServer(book, 100) as KoSyncCoordinator.PullOutcome.Conflict
        assertEquals(0.9f, conflict.prompt.remotePercent)
        assertTrue(coordinator.keepLocalProgress(book, conflict.prompt))
        assertTrue(db.syncQueueDao().getForBook(book.id)!!.held)
        assertTrue(coordinator.pushProgress(book, "local-page-turn", 0.31f).isFailure)
        assertEquals(0, coordinator.flushOfflineQueue())
        assertEquals(listOf("GET", "GET", "GET"), takeMethods(3))
        assertEquals(3, server.requestCount)

        server.enqueue(MockResponse().setBody("{}"))
        assertTrue(coordinator.pushProgress(book, "local-page-turn", 0.31f, true, conflict.prompt).isSuccess)
        val upload = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PUT", upload.method)
        assertTrue(upload.body.readUtf8().contains("local-page-turn"))
        assertNull(db.syncQueueDao().getForBook(book.id))
    }

    @Test
    fun unsuccessfulReadRetriesAndUnchangedServerProgressAllowsReplay() = runBlocking {
        val book = createBook()
        server.enqueue(remote("baseline", 0.4f, 100))
        coordinator.pullOnOpen(book, 100)
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(coordinator.pushProgress(book, "offline", 0.6f).isFailure)
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(1, coordinator.flushOfflineQueue())
        assertFalse(db.syncQueueDao().getForBook(book.id)!!.held)
        server.enqueue(remote("baseline", 0.4f, 100))
        server.enqueue(MockResponse().setBody("{}"))
        assertEquals(0, coordinator.flushOfflineQueue())
        assertNull(db.syncQueueDao().getForBook(book.id))
        assertEquals(listOf("GET", "GET", "GET", "GET", "PUT"), takeMethods(5))
    }

    @Test
    fun changedAccountChangedServerAndLegacyDestinationRequireExplicitUpload() = runBlocking {
        val accountBook = createBook("account")
        val serverBook = createBook("server")
        val legacyBook = createBook("legacy")
        for (book in listOf(accountBook, serverBook)) {
            server.enqueue(MockResponse().setResponseCode(503))
            assertTrue(coordinator.pushProgress(book, "offline", 0.6f).isFailure)
        }
        db.syncQueueDao().upsert(SyncQueueEntity(legacyBook.id, legacyBook.partialMd5, "old", 0.1f, 1L))
        assertEquals(listOf("GET", "GET"), takeMethods(2))

        prefsRepo.update { it.copy(koSyncUsername = "different-fixture-user") }
        assertTrue(coordinator.pushProgress(accountBook, "new-position", 0.7f).isFailure)
        assertEquals("offline", db.syncQueueDao().getForBook(accountBook.id)!!.progressXPointer)
        assertTrue(db.syncQueueDao().getForBook(accountBook.id)!!.held)

        MockWebServer().use { other ->
            other.start()
            prefsRepo.update {
                it.copy(koSyncUsername = "raz", koSyncServerUrl = other.url("/other").toString())
            }
            assertEquals(0, coordinator.flushOfflineQueue())
            assertEquals(0, other.requestCount)
            assertTrue(db.syncQueueDao().getForBook(serverBook.id)!!.held)
            assertNull(db.syncQueueDao().getForBook(legacyBook.id)!!.destination)

            other.enqueue(MockResponse().setBody("{}"))
            assertTrue(coordinator.pushProgress(legacyBook, "explicit", 0.2f, explicitlyAuthorized = true).isSuccess)
            assertEquals("PUT", other.takeRequest(2, TimeUnit.SECONDS)!!.method)
            assertNull(db.syncQueueDao().getForBook(legacyBook.id))
        }
    }

    @Test
    fun queueClearsWithoutPutWhenServerAlreadyHasTheExactProgress() = runBlocking {
        val book = createBook()
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(coordinator.pushProgress(book, "same", 0.6f).isFailure)
        server.enqueue(remote("same", 0.6f, 300))
        assertEquals(0, coordinator.flushOfflineQueue())
        assertEquals(listOf("GET", "GET"), takeMethods(2))
        assertNull(db.syncQueueDao().getForBook(book.id))
    }

    private suspend fun createBook(id: String = "b-offline"): BookEntity = BookEntity(
        id = id,
        sourceType = BookSourceType.MANAGED,
        fileUri = "file:///$id.epub",
        title = "Fixture",
        author = "",
        partialMd5 = "$id-partial",
        filenameHash = "$id-filename",
        totalCharLength = 5000,
        progressPercent = 0.5f,
    ).also { db.bookDao().upsert(it) }

    private fun remote(progress: String, pct: Float, timestamp: Long) = MockResponse().setBody(
        """{"progress":"$progress","percentage":$pct,"device":"Fixture KOReader","timestamp":$timestamp}""",
    )

    private fun takeMethods(count: Int): List<String?> =
        List(count) { server.takeRequest(2, TimeUnit.SECONDS)!!.method }

    @Test
    fun pullOnOpenComparesAgainstLivePercentOverride() = runBlocking {
        val book = BookEntity(
            id = "b2",
            sourceType = BookSourceType.MANAGED,
            fileUri = "file:///b2.epub",
            title = "Dune",
            author = "Frank Herbert",
            partialMd5 = "dune1234",
            filenameHash = "dunename",
            totalCharLength = 10_000,
            progressPercent = 0.25f,
        )
        db.bookDao().upsert(book)

        val remoteJson = """
            {"document":"dune1234","progress":"/body/DocFragment[2]/body/p[1]/text().0","percentage":0.20,"device":"KOReader","timestamp":1795000000}
        """.trimIndent()
        server.enqueue(MockResponse().setBody(remoteJson))

        val outcome = coordinator.pullOnOpen(
            book = book,
            estimatedTotalPages = 400,
            currentPercentOverride = 0.10f,
        )
        assertTrue(outcome is KoSyncCoordinator.PullOutcome.Conflict)
        val prompt = (outcome as KoSyncCoordinator.PullOutcome.Conflict).prompt
        assertEquals(0.20f, prompt.remotePercent, 0.001f)
    }

    @Test
    fun syncLibraryPullsAheadProgressSkipsPendingAndPushBookStatusPushesFinished() = runBlocking {
        val aheadBook = createBook("ahead").copy(progressPercent = 0.10f, status = BookStatus.READING)
        val pendingBook = createBook("pending").copy(progressPercent = 0.20f, status = BookStatus.READING)
        db.bookDao().upsert(aheadBook)
        db.bookDao().upsert(pendingBook)
        db.syncQueueDao().upsert(
            SyncQueueEntity(
                bookId = pendingBook.id,
                docHash = pendingBook.partialMd5,
                progressXPointer = "/body/DocFragment[1]/body/p[1]/text().0",
                percentage = 0.30f,
                updatedAt = 1000L,
                held = true,
            ),
        )

        // syncLibrary flushes offline queue (pendingBook is held -> skipped), then pulls aheadBook.
        server.enqueue(remote("/body/DocFragment[5]/body/p[1]/text().0", 0.65f, 1795000000L))
        val summary = coordinator.syncLibrary()
        assertEquals(1, summary.pulled)
        assertEquals(0, summary.errors)

        val updatedAhead = db.bookDao().getById(aheadBook.id)!!
        assertEquals(0.65f, updatedAhead.progressPercent, 0.001f)
        assertEquals(BookStatus.READING, updatedAhead.status)
        assertEquals("GET", server.takeRequest(2, TimeUnit.SECONDS)!!.method)

        // pushBookStatus(finished = true) pushes percentage = 1.0
        server.enqueue(MockResponse().setBody("""{"document":"ahead-partial","timestamp":1795000100}"""))
        val pushRes = coordinator.pushBookStatus(updatedAhead, finished = true)
        assertTrue(pushRes.isSuccess)
        val putReq = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PUT", putReq.method)
        assertTrue(putReq.body.readUtf8().contains("1.0"))
    }
}
