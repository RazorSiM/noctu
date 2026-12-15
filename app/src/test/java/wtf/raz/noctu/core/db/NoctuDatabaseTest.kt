package wtf.raz.noctu.core.db

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoctuDatabaseTest {
    private lateinit var db: NoctuDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            NoctuDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun visibleBooksFlowTracksUpdatesHidingAndBookmarkCascade() = runBlocking {
        val book = BookEntity(
            id = "b1",
            sourceType = BookSourceType.MANAGED,
            fileUri = "file:///books/left-hand.epub",
            title = "The Left Hand of Darkness",
            author = "Ursula K. Le Guin",
            partialMd5 = "abc123",
            filenameHash = "def456",
            totalCharLength = 420_000L,
        )
        db.bookDao().upsert(book)
        db.bookmarkDao().insert(
            BookmarkEntity(
                id = "bm1",
                bookId = "b1",
                chapterIndex = 2,
                charOffset = 1040,
                label = "Winter crossing",
                createdAt = 1000L,
            ),
        )

        assertEquals(1, db.bookDao().observeVisibleBooks().first().size)
        assertEquals(1, db.bookmarkDao().observeForBook("b1").first().size)

        db.bookDao().markHidden("b1", true)
        assertTrue(db.bookDao().observeVisibleBooks().first().isEmpty())

        db.bookDao().deleteById("b1")
        assertTrue(db.bookmarkDao().observeForBook("b1").first().isEmpty())
    }

    @Test
    fun opensTheVersionOneSchemaWithoutLosingHistoryOrAssigningLegacyUploads() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val path = context.getDatabasePath("noctu.db")
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            val schemaFile = File("schemas/wtf.raz.noctu.core.db.NoctuDatabase/1.json")
            val schema = JSONObject(schemaFile.readText()).getJSONObject("database")
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (entry in 0 until indices.length()) {
                    old.execSQL(indices.getJSONObject(entry).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) old.execSQL(setup.getString(index))
            old.execSQL(
                """
                INSERT INTO books VALUES
                ('visible', 'LINKED', 'content://fixture/tree/root/document/book', 'Fixture', 'Author', NULL,
                 'part1', 'name1', 2000, 2, 71, 0.37, 'READING', 100, 200, 'Fixture device', 0),
                ('removed', 'LINKED', 'content://fixture/tree/root/document/removed', 'Removed', 'Author', NULL,
                 'part2', 'name2', 2000, 1, 42, 0.21, 'READING', 100, NULL, NULL, 1)
                """.trimIndent(),
            )
            old.execSQL("INSERT INTO bookmarks VALUES ('marker', 'visible', 2, 71, 'Fixture marker', 100)")
            old.execSQL("INSERT INTO catalogs VALUES ('catalog', 'Fixture catalog', 'https://fixture.invalid/', 'auto', 1, 100)")
            old.execSQL("INSERT INTO sync_queue VALUES ('visible', 'part1', 'offline-fixture', 0.37, 100, 2)")
            old.version = 1
        }

        val upgraded = NoctuDatabase.create(context)
        try {
            val visible = upgraded.bookDao().getVisibleBooks().single()
            assertEquals("visible", visible.id)
            assertTrue(visible.available)
            assertTrue(visible.folderLinked)
            assertFalse(visible.hidden)
            assertEquals(2, visible.currentChapterIndex)
            assertEquals(71, visible.currentCharOffset)
            assertEquals(0.37f, visible.progressPercent)
            assertEquals(BookStatus.READING, visible.status)
            assertEquals("marker", upgraded.bookmarkDao().observeForBook(visible.id).first().single().id)
            assertTrue(upgraded.bookDao().getById("removed")!!.hidden)
            assertEquals("catalog", upgraded.catalogDao().observeAll().first().single().id)
            val queued = upgraded.syncQueueDao().getForBook(visible.id)!!
            assertEquals("offline-fixture", queued.progressXPointer)
            assertEquals(2, queued.attempts)
            assertNull(queued.destination)
            assertNull(queued.baseline)
        } finally {
            upgraded.close()
        }
    }

    @Test
    fun syncQueueReplacesPendingEntryPerBook() = runBlocking {
        db.syncQueueDao().upsert(
            SyncQueueEntity(
                bookId = "b1",
                docHash = "hash1",
                progressXPointer = "/body/DocFragment[1]/p[1]/text().0",
                percentage = 0.25f,
                updatedAt = 100L,
            ),
        )
        db.syncQueueDao().upsert(
            SyncQueueEntity(
                bookId = "b1",
                docHash = "hash1",
                progressXPointer = "/body/DocFragment[3]/p[4]/text().12",
                percentage = 0.42f,
                updatedAt = 200L,
            ),
        )

        val entries = db.syncQueueDao().getAllOnce()
        assertEquals(1, entries.size)
        assertEquals(0.42f, entries.first().percentage)
    }

    @Test
    fun migratesVersionTwoSchemaToVersionThreePreservingData() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val path = context.getDatabasePath("noctu.db")
        path.parentFile!!.mkdirs()
        if (path.exists()) path.delete()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            val schemaFile = File("schemas/wtf.raz.noctu.core.db.NoctuDatabase/2.json")
            val schema = JSONObject(schemaFile.readText()).getJSONObject("database")
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (entry in 0 until indices.length()) {
                    old.execSQL(indices.getJSONObject(entry).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) old.execSQL(setup.getString(index))
            old.execSQL(
                """
                INSERT INTO books VALUES
                ('v2-book', 'MANAGED', 'file:///v2.epub', 'V2 Book', 'Author', NULL,
                 'partv2', 'namev2', 4000, 1, 50, 0.25, 'READING', 100, 200, 'Device', 0, 1, 1, NULL)
                """.trimIndent(),
            )
            old.version = 2
        }

        val upgraded = NoctuDatabase.create(context)
        try {
            val book = upgraded.bookDao().getById("v2-book")!!
            assertEquals("V2 Book", book.title)
            assertEquals(0.25f, book.progressPercent)
            assertNull(book.series)
            assertNull(book.seriesIndex)
            assertNull(book.catalogId)
            assertNull(book.catalogEntryId)
            assertNull(book.catalogDownloadUrl)
        } finally {
            upgraded.close()
        }
    }
}
