/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.ErrorLogAutoExportKey
import moe.rukamori.archivetune.constants.ErrorLogDirectoryNameKey
import moe.rukamori.archivetune.constants.ErrorLogDirectoryUriKey
import moe.rukamori.archivetune.constants.ErrorLogEnabledTypesKey
import moe.rukamori.archivetune.utils.dataStore
import timber.log.Timber
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps error and crash records in a dedicated database and copies each completed day into a
 * user-selected folder so logs survive uninstalling or clearing app data.
 *
 * A day is only removed from the database once its file has been written successfully, so an
 * interrupted export never loses records.
 */
@Singleton
class ErrorLogArchiveRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: ErrorLogDatabase,
    ) {
        private val exportLock = Mutex()
        private val dao get() = database.dao

        /**
         * Crashes cannot wait for a database write on a dying process, so they are appended to this
         * file and ingested on the next launch.
         */
        private val pendingCrashFile: File
            get() = File(context.filesDir, PENDING_CRASH_FILE_NAME)

        /**
         * Bumped whenever the archive folder changes on disk. The folder is not observable, so the
         * settings flow is nudged to re-read it after an export.
         */
        private val archiveRevision = MutableStateFlow(0L)

        /**
         * Re-reads the archive folder. Nothing notifies this app when files are added or removed
         * behind its back — a file manager, another process, or the user emptying the folder — so
         * the displayed file count is only trustworthy if the screen showing it asks for a fresh
         * read when it becomes visible.
         */
        fun refreshArchivedFiles() {
            archiveRevision.value++
        }

        fun observeSettings(): Flow<ErrorLogArchiveSettings> =
            combine(
                // Any preference write in the app emits here and each pass queries the archive
                // folder, so unrelated changes are filtered out before that happens.
                context.dataStore.data.map { preferences ->
                    ArchivePreferences(
                        directoryUri =
                            preferences[ErrorLogDirectoryUriKey]
                                ?.takeIf(String::isNotBlank)
                                ?.let(Uri::parse),
                        directoryName = preferences[ErrorLogDirectoryNameKey],
                        autoExportEnabled = preferences[ErrorLogAutoExportKey] ?: true,
                        enabledTypes = ErrorType.fromKeys(preferences[ErrorLogEnabledTypesKey]),
                    )
                }.distinctUntilChanged(),
                observeStoredCount(),
                archiveRevision,
            ) { preferences, storedCount, _ ->
                val permissionValid = preferences.directoryUri?.let(::hasPersistedWriteAccess) ?: true
                ErrorLogArchiveSettings(
                    directoryUri = preferences.directoryUri,
                    directoryName = preferences.directoryName,
                    storedCount = storedCount,
                    archivedFileCount =
                        preferences.directoryUri
                            ?.takeIf { permissionValid }
                            ?.let { archivedFileNames(it).size }
                            ?: 0,
                    permissionValid = permissionValid,
                    autoExportEnabled = preferences.autoExportEnabled,
                    enabledTypes = preferences.enabledTypes,
                )
            }.flowOn(Dispatchers.IO)

        /**
         * A broken archive must never take the app down, so a database failure degrades to an empty
         * archive instead of propagating out of the settings flow.
         */
        private fun observeStoredCount(): Flow<Int> =
            dao
                .observeCount()
                .catch { error ->
                    Timber.tag(TAG).w(error, "Unable to read the error log archive")
                    emit(0)
                }

        suspend fun append(entries: List<ErrorLogEntry>) {
            if (entries.isEmpty()) return
            val enabledTypes = enabledTypes()
            if (enabledTypes.isEmpty()) return
            val records =
                entries
                    .filter { it.type in enabledTypes }
                    .map { it.toRecord() }
            if (records.isEmpty()) return

            withContext(Dispatchers.IO) {
                dao.insertAll(records)
                dao.trimToNewest(MAX_STORED_ENTRIES)
                val retentionDays =
                    if (archiveDirectoryUri() != null) LOCAL_RETENTION_DAYS else UNARCHIVED_RETENTION_DAYS
                pruneOlderThan(retentionDays)
            }
        }

        /** The archive folder, or null when none is chosen or its write permission is gone. */
        private suspend fun archiveDirectoryUri(): Uri? =
            context.dataStore.data
                .first()[ErrorLogDirectoryUriKey]
                ?.takeIf(String::isNotBlank)
                ?.let(Uri::parse)
                ?.takeIf(::hasPersistedWriteAccess)

        /**
         * Drops days older than [days]. Without a reachable archive folder nothing ever moves the
         * records out of the database, so they are only kept for [UNARCHIVED_RETENTION_DAYS].
         */
        private suspend fun pruneOlderThan(days: Long) {
            withContext(Dispatchers.IO) {
                dao.deleteBefore(LocalDate.now().minusDays(days).toString())
            }
        }

        /**
         * Persists a fatal error without suspending. The process is about to be terminated, so the
         * record is staged in a file and moved into the database by [ingestPendingCrashes].
         */
        fun appendCrashBlocking(entry: ErrorLogEntry): Boolean =
            runCatching {
                pendingCrashFile.appendText(entry.toPendingLine())
                true
            }.getOrDefault(false)

        /** Moves crash records staged by a previous process into the database. */
        suspend fun ingestPendingCrashes() {
            withContext(Dispatchers.IO) {
                val file = pendingCrashFile
                if (!file.isFile) return@withContext
                val entries = runCatching { file.readLines().mapNotNull(::parsePendingLine) }.getOrElse { return@withContext }
                if (entries.isEmpty()) return@withContext
                append(entries)
                runCatching { file.delete() }
            }
        }

        suspend fun selectDirectory(uri: Uri) {
            withContext(Dispatchers.IO) {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                val directoryName = resolveDirectoryName(uri)
                context.dataStore.edit { preferences ->
                    preferences[ErrorLogDirectoryUriKey] = uri.toString()
                    preferences[ErrorLogDirectoryNameKey] = directoryName
                }
                archiveRevision.value++
            }
        }

        suspend fun setAutoExportEnabled(enabled: Boolean) {
            context.dataStore.edit { preferences ->
                preferences[ErrorLogAutoExportKey] = enabled
            }
        }

        suspend fun setEnabledTypes(types: Set<ErrorType>) {
            context.dataStore.edit { preferences ->
                preferences[ErrorLogEnabledTypesKey] = types.mapTo(mutableSetOf()) { it.key }
            }
        }

        suspend fun clearStoredLogs() {
            withContext(Dispatchers.IO) {
                dao.deleteAll()
                runCatching { pendingCrashFile.delete() }
            }
        }

        /**
         * Copies stored days into the configured folder and drops every day that was written
         * successfully. Today is still being appended to, so it is skipped unless [includeToday] is
         * set by an explicit user request.
         *
         * The automatic daily export skips days with fewer than [MIN_ENTRIES_PER_DAILY_FILE]
         * records, so the folder does not fill up with near-empty files. Those days stay in the
         * database until they age out. An explicit export from settings writes every day.
         */
        suspend fun exportStoredLogs(
            includeToday: Boolean = false,
            ignoreAutoExportPreference: Boolean = false,
        ): ErrorLogExportResult {
            val preferences = context.dataStore.data.first()

            val selectedUri =
                preferences[ErrorLogDirectoryUriKey]
                    ?.takeIf(String::isNotBlank)
                    ?.let(Uri::parse)
            val storedUri = selectedUri?.takeIf(::hasPersistedWriteAccess)
            if (storedUri == null) {
                // No folder, or its permission was revoked: nothing will ever export these
                // records, so the database is kept short instead of growing without bound.
                pruneOlderThan(UNARCHIVED_RETENTION_DAYS)
                return ErrorLogExportResult(
                    exportedDays = 0,
                    exportedEntries = 0,
                    failedDays = 0,
                    folderStatus =
                        if (selectedUri == null) {
                            ErrorLogFolderStatus.NOT_SELECTED
                        } else {
                            ErrorLogFolderStatus.PERMISSION_LOST
                        },
                )
            }

            val autoExportEnabled = preferences[ErrorLogAutoExportKey] ?: true
            if (!ignoreAutoExportPreference && !autoExportEnabled) return ErrorLogExportResult(0, 0, 0)

            val isDailyExport = !includeToday && !ignoreAutoExportPreference
            val minimumEntries = if (isDailyExport) MIN_ENTRIES_PER_DAILY_FILE else 1

            return exportLock.withLock {
                withContext(Dispatchers.IO) {
                    val days =
                        if (includeToday) {
                            dao.allDays()
                        } else {
                            dao.daysBefore(LocalDate.now().toString())
                        }
                    val existingNames = archivedFileNames(storedUri).toMutableSet()
                    var exportedDays = 0
                    var exportedEntries = 0
                    var failedDays = 0
                    days.forEach { day ->
                        val records = dao.recordsForDay(day)
                        if (records.size < minimumEntries) return@forEach
                        val fileName = nextArchiveFileName(day, existingNames)
                        if (writeToArchive(storedUri, fileName, buildArchiveContent(records))) {
                            existingNames += fileName
                            dao.deleteIds(records.map { it.id })
                            exportedDays++
                            exportedEntries += records.size
                        } else {
                            failedDays++
                        }
                    }
                    if (exportedDays > 0 || failedDays > 0) {
                        archiveRevision.value++
                    }
                    if (failedDays > 0 && exportedDays == 0) {
                        // The folder is set but could not be written (storage removed, provider
                        // gone): treat it as unavailable so the database still stays bounded.
                        pruneOlderThan(UNARCHIVED_RETENTION_DAYS)
                    }
                    ErrorLogExportResult(exportedDays, exportedEntries, failedDays)
                }
            }
        }

        /**
         * Renders one day as a file, headed by the build that produced the errors.
         *
         * The version comes from the records themselves rather than the running app, so a report
         * still names the build that failed even when the app was updated before the export ran.
         */
        private fun buildArchiveContent(records: List<ErrorLogRecord>): String {
            val versions = records.mapNotNull { it.appVersion?.takeIf(String::isNotBlank) }.distinct()
            return buildString {
                appendLine("App version: ${versions.joinToString().ifBlank { "unknown" }}")
                appendLine()
                records.forEach { appendLine(it.format()) }
            }
        }

        /**
         * Picks a name that is not taken yet, so exporting the same day twice keeps both files
         * instead of relying on the storage provider to resolve the clash.
         */
        private fun nextArchiveFileName(
            day: String,
            takenNames: Set<String>,
        ): String {
            val baseName = "$ERROR_LOG_FILE_PREFIX$day$LOG_FILE_EXTENSION"
            if (baseName !in takenNames) return baseName
            var counter = 2
            while (true) {
                val candidate = "$ERROR_LOG_FILE_PREFIX$day-$counter$LOG_FILE_EXTENSION"
                if (candidate !in takenNames) return candidate
                counter++
            }
        }

        /** Display names of the log files this app wrote into the archive folder. */
        private fun archivedFileNames(treeUri: Uri): List<String> =
            runCatching {
                val childrenUri =
                    DocumentsContract.buildChildDocumentsUriUsingTree(
                        treeUri,
                        DocumentsContract.getTreeDocumentId(treeUri),
                    )
                context.contentResolver
                    .query(
                        childrenUri,
                        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        val nameColumn =
                            cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        buildList {
                            while (cursor.moveToNext()) {
                                val name = cursor.getString(nameColumn) ?: continue
                                // The extension is deliberately not part of the test. A storage
                                // provider may hand back a display name with the extension hidden,
                                // or with a de-duplication suffix appended after it, and dropping
                                // those files would under-report what the folder actually holds.
                                if (isArchivedErrorLogName(name)) {
                                    add(name)
                                }
                            }
                        }
                    }.orEmpty()
            }.getOrDefault(emptyList())

        private suspend fun enabledTypes(): Set<ErrorType> =
            ErrorType.fromKeys(context.dataStore.data.first()[ErrorLogEnabledTypesKey])

        /**
         * Writes one exported file. The name is already known to be free, so nothing exported
         * earlier is replaced and the reader keeps a per-run file.
         */
        private fun writeToArchive(
            treeUri: Uri,
            displayName: String,
            content: String,
        ): Boolean =
            runCatching {
                val target = createChildDocument(treeUri, displayName) ?: return false
                context.contentResolver.openOutputStream(target, "w")?.use { output ->
                    output.write(content.toByteArray())
                } != null
            }.getOrDefault(false)

        private fun createChildDocument(
            treeUri: Uri,
            displayName: String,
        ): Uri? {
            val parentDocumentUri =
                DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri),
                )
            return DocumentsContract.createDocument(
                context.contentResolver,
                parentDocumentUri,
                LOG_MIME_TYPE,
                displayName,
            )
        }

        private fun hasPersistedWriteAccess(uri: Uri): Boolean =
            context.contentResolver.persistedUriPermissions.any { permission ->
                permission.uri == uri && permission.isWritePermission
            }

        private fun resolveDirectoryName(uri: Uri): String {
            val documentId = DocumentsContract.getTreeDocumentId(uri)
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, documentId)
            return context.contentResolver
                .query(
                    documentUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor -> cursor.readDisplayName() }
                ?.takeIf(String::isNotBlank)
                ?: documentId.substringAfterLast(':').ifBlank { documentId }
        }

        private fun Cursor.readDisplayName(): String? =
            if (moveToFirst()) {
                getString(getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
            } else {
                null
            }

        private data class ArchivePreferences(
            val directoryUri: Uri?,
            val directoryName: String?,
            val autoExportEnabled: Boolean,
            val enabledTypes: Set<ErrorType>,
        )

        companion object {
            private const val TAG = "ErrorLogArchive"
            private const val LOG_FILE_EXTENSION = ".log"
            private const val LOG_MIME_TYPE = "text/plain"
            private const val PENDING_CRASH_FILE_NAME = "pending_error_log_crashes.txt"
            private const val LOCAL_RETENTION_DAYS = 14L

            /** Retention while no archive folder is set or it cannot be written. */
            private const val UNARCHIVED_RETENTION_DAYS = 3L

            /** A day needs at least this many records before the daily export writes it to a file. */
            private const val MIN_ENTRIES_PER_DAILY_FILE = 10
            private const val MAX_STORED_ENTRIES = 5_000

            /** The selected folder is device-bound and must not travel inside a backup. */
            val NON_PORTABLE_PREFERENCE_KEYS: Set<String> =
                setOf(
                    ErrorLogDirectoryUriKey.name,
                    ErrorLogDirectoryNameKey.name,
                )
        }
    }

/** Prefix written on every newly exported error log. */
internal const val ERROR_LOG_FILE_PREFIX = "maxtune-errors-"

/** Prefix used before the rebrand. Files carrying it are still this app's exports. */
internal const val LEGACY_ERROR_LOG_FILE_PREFIX = "archivetune-errors-"

/**
 * Both prefixes count as an archived log. A folder chosen before the rebrand still holds files
 * under the old name, and matching only the new one would report them as missing and let the
 * settings screen claim the folder is empty while the user is looking at the files in it.
 */
internal fun isArchivedErrorLogName(name: String): Boolean =
    name.startsWith(ERROR_LOG_FILE_PREFIX) || name.startsWith(LEGACY_ERROR_LOG_FILE_PREFIX)

private fun ErrorLogEntry.toRecord(): ErrorLogRecord =
    ErrorLogRecord(
        timeMillis = timeMillis,
        day = date().toString(),
        level = level,
        type = type.key,
        tag = tag,
        message = message,
        appVersion = appVersion,
    )

private const val PENDING_FIELD_SEPARATOR = "\u001F"

/** Newlines are escaped so a multi-line stack trace stays on a single staged line. */
private fun ErrorLogEntry.toPendingLine(): String =
    listOf(
        timeMillis.toString(),
        level.toString(),
        type.key,
        tag.orEmpty(),
        appVersion.orEmpty(),
        message.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", ""),
    ).joinToString(PENDING_FIELD_SEPARATOR, postfix = "\n")

private fun parsePendingLine(line: String): ErrorLogEntry? {
    if (line.isBlank()) return null
    val fields = line.split(PENDING_FIELD_SEPARATOR)
    if (fields.size < 6) return null
    val timeMillis = fields[0].toLongOrNull() ?: return null
    val level = fields[1].toIntOrNull() ?: return null
    return ErrorLogEntry(
        timeMillis = timeMillis,
        level = level,
        tag = fields[3].takeIf(String::isNotBlank),
        message = fields[5].unescapePendingMessage(),
        type = ErrorType.fromKey(fields[2]) ?: ErrorType.OTHER,
        appVersion = fields[4].takeIf(String::isNotBlank),
    )
}

private fun String.unescapePendingMessage(): String {
    val builder = StringBuilder(length)
    var index = 0
    while (index < length) {
        val character = this[index]
        if (character == '\\' && index + 1 < length) {
            when (this[index + 1]) {
                'n' -> builder.append('\n')
                '\\' -> builder.append('\\')
                else -> builder.append(this[index + 1])
            }
            index += 2
        } else {
            builder.append(character)
            index++
        }
    }
    return builder.toString()
}
