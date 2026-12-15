package wtf.raz.noctu.core.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query(
        """
        SELECT * FROM books
        WHERE hidden = 0 AND folderLinked = 1
        ORDER BY COALESCE(lastReadAt, 0) DESC, title ASC
        """,
    )
    fun observeVisibleBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    fun observeById(id: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getById(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE hidden = 0 AND folderLinked = 1")
    suspend fun getVisibleBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE sourceType = 'LINKED'")
    suspend fun getLinkedBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE partialMd5 = :partialMd5 AND (sourceType = 'MANAGED' OR (hidden = 0 AND folderLinked = 1 AND available = 1)) LIMIT 1")
    suspend fun findImportDuplicate(partialMd5: String): BookEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM books WHERE sourceType = 'MANAGED' AND partialMd5 = :partialMd5)")
    suspend fun hasManagedCopy(partialMd5: String): Boolean

    @Query("UPDATE books SET folderLinked = 0 WHERE sourceType = 'LINKED'")
    suspend fun unlinkFolderBooks()

    @Query("UPDATE books SET available = :available, folderLinked = :linked WHERE id = :bookId")
    suspend fun updateLinkedAvailability(bookId: String, available: Boolean, linked: Boolean)

    @Query(
        """
        UPDATE books
        SET fileUri = :uri, filenameHash = :filenameHash, contentSha256 = :contentSha256,
            coverPath = COALESCE(:coverPath, coverPath), available = 1, folderLinked = 1
        WHERE id = :bookId
        """,
    )
    suspend fun restoreLinkedBook(bookId: String, uri: String, filenameHash: String, contentSha256: String?, coverPath: String?)

    @Upsert
    suspend fun upsert(book: BookEntity)

    @Query(
        """
        UPDATE books
        SET currentChapterIndex = :chapterIndex,
            currentCharOffset = :charOffset,
            progressPercent = :progressPercent,
            status = :status,
            lastReadAt = :lastReadAt
        WHERE id = :bookId
        """,
    )
    suspend fun updateProgress(
        bookId: String,
        chapterIndex: Int,
        charOffset: Int,
        progressPercent: Float,
        status: BookStatus,
        lastReadAt: Long,
    )

    @Query("UPDATE books SET hidden = :hidden WHERE id = :bookId")
    suspend fun markHidden(bookId: String, hidden: Boolean = true)

    @Query("UPDATE books SET lastSyncedAt = :lastSyncedAt, lastSyncDevice = :lastSyncDevice WHERE id = :bookId")
    suspend fun updateSyncMeta(bookId: String, lastSyncedAt: Long, lastSyncDevice: String)

    @Query(
        """
        UPDATE books
        SET fileUri = :fileUri,
            title = :title,
            author = :author,
            coverPath = COALESCE(:coverPath, coverPath),
            partialMd5 = :partialMd5,
            filenameHash = :filenameHash,
            totalCharLength = :totalCharLength,
            series = COALESCE(:series, series),
            seriesIndex = COALESCE(:seriesIndex, seriesIndex),
            catalogId = COALESCE(:catalogId, catalogId),
            catalogEntryId = COALESCE(:catalogEntryId, catalogEntryId),
            catalogDownloadUrl = COALESCE(:catalogDownloadUrl, catalogDownloadUrl),
            hidden = 0
        WHERE id = :bookId
        """,
    )
    suspend fun updateRefreshedBook(
        bookId: String,
        fileUri: String,
        title: String,
        author: String,
        coverPath: String?,
        partialMd5: String,
        filenameHash: String,
        totalCharLength: Long,
        series: String?,
        seriesIndex: Float?,
        catalogId: String?,
        catalogEntryId: String?,
        catalogDownloadUrl: String?,
    )

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteById(bookId: String)
}
