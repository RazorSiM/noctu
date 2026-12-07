package wtf.raz.noctu.core.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface SyncObservationDao {
    @Query("SELECT snapshot FROM sync_observations WHERE bookId = :bookId AND destination = :destination AND docHash = :docHash")
    suspend fun getSnapshot(bookId: String, destination: String, docHash: String): String?

    @Upsert
    suspend fun upsert(observation: SyncObservationEntity)
}
