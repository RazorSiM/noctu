package wtf.raz.noctu.library

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import wtf.raz.noctu.core.db.BookEntity
import wtf.raz.noctu.core.db.BookSourceType
import wtf.raz.noctu.core.db.BookStatus
import wtf.raz.noctu.core.db.NoctuDatabase
import wtf.raz.noctu.core.db.BookmarkEntity
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: NoctuDatabase
    private lateinit var repo: LibraryRepository

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(app, NoctuDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LibraryRepository(app, db, BookStorage(app))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun filtersSortsByRecentlyReadAndSearches() = runBlocking {
        db.bookDao().upsert(
            BookEntity(
                id = "1",
                sourceType = BookSourceType.MANAGED,
                fileUri = "file:///1.epub",
                title = "Piranesi",
                author = "Susanna Clarke",
                partialMd5 = "m1",
                filenameHash = "f1",
                totalCharLength = 1000,
                progressPercent = 0.25f,
                status = BookStatus.READING,
                lastReadAt = 200L,
            ),
        )
        db.bookDao().upsert(
            BookEntity(
                id = "2",
                sourceType = BookSourceType.LINKED,
                fileUri = "content://tree/2.epub",
                title = "Invisible Cities",
                author = "Italo Calvino",
                partialMd5 = "m2",
                filenameHash = "f2",
                totalCharLength = 1000,
                progressPercent = 0.70f,
                status = BookStatus.READING,
                lastReadAt = 500L,
            ),
        )
        db.bookDao().upsert(
            BookEntity(
                id = "3",
                sourceType = BookSourceType.MANAGED,
                fileUri = "file:///3.epub",
                title = "Meditations",
                author = "Marcus Aurelius",
                partialMd5 = "m3",
                filenameHash = "f3",
                totalCharLength = 1000,
                progressPercent = 1.0f,
                status = BookStatus.FINISHED,
                lastReadAt = 100L,
            ),
        )

        val reading = repo.observeBooks(LibraryFilter.READING, "").first()
        assertEquals(listOf("2", "1"), reading.map { it.id })

        val searchCalvino = repo.observeBooks(LibraryFilter.ALL, "calvino").first()
        assertEquals(listOf("2"), searchCalvino.map { it.id })

        val counts = repo.observeCounts().first()
        assertEquals(3, counts.all)
        assertEquals(2, counts.reading)
        assertEquals(1, counts.finished)
    }

    @Test
    fun deletingLinkedBookHidesRowWithoutDeletingExternalFileByDefault() = runBlocking {
        val managedFile = tempFolder.newFile("managed.epub").apply { writeText("zip") }
        val managed = BookEntity(
            id = "m",
            sourceType = BookSourceType.MANAGED,
            fileUri = managedFile.toURI().toString(),
            title = "Managed",
            author = "Author",
            partialMd5 = "mm",
            filenameHash = "fm",
            totalCharLength = 100,
        )
        val linked = BookEntity(
            id = "l",
            sourceType = BookSourceType.LINKED,
            fileUri = "content://linked/book.epub",
            title = "Linked",
            author = "Author",
            partialMd5 = "ml",
            filenameHash = "fl",
            totalCharLength = 100,
        )
        db.bookDao().upsert(managed)
        db.bookDao().upsert(linked)

        repo.deleteBook(linked, deleteUnderlyingLinkedFile = false)
        assertEquals(listOf("m"), repo.observeBooks(LibraryFilter.ALL, "").first().map { it.id })
        assertNotNull(db.bookDao().getById("l"))
        assertEquals(true, db.bookDao().getById("l")?.hidden)

        repo.deleteBook(managed)
        assertNull(db.bookDao().getById("m"))
        assertEquals(false, managedFile.exists())
    }
    @Test
    fun partialScanRevokedAccessAndMissingFilePreserveReadingHistory() = runBlocking {
        val provider = registerProvider()
        val epub = createLinkedEpub()
        provider.children["root"] = listOf("chapter-dir")
        provider.children["chapter-dir"] = listOf("book")
        provider.files["book"] = epub
        assertEquals(1, repo.scanLinkedFolder(provider.tree))
        val original = visibleBooks().single()
        saveHistory(original)

        provider.children["chapter-dir"] = null
        repo.scanLinkedFolder(provider.tree)
        assertTrue(visibleBooks().single().available)
        assertHistory(original)

        provider.accessRevoked = true
        repo.scanLinkedFolder(provider.tree)
        assertFalse(visibleBooks().single().available)
        assertHistory(original)

        provider.accessRevoked = false
        provider.children["chapter-dir"] = emptyList()
        provider.files.remove("book")
        repo.scanLinkedFolder(provider.tree)
        assertFalse(visibleBooks().single().available)
        assertHistory(original)

        provider.children["chapter-dir"] = listOf("book")
        provider.files["book"] = epub
        repo.scanLinkedFolder(provider.tree)
        assertTrue(visibleBooks().single().available)
        assertHistory(original)
    }

    @Test
    fun movedBookRecoversHistoryAndExplicitRemovalSurvivesAnotherRelink() = runBlocking {
        val provider = registerProvider()
        val epub = createLinkedEpub()
        provider.children["root"] = listOf("book")
        provider.files["book"] = epub
        repo.scanLinkedFolder(provider.tree)
        val original = visibleBooks().single()
        saveHistory(original)

        repo.unlinkFolderBooks()
        assertTrue(visibleBooks().isEmpty())
        assertHistory(original)

        val movedTree = DocumentsContract.buildTreeDocumentUri(FolderProvider.AUTHORITY, "moved-root")
        provider.children["moved-root"] = listOf("renamed")
        provider.files["renamed"] = epub
        repo.scanLinkedFolder(movedTree)
        val restored = visibleBooks().single()
        assertEquals(original.id, restored.id)
        assertTrue(restored.available)
        assertEquals("renamed", DocumentsContract.getDocumentId(Uri.parse(restored.fileUri)))
        assertHistory(original)

        repo.deleteBook(restored)
        repo.unlinkFolderBooks()
        provider.children["moved-root"] = listOf("moved-again")
        provider.files["moved-again"] = epub
        repo.scanLinkedFolder(movedTree)
        assertTrue(visibleBooks().isEmpty())
        val removed = db.bookDao().getById(original.id)!!
        assertTrue(removed.hidden)
        assertTrue(removed.folderLinked)
        assertEquals("moved-again", DocumentsContract.getDocumentId(Uri.parse(removed.fileUri)))
        assertHistory(original)
    }

    @Test
    fun duplicateContentLeavesHistoryAttachedToItsOriginalBook() = runBlocking {
        val provider = registerProvider()
        val epub = createLinkedEpub()
        provider.children["root"] = listOf("original")
        provider.files["original"] = epub
        repo.scanLinkedFolder(provider.tree)
        val original = visibleBooks().single()
        saveHistory(original)

        provider.children["root"] = listOf("copy-a", "copy-b")
        provider.files["copy-a"] = epub
        provider.files["copy-b"] = epub
        repo.scanLinkedFolder(provider.tree)

        assertHistory(original)
        val books = visibleBooks()
        val preserved = books.single { it.id == original.id }
        assertEquals(original.fileUri, preserved.fileUri)
        assertFalse(preserved.available)
        assertEquals(2, books.count { it.available && it.progressPercent == 0f })
    }

    @Test
    fun newlyDiscoveredLinkedCopiesDoNotDuplicateManagedBooks() = runBlocking {
        val provider = registerProvider()
        val epub = createLinkedEpub()
        val managed = repo.importFromUri(Uri.fromFile(epub))
        provider.children["root"] = listOf("book")
        provider.files["book"] = epub

        assertEquals(0, repo.scanLinkedFolder(provider.tree))
        assertEquals(listOf(managed.id), visibleBooks().map { it.id })
    }

    @Test
    fun refusingFileDeletionPreservesTheVisibleHistory() = runBlocking {
        val provider = registerProvider()
        provider.children["root"] = listOf("book")
        provider.files["book"] = createLinkedEpub()
        repo.scanLinkedFolder(provider.tree)
        val original = visibleBooks().single()
        saveHistory(original)

        val error = runCatching { repo.deleteBook(original, deleteUnderlyingLinkedFile = true) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message.orEmpty().contains("Could not delete"))
        assertEquals(original.id, visibleBooks().single().id)
        assertHistory(original)
    }

    @Test
    fun sortsByTitleAuthorAndProgressAndTogglesFinished() = runBlocking {
        val b1 = BookEntity(
            id = "1",
            sourceType = BookSourceType.MANAGED,
            fileUri = "file:///1.epub",
            title = "Solaris",
            author = "Stanislaw Lem",
            partialMd5 = "m1",
            filenameHash = "f1",
            totalCharLength = 1000,
            progressPercent = 0.2f,
            status = BookStatus.READING,
            lastReadAt = 100L,
        )
        val b2 = BookEntity(
            id = "2",
            sourceType = BookSourceType.MANAGED,
            fileUri = "file:///2.epub",
            title = "Dracula",
            author = "Bram Stoker",
            partialMd5 = "m2",
            filenameHash = "f2",
            totalCharLength = 1000,
            progressPercent = 0.8f,
            status = BookStatus.READING,
            lastReadAt = 200L,
        )
        db.bookDao().upsert(b1)
        db.bookDao().upsert(b2)

        assertEquals(listOf("2", "1"), repo.observeBooks(LibraryFilter.ALL, "", LibrarySort.TITLE).first().map { it.id })
        assertEquals(listOf("2", "1"), repo.observeBooks(LibraryFilter.ALL, "", LibrarySort.AUTHOR).first().map { it.id })
        assertEquals(listOf("2", "1"), repo.observeBooks(LibraryFilter.ALL, "", LibrarySort.PROGRESS).first().map { it.id })

        repo.setBookFinished(b1, finished = true)
        val updated = db.bookDao().getById("1")!!
        assertEquals(BookStatus.FINISHED, updated.status)
        assertEquals(1.0f, updated.progressPercent)

        repo.setBookFinished(updated, finished = false)
        val reset = db.bookDao().getById("1")!!
        assertEquals(BookStatus.UNREAD, reset.status)
        assertEquals(0f, reset.progressPercent)
    }

    private suspend fun visibleBooks() = repo.observeBooks(LibraryFilter.ALL, "").first()

    private suspend fun saveHistory(book: BookEntity) {
        db.bookDao().updateProgress(book.id, 0, 14, 0.3f, BookStatus.READING, 1000L)
        db.bookmarkDao().insert(BookmarkEntity("marker", book.id, 0, 14, "Saved", 1000L))
    }

    private suspend fun assertHistory(original: BookEntity) {
        val saved = db.bookDao().getById(original.id)!!
        assertEquals(14, saved.currentCharOffset)
        assertEquals(0.3f, saved.progressPercent)
        assertEquals(BookStatus.READING, saved.status)
        assertEquals("marker", db.bookmarkDao().observeForBook(original.id).first().single().id)
    }

    private fun registerProvider(): FolderProvider = FolderProvider().apply {
        attachInfo(RuntimeEnvironment.getApplication(), ProviderInfo().apply { authority = FolderProvider.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(FolderProvider.AUTHORITY, this)
    }

    private fun createLinkedEpub(): File = tempFolder.newFile("fixture.epub").apply {
        val entries = mapOf(
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""",
            "book.opf" to """
                <package version="3.0">
                    <metadata><title>Linked Fixture</title></metadata>
                    <manifest><item id="c" href="chapter.xhtml" media-type="application/xhtml+xml"/></manifest>
                    <spine><itemref idref="c"/></spine>
                </package>
            """.trimIndent(),
            "chapter.xhtml" to "<html><body><p>A line of sample Reading Progress.</p></body></html>",
        )
        ZipOutputStream(outputStream()).use { zip ->
            for ((path, contents) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(contents.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private class FolderProvider : ContentProvider() {
        companion object {
            const val AUTHORITY = "noctu.linked.fixture"
        }

        val tree: Uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        val children = mutableMapOf<String, List<String>?>()
        val files = mutableMapOf<String, File>()
        var accessRevoked = false

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?,
        ): Cursor? {
            if (accessRevoked) throw SecurityException("Fixture access revoked")
            val documents = children[DocumentsContract.getDocumentId(uri)] ?: return null
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            return MatrixCursor(columns).apply {
                for (id in documents) {
                    val isDirectory = id in children
                    val mime = if (isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "application/epub+zip"
                    addRow(arrayOf(id, if (isDirectory) id else "$id.epub", mime))
                }
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (accessRevoked) throw SecurityException("Fixture access revoked")
            val file = files[DocumentsContract.getDocumentId(uri)] ?: throw FileNotFoundException()
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = null
        override fun getType(uri: Uri): String = "application/epub+zip"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }
}
