package wtf.raz.noctu.core.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncQueueDao {
    @Query("SELECT * FROM sync_queue ORDER BY updatedAt ASC")
    fun observeAll(): Flow<List<SyncQueueEntity>>

    @Query("SELECT * FROM sync_queue ORDER BY updatedAt ASC")
    suspend fun getAllOnce(): List<SyncQueueEntity>

    @Query("SELECT * FROM sync_queue WHERE bookId = :bookId")
    suspend fun getForBook(bookId: String): SyncQueueEntity?

    @Query("SELECT held OR destination IS NULL FROM sync_queue WHERE bookId = :bookId")
    fun observeHeld(bookId: String): Flow<Boolean?>

    @Upsert
    suspend fun upsert(entry: SyncQueueEntity)

    @Query("DELETE FROM sync_queue WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)

    @Query("UPDATE sync_queue SET attempts = attempts + 1 WHERE bookId = :bookId")
    suspend fun incrementAttempts(bookId: String)
}
