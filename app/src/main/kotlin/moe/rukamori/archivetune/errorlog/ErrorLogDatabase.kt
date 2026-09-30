/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

import android.content.Context
import android.util.Log
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Archived error record.
 *
 * @param day local calendar day (`yyyy-MM-dd`) the error belongs to. Storing it denormalised keeps
 *   grouping and the post-export cleanup independent of the device time zone at export time.
 * @param appVersion build that produced the error. Recorded at capture time so an update before the
 *   export does not relabel older records.
 */
@Entity(
    tableName = "error_log",
    indices = [Index(value = ["day"]), Index(value = ["timeMillis"])],
)
data class ErrorLogRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "timeMillis") val timeMillis: Long,
    @ColumnInfo(name = "day") val day: String,
    @ColumnInfo(name = "level") val level: Int,
    @ColumnInfo(name = "type") val type: String,
    @ColumnInfo(name = "tag") val tag: String?,
    @ColumnInfo(name = "message") val message: String,
    @ColumnInfo(name = "appVersion") val appVersion: String? = null,
)

@Dao
interface ErrorLogDao {
    @Insert
    suspend fun insertAll(records: List<ErrorLogRecord>)

    @Query("SELECT COUNT(*) FROM error_log")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM error_log")
    suspend fun count(): Int

    @Query("SELECT DISTINCT day FROM error_log WHERE day < :beforeDay ORDER BY day ASC")
    suspend fun daysBefore(beforeDay: String): List<String>

    @Query("SELECT DISTINCT day FROM error_log ORDER BY day ASC")
    suspend fun allDays(): List<String>

    @Query("SELECT * FROM error_log WHERE day = :day ORDER BY timeMillis ASC, id ASC")
    suspend fun recordsForDay(day: String): List<ErrorLogRecord>

    /** Removes a day once it has been written to the archive folder. */
    @Query("DELETE FROM error_log WHERE day = :day")
    suspend fun deleteDay(day: String)

    @Query("DELETE FROM error_log WHERE id IN (:ids)")
    suspend fun deleteIds(ids: List<Long>)

    @Query("DELETE FROM error_log WHERE day < :beforeDay")
    suspend fun deleteBefore(beforeDay: String): Int

    @Query("DELETE FROM error_log")
    suspend fun deleteAll()

    /** Drops the oldest records so an unexported archive cannot grow without bound. */
    @Query(
        """
        DELETE FROM error_log
        WHERE id IN (
            SELECT id FROM error_log ORDER BY timeMillis DESC, id DESC LIMIT -1 OFFSET :keep
        )
        """,
    )
    suspend fun trimToNewest(keep: Int): Int
}

@Database(
    entities = [ErrorLogRecord::class],
    version = 2,
    exportSchema = false,
)
abstract class ErrorLogDatabase : RoomDatabase() {
    abstract val dao: ErrorLogDao

    companion object {
        private const val TAG = "ErrorLogDatabase"
        private const val DB_NAME = "error_log.db"

        /**
         * Opens the archive eagerly so a stale file is repaired here instead of throwing later from
         * inside a query. Room only falls back to a destructive migration on a version change, so an
         * identity-hash mismatch — a schema edit that kept the same version — would otherwise crash
         * the app. Archived errors are disposable, so an unusable file is simply deleted.
         */
        fun newInstance(context: Context): ErrorLogDatabase {
            fun build(): ErrorLogDatabase =
                Room
                    .databaseBuilder(context, ErrorLogDatabase::class.java, DB_NAME)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()

            val database = build()
            return runCatching {
                database.openHelper.writableDatabase
                database
            }.getOrElse { error ->
                Log.e(TAG, "Error log archive is unusable, recreating it", error)
                runCatching { database.close() }
                deleteDatabaseFiles(context)
                build()
            }
        }

        private fun deleteDatabaseFiles(context: Context) {
            val mainFile = context.getDatabasePath(DB_NAME)
            listOf(
                mainFile,
                mainFile.resolveSibling("$DB_NAME-wal"),
                mainFile.resolveSibling("$DB_NAME-shm"),
                mainFile.resolveSibling("$DB_NAME-journal"),
            ).filter { it.exists() }
                .forEach { file ->
                    runCatching { file.delete() }
                        .onFailure { Log.w(TAG, "Failed to delete ${file.name}", it) }
                }
        }
    }
}
