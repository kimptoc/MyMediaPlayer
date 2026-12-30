package com.example.mymediaplayer.shared

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/** A song's saved [MoodScore], under its [moodKeyOf]. */
@Entity(tableName = "mood_scores")
data class MoodScoreEntity(
    @PrimaryKey val songKey: String,
    val energy: Int,
    val positivity: Int
)

@Dao
interface MoodScoreDao {
    @Query("SELECT * FROM mood_scores")
    fun getAll(): List<MoodScoreEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun save(scores: List<MoodScoreEntity>)
}

/**
 * Kept apart from [MediaCacheDatabase], which each scan rewrites and an upgrade may delete:
 * scores cost money and time to get back.
 */
@Database(entities = [MoodScoreEntity::class], version = 1, exportSchema = false)
abstract class MoodDatabase : RoomDatabase() {
    abstract fun scoreDao(): MoodScoreDao

    companion object {
        private val fileName get() = StorageProfile.name("mood_scores.db")

        /** Whether any song has ever been rated. */
        internal fun exists(context: Context): Boolean = context.getDatabasePath(fileName).exists()

        internal fun open(context: Context): MoodDatabase = Room.databaseBuilder(
            context.applicationContext,
            MoodDatabase::class.java,
            fileName
        ).build()
    }
}
