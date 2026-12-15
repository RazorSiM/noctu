package wtf.raz.noctu.core.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class BookSourceType { MANAGED, LINKED }

enum class BookStatus { UNREAD, READING, FINISHED }

/** Persisted on-device EPUB Book tracked in Noctu's Library. */
@Entity(
    tableName = "books",
    indices = [
        Index(value = ["fileUri"], unique = true),
        Index(value = ["partialMd5"]),
    ],
)
data class BookEntity(
    @PrimaryKey val id: String,
    val sourceType: BookSourceType,
    val fileUri: String,
    val title: String,
    val author: String,
    val coverPath: String? = null,
    val partialMd5: String,
    val filenameHash: String,
    val totalCharLength: Long,
    val currentChapterIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val progressPercent: Float = 0f,
    val status: BookStatus = BookStatus.UNREAD,
    val lastReadAt: Long? = null,
    val lastSyncedAt: Long? = null,
    val lastSyncDevice: String? = null,
    val hidden: Boolean = false,
    @ColumnInfo(defaultValue = "1") val available: Boolean = true,
    @ColumnInfo(defaultValue = "1") val folderLinked: Boolean = true,
    val contentSha256: String? = null,
    val series: String? = null,
    val seriesIndex: Float? = null,
    val catalogId: String? = null,
    val catalogEntryId: String? = null,
    val catalogDownloadUrl: String? = null,
)
