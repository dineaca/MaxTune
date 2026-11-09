/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

import android.net.Uri
import android.util.Log
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A single persisted error or crash record. */
data class ErrorLogEntry(
    val timeMillis: Long,
    val level: Int,
    val tag: String?,
    val message: String,
    val type: ErrorType,
    val appVersion: String?,
) {
    fun format(): String {
        val timestamp = TIMESTAMP_FORMATTER.format(Instant.ofEpochMilli(timeMillis))
        val levelLabel =
            when (level) {
                Log.WARN -> "W"
                Log.ERROR -> "E"
                Log.ASSERT -> "A"
                else -> "?"
            }
        val singleLineMessage = message.replace(System.lineSeparator(), "\n").replace("\n", "\n\t")
        return "$timestamp $levelLabel/${tag.orEmpty()} [${type.key}]: $singleLineMessage"
    }

    fun date(zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(timeMillis).atZone(zone).toLocalDate()

    companion object {
        val TIMESTAMP_FORMATTER: DateTimeFormatter =
            DateTimeFormatter
                .ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
                .withZone(ZoneId.systemDefault())
    }
}

/** Renders a stored row using the same layout as a live entry. */
fun ErrorLogRecord.format(): String =
    ErrorLogEntry(
        timeMillis = timeMillis,
        level = level,
        tag = tag,
        message = message,
        type = ErrorType.fromKey(type) ?: ErrorType.OTHER,
        appVersion = appVersion,
    ).format()

/**
 * State of the error log archive shown in settings.
 *
 * @param storedCount number of errors currently held in the database and not yet exported.
 * @param archivedFileCount number of exported log files present in the selected folder.
 * @param permissionValid `false` when a folder was chosen but its persisted access was revoked,
 *   for example because the folder was deleted or the app was reinstalled.
 */
data class ErrorLogArchiveSettings(
    val directoryUri: Uri? = null,
    val directoryName: String? = null,
    val storedCount: Int = 0,
    val archivedFileCount: Int = 0,
    val permissionValid: Boolean = true,
    val autoExportEnabled: Boolean = true,
    val enabledTypes: Set<ErrorType> = ErrorType.DEFAULT_ENABLED,
) {
    val hasDirectory: Boolean get() = directoryUri != null

    /** Errors are only archived when at least one category is selected. */
    val isRecordingEnabled: Boolean get() = enabledTypes.isNotEmpty()
}

/** Whether the archive folder could be used for an export run. */
enum class ErrorLogFolderStatus {
    AVAILABLE,

    /** No folder was ever chosen. */
    NOT_SELECTED,

    /** A folder was chosen, but its persisted write permission is gone. */
    PERMISSION_LOST,
}

/**
 * Outcome of an export run, used to give the user precise feedback.
 *
 * @param folderStatus why nothing was exported when the folder could not be used. Without it a run
 *   that never reached the folder looks exactly like one that found no errors to export.
 */
data class ErrorLogExportResult(
    val exportedDays: Int,
    val exportedEntries: Int,
    val failedDays: Int,
    val folderStatus: ErrorLogFolderStatus = ErrorLogFolderStatus.AVAILABLE,
)
