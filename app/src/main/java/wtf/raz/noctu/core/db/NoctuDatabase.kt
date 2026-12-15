package wtf.raz.noctu.core.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        BookmarkEntity::class,
        CatalogEntity::class,
        SyncQueueEntity::class,
        SyncObservationEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(NoctuTypeConverters::class)
abstract class NoctuDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun catalogDao(): CatalogDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun syncObservationDao(): SyncObservationDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN available INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE books ADD COLUMN folderLinked INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE books ADD COLUMN contentSha256 TEXT")
                db.execSQL("ALTER TABLE sync_queue ADD COLUMN destination TEXT")
                db.execSQL("ALTER TABLE sync_queue ADD COLUMN baseline TEXT")
                db.execSQL("ALTER TABLE sync_queue ADD COLUMN held INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE sync_observations (
                        bookId TEXT NOT NULL,
                        destination TEXT NOT NULL,
                        docHash TEXT NOT NULL,
                        snapshot TEXT NOT NULL,
                        PRIMARY KEY (bookId, destination, docHash),
                        FOREIGN KEY (bookId) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN series TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN seriesIndex REAL")
                db.execSQL("ALTER TABLE books ADD COLUMN catalogId TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN catalogEntryId TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN catalogDownloadUrl TEXT")
            }
        }

        fun create(context: Context): NoctuDatabase = Room.databaseBuilder(
            context.applicationContext,
            NoctuDatabase::class.java,
            "noctu.db",
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
    }
}
