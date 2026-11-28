/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Database files of a restored backup, parked until the next app start.
 *
 * A restore runs while the app is on screen, and the screens, the player and the playback service
 * all keep reading the database. Closing it to replace its file made the next read throw
 * "Database is closed" and killed the app in the middle of the restore. The restore therefore
 * leaves the open database alone: it writes the backup's database files here, marks them complete
 * with [markReady], and restarts the app. [applyIfReady] moves them into place in the new process,
 * before the database is opened for the first time.
 *
 * Files without the marker belong to a restore that did not finish and are never applied.
 */
internal object PendingDatabaseRestore {
    private const val TAG = "PendingDatabaseRestore"
    private const val DIRECTORY_NAME = "restore_pending"
    private const val READY_MARKER_NAME = "ready"
    private val SIDECAR_SUFFIXES = listOf("-wal", "-shm", "-journal")

    /** Next to the database, so moving a file into place is a rename on the same file system. */
    private fun directory(context: Context): File =
        context.getDatabasePath(InternalDatabase.DB_NAME).resolveSibling(DIRECTORY_NAME)

    /** The file the restore writes the backup entry [name] to: the database or one of its sidecars. */
    fun stagedFile(
        context: Context,
        name: String,
    ): File {
        val directory = directory(context)
        check(directory.isDirectory || directory.mkdirs()) { "Failed to create the restore directory" }
        return File(directory, name)
    }

    /** Declares the parked files complete. Call it last, right before the app restarts. */
    fun markReady(context: Context) {
        val directory = directory(context)
        check(File(directory, InternalDatabase.DB_NAME).isFile) { "Backup missing database" }
        File(directory, READY_MARKER_NAME).createNewFile()
    }

    /** Removes whatever a restore parked, complete or not. */
    fun discard(context: Context) {
        directory(context).deleteRecursively()
    }

    /**
     * Replaces the database with the parked one when a restore completed. Must run before the
     * database is opened, while no connection to it exists.
     */
    fun applyIfReady(context: Context) {
        val directory = directory(context)
        if (!directory.exists()) return
        try {
            val stagedDatabase = File(directory, InternalDatabase.DB_NAME)
            if (!File(directory, READY_MARKER_NAME).isFile || !stagedDatabase.isFile) {
                Log.w(TAG, "Discarding the database of a restore that did not finish")
                return
            }
            val database = context.getDatabasePath(InternalDatabase.DB_NAME)
            // The sidecars of the replaced database must not be read as part of the restored one.
            SIDECAR_SUFFIXES.forEach { suffix ->
                val sidecar = database.resolveSibling("${InternalDatabase.DB_NAME}$suffix")
                check(!sidecar.exists() || sidecar.delete()) { "Failed to clear database sidecar" }
            }
            moveReplacing(stagedDatabase, database)
            SIDECAR_SUFFIXES.forEach { suffix ->
                val staged = File(directory, "${InternalDatabase.DB_NAME}$suffix")
                if (staged.isFile) moveReplacing(staged, database.resolveSibling(staged.name))
            }
            Log.i(TAG, "Restored database moved into place")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to move the restored database into place", e)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun moveReplacing(
        source: File,
        target: File,
    ) {
        if (source.renameTo(target)) return
        source.copyTo(target, overwrite = true)
        source.delete()
    }
}
