package wtf.raz.noctu.core.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Latest pending kosync progress push for a Book.
 * Keyed by [bookId] so newer offline progress overwrites older queued positions.
 */
@Entity(tableName = "sync_queue")
data class SyncQueueEntity(
    @PrimaryKey val bookId: String,
    val docHash: String,
    val progressXPointer: String,
    val percentage: Float,
    val updatedAt: Long,
    val attempts: Int = 0,
    val destination: String? = null,
    val baseline: String? = null,
    @ColumnInfo(defaultValue = "0") val held: Boolean = false,
)
