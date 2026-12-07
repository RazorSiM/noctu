package wtf.raz.noctu.core.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {
    @Query("SELECT * FROM catalogs ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<CatalogEntity>>

    @Query("SELECT * FROM catalogs WHERE id = :id")
    suspend fun getById(id: String): CatalogEntity?

    @Upsert
    suspend fun upsert(catalog: CatalogEntity)

    @Query("DELETE FROM catalogs WHERE id = :catalogId")
    suspend fun deleteById(catalogId: String)
}
