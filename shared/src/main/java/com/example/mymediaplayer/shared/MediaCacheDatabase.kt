package com.example.mymediaplayer.shared

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "media_files")
data class MediaFileEntity(
    @PrimaryKey val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val title: String?,
    val artist: String?,
    val album: String?,
    val genre: String?,
    val durationMs: Long?,
    val year: Int?,
    val addedAtMs: Long?,
    @ColumnInfo(defaultValue = "0") val isPodcast: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isRecording: Boolean = false
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val uriString: String,
    val displayName: String
)

@Entity(tableName = "scan_state")
data class ScanStateEntity(
    @PrimaryKey val id: Int = 0,
    val treeUri: String,
    val scanLimit: Int,
    val scannedAt: Long
)

@Dao
interface MediaCacheDao {
    /** Loads every row into memory at once — for production reads of a potentially large
     * table, prefer [getFileCount] + [getFilesPage] to avoid materializing the full table. */
    @Query("SELECT * FROM media_files")
    fun getAllFiles(): List<MediaFileEntity>

    @Query("SELECT COUNT(*) FROM media_files")
    fun getFileCount(): Int

    @Query("SELECT * FROM media_files ORDER BY uriString LIMIT :limit OFFSET :offset")
    fun getFilesPage(limit: Int, offset: Int): List<MediaFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertFiles(files: List<MediaFileEntity>)

    @Query("DELETE FROM media_files")
    fun clearFiles()

    @Query("SELECT * FROM playlists")
    fun getAllPlaylists(): List<PlaylistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertPlaylists(playlists: List<PlaylistEntity>)

    @Query("DELETE FROM playlists")
    fun clearPlaylists()

    @Query("SELECT * FROM scan_state WHERE id = 0")
    fun getScanState(): ScanStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertScanState(state: ScanStateEntity)

    @Query("DELETE FROM scan_state")
    fun clearScanState()

    @Transaction
    fun replaceCache(
        files: List<MediaFileEntity>,
        playlists: List<PlaylistEntity>,
        state: ScanStateEntity
    ) {
        clearFiles()
        clearPlaylists()
        clearScanState()

        insertFiles(files)
        insertPlaylists(playlists)

        upsertScanState(state)
    }

    @Transaction
    fun replacePlaylists(playlists: List<PlaylistEntity>) {
        clearPlaylists()
        insertPlaylists(playlists)
    }
}

@Database(
    entities = [MediaFileEntity::class, PlaylistEntity::class, ScanStateEntity::class],
    version = 4,
    exportSchema = false
)
abstract class MediaCacheDatabase : RoomDatabase() {
    abstract fun cacheDao(): MediaCacheDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_files ADD COLUMN addedAtMs INTEGER")
            }
        }

        // Rows from before this read 0 until the next scan rewrites them.
        @VisibleForTesting
        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_files ADD COLUMN isPodcast INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_files ADD COLUMN isRecording INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var instance: MediaCacheDatabase? = null

        fun getInstance(context: Context): MediaCacheDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MediaCacheDatabase::class.java,
                    StorageProfile.name("media_cache.db")
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
