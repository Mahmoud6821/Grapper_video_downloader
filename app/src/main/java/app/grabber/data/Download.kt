package app.grabber.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import kotlinx.coroutines.flow.Flow

enum class Status { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

@Entity(tableName = "downloads")
data class Download(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val thumbnail: String?,
    val optionKey: String,
    val optionLabel: String,
    val status: Status = Status.QUEUED,
    val progress: Float = 0f,
    val etaSeconds: Long = 0,
    val contentUri: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long = 0,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED','RUNNING','FAILED') ORDER BY createdAt DESC")
    fun active(): Flow<List<Download>>

    @Query("SELECT * FROM downloads WHERE status = 'DONE' ORDER BY createdAt DESC")
    fun saved(): Flow<List<Download>>

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC LIMIT 5")
    fun recent(): Flow<List<Download>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: String): Download?

    @Insert
    suspend fun insert(d: Download)

    @Query("UPDATE downloads SET status = :status, progress = :progress, etaSeconds = :eta WHERE id = :id")
    suspend fun progress(id: String, status: Status, progress: Float, eta: Long)

    @Query("UPDATE downloads SET status = 'DONE', progress = 100, etaSeconds = 0, contentUri = :uri, mimeType = :mime, sizeBytes = :size, error = NULL WHERE id = :id")
    suspend fun done(id: String, uri: String, mime: String, size: Long)

    @Query("UPDATE downloads SET status = :status, error = :error, etaSeconds = 0 WHERE id = :id")
    suspend fun stopped(id: String, status: Status, error: String?)

    @Query("UPDATE downloads SET status = 'QUEUED', progress = 0, error = NULL WHERE id = :id")
    suspend fun requeue(id: String)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM downloads WHERE status IN ('FAILED','CANCELLED')")
    suspend fun clearFailed()
}

/**
 * When you change [Download] or add a table:
 * 1. Raise `version` in [GrabberDb] by one.
 * 2. Add a [Migration] below from the old version to the new one, such as
 *    `object : Migration(1, 2) { override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE downloads ADD COLUMN ...") } }`
 * 3. Add it to [ALL].
 * If a step is ever missing, the app starts with an empty history instead of crashing
 * (see [GrabberDb.build]). Saved files themselves stay in Movies/Grabber and Music/Grabber.
 */
object Migrations {
    val ALL: Array<Migration> = arrayOf()
}

@Database(entities = [Download::class], version = 1, exportSchema = false)
abstract class GrabberDb : RoomDatabase() {
    abstract fun downloads(): DownloadDao

    companion object {
        fun build(context: Context): GrabberDb =
            Room.databaseBuilder(context, GrabberDb::class.java, "grabber.db")
                .addMigrations(*Migrations.ALL)
                // Last resort for a missing migration: clear the history rather than crash on start.
                .fallbackToDestructiveMigration()
                .build()
    }
}
