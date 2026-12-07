package wtf.raz.noctu.core.db

import androidx.room.Entity
import androidx.room.ForeignKey

/** Last server state known for this Book and destination. */
@Entity(
    tableName = "sync_observations",
    primaryKeys = ["bookId", "destination", "docHash"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SyncObservationEntity(
    val bookId: String,
    val destination: String,
    val docHash: String,
    val snapshot: String,
)
