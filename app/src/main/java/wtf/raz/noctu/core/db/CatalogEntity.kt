package wtf.raz.noctu.core.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Configured OPDS catalog server entry. */
@Entity(tableName = "catalogs")
data class CatalogEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val opdsVersion: String = "auto",
    val hasAuth: Boolean = false,
    val createdAt: Long,
)
