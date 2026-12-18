/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.common.collect.ImmutableList
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.AppRestarter
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.RedownloadOnRestoreKey
import moe.rukamori.archivetune.backup.BackupArchiveCategory
import moe.rukamori.archivetune.backup.BackupArchiveRepository
import moe.rukamori.archivetune.backup.BackupOperationCoordinator
import moe.rukamori.archivetune.backup.BackupArchiveStep
import moe.rukamori.archivetune.backup.CreateBackupUseCase
import moe.rukamori.archivetune.backup.CheckScheduledBackupDirectoryUseCase
import moe.rukamori.archivetune.backup.ObserveScheduledBackupRunStatusUseCase
import moe.rukamori.archivetune.backup.ObserveScheduledBackupSettingsUseCase
import moe.rukamori.archivetune.backup.PlaylistBackupRepository
import moe.rukamori.archivetune.backup.ScheduledBackupDirectoryStatus
import moe.rukamori.archivetune.backup.ScheduledBackupFrequency
import moe.rukamori.archivetune.backup.ScheduledBackupRepository
import moe.rukamori.archivetune.backup.ScheduledBackupRunStatus
import moe.rukamori.archivetune.backup.ScheduledBackupSettings
import moe.rukamori.archivetune.backup.UpdateScheduledBackupUseCase
import moe.rukamori.archivetune.downloads.RestoredDownloadsRepository
import moe.rukamori.archivetune.db.InternalDatabase
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.PendingDatabaseRestore
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.extensions.div
import moe.rukamori.archivetune.extensions.zipInputStream
import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.playback.MusicService.Companion.PERSISTENT_QUEUE_FILE
import moe.rukamori.archivetune.modules.ModuleRepository
import moe.rukamori.archivetune.modules.RestoreModuleBackupUseCase
import moe.rukamori.archivetune.modules.readModuleBytes
import moe.rukamori.archivetune.playlistexport.ExportPlaylistAsCsvUseCase
import moe.rukamori.archivetune.playlistexport.ExportablePlaylist
import moe.rukamori.archivetune.playlistexport.ObserveExportablePlaylistsUseCase
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.readableTreePath
import moe.rukamori.archivetune.utils.reportException
import org.xmlpull.v1.XmlPullParser
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.PushbackReader
import java.io.Reader
import java.io.StringReader
import java.time.LocalDate
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

data class BackupRestoreProgressUi(
    val title: String,
    val step: String,
    val percent: Int,
    val indeterminate: Boolean,
)

enum class BackupCategory {
    ACCOUNT,
    SETTINGS,
    HOME,
    LIBRARY,
    DOWNLOADS,
}

data class BackupValidationResult(
    val isValid: Boolean,
    val availableCategories: Set<BackupCategory>,
    val errorMessage: String?,
)

sealed interface ScheduledBackupScreenState {
    data object Loading : ScheduledBackupScreenState

    @Immutable
    data class Success(
        val data: ScheduledBackupUiData,
    ) : ScheduledBackupScreenState

    data object Empty : ScheduledBackupScreenState

    data class Error(
        @StringRes val messageRes: Int,
    ) : ScheduledBackupScreenState
}

@Immutable
data class ScheduledBackupUiData(
    val enabled: Boolean,
    val frequency: ScheduledBackupFrequency,
    val customDateEpochDay: Long?,
    val customDateLabel: String?,
    val directoryName: String?,
    val overwriteExisting: Boolean,
    val showCustomDatePicker: Boolean,
    /** Readable path of the backup location, e.g. `/storage/emulated/0/Backups`. */
    val directoryPath: String? = null,
    val directoryStatus: ScheduledBackupDirectoryStatus = ScheduledBackupDirectoryStatus.NOT_SET,
    val lastSuccessLabel: String? = null,
    val lastFailureLabel: String? = null,
    val lastFailureMessage: String? = null,
) {
    /** Scheduled backups can only be switched on once the location is writable. */
    val canEnable: Boolean get() = directoryStatus == ScheduledBackupDirectoryStatus.OK
}

sealed interface ExportPlaylistScreenState {
    data object Loading : ExportPlaylistScreenState

    @Immutable
    data class Success(
        val playlists: ImmutableList<ExportPlaylistUiModel>,
        val isPickerVisible: Boolean,
        val isExporting: Boolean,
    ) : ExportPlaylistScreenState

    data object Empty : ExportPlaylistScreenState

    @Immutable
    data class Error(
        @StringRes val messageRes: Int,
    ) : ExportPlaylistScreenState
}

@Immutable
data class ExportPlaylistUiModel(
    val id: String,
    val name: String,
    val songCount: Int,
)

sealed interface ExportPlaylistEvent {
    @Immutable
    data class CreateDocument(
        val suggestedFileName: String,
    ) : ExportPlaylistEvent

    @Immutable
    data class ShowMessage(
        @StringRes val messageRes: Int,
    ) : ExportPlaylistEvent
}

internal fun readCsvRecords(reader: Reader): Sequence<List<String>> =
    sequence {
        val pushbackReader = if (reader is PushbackReader) reader else PushbackReader(reader, 1)
        val record = ArrayList<String>(8)
        val field = StringBuilder(64)
        var inQuotes = false

        fun endField() {
            record.add(field.toString())
            field.setLength(0)
        }

        suspend fun SequenceScope<List<String>>.endRecord() {
            endField()
            val anyContent = record.any { it.isNotBlank() }
            if (anyContent) {
                yield(record.toList())
            }
            record.clear()
        }

        while (true) {
            val value = pushbackReader.read()
            if (value == -1) {
                if (field.isNotEmpty() || record.isNotEmpty()) {
                    endRecord()
                }
                break
            }

            val ch = value.toChar()
            when (ch) {
                '"' -> {
                    if (inQuotes) {
                        val next = pushbackReader.read()
                        if (next == '"'.code) {
                            field.append('"')
                        } else {
                            inQuotes = false
                            if (next != -1) pushbackReader.unread(next)
                        }
                    } else {
                        if (field.isEmpty()) {
                            inQuotes = true
                        } else {
                            field.append('"')
                        }
                    }
                }

                ',' -> {
                    if (inQuotes) {
                        field.append(',')
                    } else {
                        endField()
                    }
                }

                '\n' -> {
                    if (inQuotes) {
                        field.append('\n')
                    } else {
                        endRecord()
                    }
                }

                '\r' -> {
                    if (inQuotes) {
                        field.append('\r')
                    } else {
                        val next = pushbackReader.read()
                        if (next != '\n'.code && next != -1) pushbackReader.unread(next)
                        endRecord()
                    }
                }

                else -> {
                    field.append(ch)
                }
            }
        }
    }

@HiltViewModel
class BackupRestoreViewModel
    @Inject
    constructor(
        val database: MusicDatabase,
        private val createBackupUseCase: CreateBackupUseCase,
        private val backupOperationCoordinator: BackupOperationCoordinator,
        observeScheduledBackupSettings: ObserveScheduledBackupSettingsUseCase,
        observeScheduledBackupRunStatus: ObserveScheduledBackupRunStatusUseCase,
        private val checkScheduledBackupDirectory: CheckScheduledBackupDirectoryUseCase,
        private val updateScheduledBackup: UpdateScheduledBackupUseCase,
        private val observeExportablePlaylists: ObserveExportablePlaylistsUseCase,
        private val exportPlaylistAsCsv: ExportPlaylistAsCsvUseCase,
        private val restoreModuleBackup: RestoreModuleBackupUseCase,
    ) : ViewModel() {
        private val _backupRestoreProgress = MutableStateFlow<BackupRestoreProgressUi?>(null)
        val backupRestoreProgress: StateFlow<BackupRestoreProgressUi?> = _backupRestoreProgress.asStateFlow()

        private val _backupEvent = MutableSharedFlow<String>(extraBufferCapacity = 1)
        val backupEvent: SharedFlow<String> = _backupEvent.asSharedFlow()

        private val _scheduledBackupState = MutableStateFlow<ScheduledBackupScreenState>(ScheduledBackupScreenState.Loading)
        val scheduledBackupState: StateFlow<ScheduledBackupScreenState> = _scheduledBackupState.asStateFlow()

        private val _scheduledBackupEvent = MutableSharedFlow<Int>(extraBufferCapacity = 1)
        val scheduledBackupEvent: SharedFlow<Int> = _scheduledBackupEvent.asSharedFlow()

        private val _exportPlaylistState = MutableStateFlow<ExportPlaylistScreenState>(ExportPlaylistScreenState.Loading)
        val exportPlaylistState: StateFlow<ExportPlaylistScreenState> = _exportPlaylistState.asStateFlow()

        private val _exportPlaylistEvent = MutableSharedFlow<ExportPlaylistEvent>(extraBufferCapacity = 1)
        val exportPlaylistEvent: SharedFlow<ExportPlaylistEvent> = _exportPlaylistEvent.asSharedFlow()

        private var scheduledBackupSettings: ScheduledBackupSettings? = null
        private var showCustomDatePicker = false
        private var scheduledBackupUpdateJob: Job? = null
        private var manualBackupJob: Job? = null
        private var restoreJob: Job? = null
        private var exportablePlaylists: ImmutableList<ExportablePlaylist> = ImmutableList.of()
        private var pendingExportPlaylistId: String? = null
        private var exportPlaylistListJob: Job? = null
        private var exportPlaylistJob: Job? = null

        private var scheduledBackupDirectoryStatus = ScheduledBackupDirectoryStatus.NOT_SET
        private var scheduledBackupRunStatus = ScheduledBackupRunStatus()

        init {
            viewModelScope.launch {
                observeScheduledBackupSettings()
                    .catch {
                        _scheduledBackupState.value =
                            ScheduledBackupScreenState.Error(R.string.scheduled_backup_load_failed)
                    }.collect { settings ->
                        scheduledBackupSettings = settings
                        scheduledBackupDirectoryStatus = checkDirectory(settings)
                        publishScheduledBackupState()
                    }
            }
            viewModelScope.launch {
                observeScheduledBackupRunStatus()
                    .catch { reportException(it) }
                    .collect { status ->
                        scheduledBackupRunStatus = status
                        publishScheduledBackupState()
                    }
            }
            observeExportPlaylists()
        }

        private suspend fun checkDirectory(settings: ScheduledBackupSettings?): ScheduledBackupDirectoryStatus =
            withContext(Dispatchers.IO) {
                runCatching { checkScheduledBackupDirectory(settings?.directoryUri) }
                    .getOrElse { failure ->
                        reportException(failure)
                        ScheduledBackupDirectoryStatus.MISSING
                    }
            }

        /**
         * Re-checks the backup location. It is not observable (the folder can be deleted or its
         * permission revoked outside the app), so the screen calls this whenever it is resumed.
         */
        fun refreshScheduledBackupDirectory() {
            viewModelScope.launch {
                val status = checkDirectory(scheduledBackupSettings)
                if (status != scheduledBackupDirectoryStatus) {
                    scheduledBackupDirectoryStatus = status
                    publishScheduledBackupState()
                }
            }
        }

        fun onExportPlaylistClick() {
            when (val state = _exportPlaylistState.value) {
                ExportPlaylistScreenState.Loading -> Unit
                ExportPlaylistScreenState.Empty -> {
                    _exportPlaylistEvent.tryEmit(
                        ExportPlaylistEvent.ShowMessage(R.string.export_playlist_empty),
                    )
                }

                is ExportPlaylistScreenState.Error -> observeExportPlaylists()
                is ExportPlaylistScreenState.Success -> {
                    if (!state.isExporting) {
                        _exportPlaylistState.value = state.copy(isPickerVisible = true)
                    }
                }
            }
        }

        fun onExportPlaylistPickerDismissed() {
            val state = _exportPlaylistState.value as? ExportPlaylistScreenState.Success ?: return
            if (state.isPickerVisible) {
                _exportPlaylistState.value = state.copy(isPickerVisible = false)
            }
        }

        fun onExportPlaylistSelected(playlistId: String) {
            val state = _exportPlaylistState.value as? ExportPlaylistScreenState.Success ?: return
            if (state.isExporting) return
            val playlist = exportablePlaylists.firstOrNull { item -> item.id == playlistId } ?: return
            pendingExportPlaylistId = playlist.id
            _exportPlaylistState.value = state.copy(isPickerVisible = false)
            _exportPlaylistEvent.tryEmit(
                ExportPlaylistEvent.CreateDocument(playlist.suggestedFileName),
            )
        }

        fun onExportPlaylistDestinationSelected(destination: Uri?) {
            val playlistId = pendingExportPlaylistId
            pendingExportPlaylistId = null
            if (destination == null || playlistId == null || exportPlaylistJob?.isActive == true) return

            val state = _exportPlaylistState.value as? ExportPlaylistScreenState.Success ?: return
            _exportPlaylistState.value = state.copy(isExporting = true)
            exportPlaylistJob =
                viewModelScope.launch {
                    try {
                        exportPlaylistAsCsv(playlistId = playlistId, destination = destination)
                        _exportPlaylistEvent.emit(
                            ExportPlaylistEvent.ShowMessage(R.string.export_playlist_success),
                        )
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (exception: Exception) {
                        reportException(exception)
                        _exportPlaylistState.value =
                            ExportPlaylistScreenState.Error(R.string.export_playlist_failed_retry)
                        _exportPlaylistEvent.emit(
                            ExportPlaylistEvent.ShowMessage(R.string.export_playlist_failed),
                        )
                    } finally {
                        val currentState = _exportPlaylistState.value
                        if (currentState is ExportPlaylistScreenState.Success && currentState.isExporting) {
                            _exportPlaylistState.value =
                                if (currentState.playlists.isEmpty()) {
                                    ExportPlaylistScreenState.Empty
                                } else {
                                    currentState.copy(isExporting = false)
                                }
                        }
                    }
                }
        }

        private fun observeExportPlaylists() {
            exportPlaylistListJob?.cancel()
            _exportPlaylistState.value = ExportPlaylistScreenState.Loading
            exportPlaylistListJob =
                viewModelScope.launch {
                    observeExportablePlaylists()
                        .catch { exception ->
                            if (exception is CancellationException) throw exception
                            reportException(exception)
                            _exportPlaylistState.value =
                                ExportPlaylistScreenState.Error(R.string.export_playlist_load_failed_retry)
                        }.collect { playlists ->
                            exportablePlaylists = ImmutableList.copyOf(playlists)
                            if (playlists.isEmpty()) {
                                val currentState = _exportPlaylistState.value as? ExportPlaylistScreenState.Success
                                _exportPlaylistState.value =
                                    if (currentState?.isExporting == true) {
                                        currentState.copy(
                                            playlists = ImmutableList.of(),
                                            isPickerVisible = false,
                                        )
                                    } else {
                                        ExportPlaylistScreenState.Empty
                                    }
                            } else {
                                val currentState = _exportPlaylistState.value as? ExportPlaylistScreenState.Success
                                _exportPlaylistState.value =
                                    ExportPlaylistScreenState.Success(
                                        playlists =
                                            ImmutableList.copyOf(
                                                playlists.map { playlist ->
                                                    ExportPlaylistUiModel(
                                                        id = playlist.id,
                                                        name = playlist.name,
                                                        songCount = playlist.songCount,
                                                    )
                                                },
                                            ),
                                        isPickerVisible = currentState?.isPickerVisible == true,
                                        isExporting = currentState?.isExporting == true,
                                    )
                            }
                        }
                }
        }

        private fun emitProgress(
            title: String,
            step: String,
            percent: Int,
            indeterminate: Boolean,
        ) {
            _backupRestoreProgress.value =
                BackupRestoreProgressUi(
                    title = title,
                    step = step,
                    percent = percent.coerceIn(0, 100),
                    indeterminate = indeterminate,
                )
        }

        fun backup(
            context: Context,
            uri: Uri,
            categories: Set<BackupCategory>,
        ) {
            if (manualBackupJob?.isActive == true || restoreJob?.isActive == true) return
            manualBackupJob =
                viewModelScope.launch(Dispatchers.IO) {
                    val title = context.getString(R.string.backup_in_progress)
                    try {
                        createBackupUseCase(
                            uri = uri,
                            categories = categories.mapTo(linkedSetOf()) { BackupArchiveCategory.valueOf(it.name) },
                        ) { progress ->
                            val step =
                                when (progress.step) {
                                    BackupArchiveStep.EXPORT_SETTINGS -> {
                                        context.getString(R.string.backup_step_export_settings)
                                    }

                                    BackupArchiveStep.CHECKPOINT_DATABASE -> {
                                        context.getString(R.string.backup_step_checkpoint_database)
                                    }

                                    BackupArchiveStep.COPY_DATABASE_FILE -> {
                                        context.getString(R.string.backup_step_copying_file, progress.fileName.orEmpty())
                                    }
                                }
                            emitProgress(title, step, progress.percent, progress.indeterminate)
                        }

                        val msg = context.getString(R.string.backup_create_success)
                        _backupEvent.tryEmit(msg)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (exception: Exception) {
                        reportException(exception)
                        val msg = exception.message ?: context.getString(R.string.backup_create_failed)
                        _backupEvent.tryEmit(msg)
                    } finally {
                        _backupRestoreProgress.value = null
                    }
                }
        }

        fun onScheduledBackupEnabledChanged(enabled: Boolean) {
            if (enabled && scheduledBackupDirectoryStatus != ScheduledBackupDirectoryStatus.OK) {
                _scheduledBackupEvent.tryEmit(R.string.scheduled_backup_requires_location)
                return
            }
            updateScheduledBackup { updateScheduledBackup.setEnabled(enabled) }
        }

        fun onScheduledBackupFrequencySelected(frequency: ScheduledBackupFrequency) {
            if (frequency == ScheduledBackupFrequency.CUSTOM) {
                showCustomDatePicker = true
                publishScheduledBackupState(
                    scheduledBackupSettings?.copy(frequency = frequency)
                        ?: ScheduledBackupSettings(frequency = frequency),
                )
                return
            }
            updateScheduledBackup { updateScheduledBackup.setFrequency(frequency) }
        }

        fun onScheduledBackupCustomDateSelected(epochDay: Long) {
            showCustomDatePicker = false
            updateScheduledBackup { updateScheduledBackup.setCustomDate(epochDay) }
        }

        fun onScheduledBackupCustomDateDismissed() {
            showCustomDatePicker = false
            publishScheduledBackupState()
        }

        fun onScheduledBackupDirectorySelected(uri: Uri) {
            updateScheduledBackup(
                successMessageRes = R.string.scheduled_backup_directory_saved,
            ) { updateScheduledBackup.setDirectory(uri) }
        }

        fun onScheduledBackupOverwriteChanged(overwriteExisting: Boolean) {
            updateScheduledBackup { updateScheduledBackup.setOverwrite(overwriteExisting) }
        }

        private fun updateScheduledBackup(
            @StringRes successMessageRes: Int? = null,
            update: suspend () -> ScheduledBackupSettings,
        ) {
            scheduledBackupUpdateJob?.cancel()
            scheduledBackupUpdateJob =
                viewModelScope.launch {
                    try {
                        val settings = withContext(Dispatchers.IO) { update() }
                        scheduledBackupSettings = settings
                        scheduledBackupDirectoryStatus = checkDirectory(settings)
                        publishScheduledBackupState(settings)
                        successMessageRes?.let { _scheduledBackupEvent.emit(it) }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (exception: Exception) {
                        reportException(exception)
                        _scheduledBackupState.value =
                            ScheduledBackupScreenState.Error(R.string.scheduled_backup_update_failed)
                        _scheduledBackupEvent.emit(R.string.scheduled_backup_update_failed)
                    }
                }
        }

        private fun publishScheduledBackupState(settings: ScheduledBackupSettings? = scheduledBackupSettings) {
            if (settings == null && !showCustomDatePicker) {
                _scheduledBackupState.value = ScheduledBackupScreenState.Empty
                return
            }
            val resolved = settings ?: ScheduledBackupSettings(frequency = ScheduledBackupFrequency.CUSTOM)
            val formattedCustomDate =
                resolved.customDateEpochDay?.let { epochDay ->
                    LocalDate
                        .ofEpochDay(epochDay)
                        .format(
                            java.time.format.DateTimeFormatter
                                .ofLocalizedDate(FormatStyle.MEDIUM)
                                .withLocale(Locale.getDefault()),
                        )
                }
            _scheduledBackupState.value =
                ScheduledBackupScreenState.Success(
                    ScheduledBackupUiData(
                        enabled = resolved.enabled,
                        frequency = resolved.frequency,
                        customDateEpochDay = resolved.customDateEpochDay,
                        customDateLabel = formattedCustomDate,
                        directoryName = resolved.directoryName,
                        overwriteExisting = resolved.overwriteExisting,
                        showCustomDatePicker = showCustomDatePicker,
                        directoryPath = resolved.directoryUri?.readableTreePath(resolved.directoryName),
                        directoryStatus = scheduledBackupDirectoryStatus,
                        lastSuccessLabel = scheduledBackupRunStatus.lastSuccessAtMillis?.let(::formatRunTime),
                        lastFailureLabel = scheduledBackupRunStatus.lastFailureAtMillis?.let(::formatRunTime),
                        lastFailureMessage = scheduledBackupRunStatus.lastFailureMessage,
                    ),
                )
        }

        private fun formatRunTime(epochMillis: Long): String =
            java.time.Instant
                .ofEpochMilli(epochMillis)
                .atZone(java.time.ZoneId.systemDefault())
                .format(
                    java.time.format.DateTimeFormatter
                        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                        .withLocale(Locale.getDefault()),
                )

        fun restore(
            context: Context,
            uri: Uri,
            categories: Set<BackupCategory>,
        ) {
            if (restoreJob?.isActive == true || manualBackupJob?.isActive == true) return
            restoreJob = viewModelScope.launch(Dispatchers.IO) {
                backupOperationCoordinator.withLock {
                    val title = context.getString(R.string.restore_in_progress)
                    try {
                        val includeSettings = BackupCategory.SETTINGS in categories
                        val includeAccount = BackupCategory.ACCOUNT in categories
                        val includeLibrary = BackupCategory.LIBRARY in categories
                        val includeDownloads = BackupCategory.DOWNLOADS in categories
                        val includeHome = BackupCategory.HOME in categories
                        val settingsExcludedKeys = if (includeAccount) emptySet() else ACCOUNT_PREF_KEYS
                        emitProgress(
                            title = title,
                            step = context.getString(R.string.restore_step_verifying),
                            percent = 0,
                            indeterminate = true,
                        )

                        val entryNames = ArrayList<String>()
                        var hasDb = false
                        context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.zipInputStream().use { zip ->
                                var entry = zip.nextEntry
                                while (entry != null) {
                                    entryNames.add(entry.name)
                                    if (entry.name == InternalDatabase.DB_NAME) hasDb = true
                                    entry = zip.nextEntry
                                }
                            }
                        }
                        if (includeLibrary && !hasDb) throw IllegalStateException("Backup missing database")

                        val restoreEntries =
                            entryNames.filter { name ->
                                (includeSettings && (name == SETTINGS_XML_FILENAME || name == SETTINGS_FILENAME || name == ModuleRepository.BACKUP_ENTRY)) ||
                                    (includeHome && name == HOME_XML_FILENAME) ||
                                    (includeDownloads && name == RestoredDownloadsRepository.DOWNLOADED_SONGS_BACKUP_ENTRY) ||
                                    (
                                        includeLibrary && (
                                            name == PlaylistBackupRepository.BACKUP_ENTRY ||
                                                name == InternalDatabase.DB_NAME ||
                                                name == "${InternalDatabase.DB_NAME}-wal" ||
                                                name == "${InternalDatabase.DB_NAME}-shm" ||
                                                name == "${InternalDatabase.DB_NAME}-journal"
                                        )
                                    )
                            }

                        val totalUnits = 1 + (if (includeLibrary) 1 else 0) + restoreEntries.size
                        val unitSpan = 100f / totalUnits.coerceAtLeast(1)
                        var completedUnits = 0

                        fun emit(
                            step: String,
                            indeterminate: Boolean,
                        ) {
                            val p = (completedUnits * unitSpan).roundToInt().coerceIn(0, 100)
                            emitProgress(title = title, step = step, percent = p, indeterminate = indeterminate)
                        }

                        currentCoroutineContext().ensureActive()
                        withContext(NonCancellable) {
                            completedUnits++
                            if (includeLibrary) {
                                emit(context.getString(R.string.restore_step_stopping_playback), indeterminate = true)
                                context.stopService(Intent(context, MusicService::class.java))
                                completedUnits++
                            }

                            // A list left by an earlier restore must not stand in for this backup's list.
                            RestoredDownloadsRepository.pendingManifestFile(context).delete()
                            PlaylistBackupRepository.pendingFile(context).delete()
                            // The same holds for database files an unfinished restore left behind.
                            PendingDatabaseRestore.discard(context)

                            // "Enable scheduled backup" as the settings entry held it; null when the
                            // entry was not restored or does not carry it.
                            var settingsEntryRestored = false
                            var restoredScheduledBackupEnabled: Boolean? = null

                            context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                                stream.zipInputStream().use { zip ->
                                    var entry = zip.nextEntry
                                    while (entry != null) {
                                        val name = entry.name
                                        if (name !in restoreEntries) {
                                            entry = zip.nextEntry
                                            continue
                                        }
                                        when (name) {
                                            SETTINGS_XML_FILENAME -> {
                                                emit(context.getString(R.string.restore_step_restoring_settings), indeterminate = true)
                                                restoredScheduledBackupEnabled =
                                                    restoreSettingsFromXml(
                                                        context = context,
                                                        inputStream = zip,
                                                        excludedKeyNames = settingsExcludedKeys,
                                                        replacesKey = { key -> isRestoredBySettingsEntry(key) },
                                                    )
                                                settingsEntryRestored = true
                                            }

                                            HOME_XML_FILENAME -> {
                                                emit(context.getString(R.string.restore_step_restoring_file, name), indeterminate = true)
                                                restoreSettingsFromXml(
                                                    context = context,
                                                    inputStream = zip,
                                                    replacesKey = { key -> key in BackupArchiveRepository.HOME_PREFERENCE_KEYS },
                                                )
                                            }

                                            SETTINGS_FILENAME -> {
                                                emit(context.getString(R.string.restore_step_restoring_settings), indeterminate = true)
                                                val settingsDir = context.filesDir / "datastore"
                                                if (!settingsDir.exists()) settingsDir.mkdirs()
                                                (settingsDir / SETTINGS_FILENAME).outputStream().use { out ->
                                                    zip.copyTo(out)
                                                }
                                            }

                                            ModuleRepository.BACKUP_ENTRY -> {
                                                emit(context.getString(R.string.restore_step_restoring_settings), indeterminate = true)
                                                restoreModuleBackup(zip.readModuleBytes(ModuleRepository.MAX_REGISTRY_BYTES))
                                            }

                                            RestoredDownloadsRepository.DOWNLOADED_SONGS_BACKUP_ENTRY -> {
                                                RestoredDownloadsRepository.pendingManifestFile(context).outputStream().use { out ->
                                                    zip.copyTo(out)
                                                }
                                            }

                                            // Applied on the next start, once the restored database is open.
                                            PlaylistBackupRepository.BACKUP_ENTRY -> {
                                                emit(context.getString(R.string.restore_step_restoring_file, name), indeterminate = true)
                                                PlaylistBackupRepository.pendingFile(context).outputStream().use { out ->
                                                    zip.copyTo(out)
                                                }
                                            }

                                            InternalDatabase.DB_NAME,
                                            "${InternalDatabase.DB_NAME}-wal",
                                            "${InternalDatabase.DB_NAME}-shm",
                                            "${InternalDatabase.DB_NAME}-journal",
                                            -> {
                                                emit(context.getString(R.string.restore_step_restoring_file, name), indeterminate = true)
                                                // The database stays open and in use while the app is on
                                                // screen, so its files are parked and moved into place on
                                                // the next start instead of being replaced here.
                                                val dbFile = PendingDatabaseRestore.stagedFile(context, name)
                                                FileOutputStream(dbFile).use { out ->
                                                    zip.copyTo(out)
                                                }
                                            }
                                        }
                                        completedUnits++
                                        entry = zip.nextEntry
                                    }
                                }
                            }

                            // The backup location never travels with a backup, so a schedule that was
                            // on waits for a location on this device (and the user is reminded once
                            // the app has restarted). A failure here must not fail the restore.
                            if (settingsEntryRestored) {
                                try {
                                    updateScheduledBackup.applyRestoredEnabled(restoredScheduledBackupEnabled)
                                } catch (e: Exception) {
                                    reportException(e)
                                }
                            }

                            emitProgress(
                                title = title,
                                step = context.getString(R.string.restore_step_restarting),
                                percent = 100,
                                indeterminate = true,
                            )

                            withContext(Dispatchers.Main) {
                                AppToast.show(context, R.string.restore_success, Toast.LENGTH_SHORT)
                            }

                            try {
                                context.filesDir.resolve(PERSISTENT_QUEUE_FILE).delete()
                            } catch (_: Exception) {
                            }

                            if (includeDownloads) {
                                context.dataStore.edit { prefs ->
                                    prefs[RedownloadOnRestoreKey] = true
                                }
                            }

                            _backupRestoreProgress.value = null
                            // Last step, so the parked database is only used by a restore that got this far.
                            if (includeLibrary) PendingDatabaseRestore.markReady(context)
                            // Relaunch in a fresh process (so the restored database and settings are
                            // loaded) instead of only exiting, which left the app closed.
                            AppRestarter.restart(context)
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (e: Exception) {
                        // A restore reported as failed must not replace the library on the next start.
                        runCatching { PendingDatabaseRestore.discard(context) }
                        reportException(e)
                        withContext(Dispatchers.Main) {
                            AppToast.show(context, e.message ?: context.getString(R.string.restore_failed), Toast.LENGTH_LONG)
                        }
                    } finally {
                        _backupRestoreProgress.value = null
                    }
                }
            }
        }

        /**
         * Applies the preferences stored in a backup entry.
         *
         * A backup only holds the preferences that had been saved on the device it came from; a
         * setting still at its default is simply absent. For every key matched by [replacesKey]
         * the backup is therefore authoritative: a value on this device that the backup does not
         * hold is removed, so that setting returns to its default exactly as it was when the
         * backup was made, instead of keeping whatever this device had chosen.
         *
         * Device-bound keys and the update state ([BackupArchiveRepository.isPortablePreferenceKey])
         * are skipped even when the entry holds them, as older backups and ArchiveTune backups do:
         * they describe the installation the backup came from, not this one.
         *
         * Returns the "Enable scheduled backup" value the entry records
         * ([ScheduledBackupRepository.BACKUP_ENABLED_ENTRY_NAME]), or null when it records none.
         * It is device-bound, so it is only reported here and never applied.
         */
        private suspend fun restoreSettingsFromXml(
            context: Context,
            inputStream: java.io.InputStream,
            excludedKeyNames: Set<String> = emptySet(),
            replacesKey: (String) -> Boolean = { false },
        ): Boolean? {
            val content = inputStream.readBytes().toString(Charsets.UTF_8)
            if (content.isBlank()) return null

            val parser = android.util.Xml.newPullParser()
            parser.setInput(StringReader(content))

            var eventType = parser.eventType
            var scheduledBackupEnabled: Boolean? = null
            val booleans = LinkedHashMap<String, Boolean>()
            val ints = LinkedHashMap<String, Int>()
            val longs = LinkedHashMap<String, Long>()
            val floats = LinkedHashMap<String, Float>()
            val strings = LinkedHashMap<String, String>()
            val stringSets = LinkedHashMap<String, Set<String>>()

            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    val name = parser.name
                    val keyName = parser.getAttributeValue(null, "name")

                    // Recorded under a MaxTune-only name (see BACKUP_ENABLED_ENTRY_NAME); the real key
                    // in an older backup is device-bound and ignored like the rest.
                    if (name == "boolean" && keyName == ScheduledBackupRepository.BACKUP_ENABLED_ENTRY_NAME) {
                        scheduledBackupEnabled = parser.getAttributeValue(null, "value")?.toBoolean()
                    }

                    if (
                        keyName != null &&
                        keyName !in excludedKeyNames &&
                        BackupArchiveRepository.isPortablePreferenceKey(keyName)
                    ) {
                        when (name) {
                            "boolean" -> {
                                val value = parser.getAttributeValue(null, "value")?.toBoolean()
                                if (value != null) {
                                    booleans[keyName] = value
                                }
                            }

                            "int" -> {
                                val value = parser.getAttributeValue(null, "value")?.toIntOrNull()
                                if (value != null) {
                                    ints[keyName] = value
                                }
                            }

                            "long" -> {
                                val value = parser.getAttributeValue(null, "value")?.toLongOrNull()
                                if (value != null) {
                                    longs[keyName] = value
                                }
                            }

                            "float" -> {
                                val value = parser.getAttributeValue(null, "value")?.toFloatOrNull()
                                if (value != null) {
                                    floats[keyName] = value
                                }
                            }

                            "string" -> {
                                val value = parser.getAttributeValue(null, "value")
                                if (value != null) {
                                    strings[keyName] = value
                                }
                            }

                            "string-set" -> {
                                val values = LinkedHashSet<String>()
                                while (true) {
                                    val next = parser.next()
                                    if (next == XmlPullParser.START_TAG && parser.name == "item") {
                                        values.add(parser.nextText())
                                        continue
                                    }
                                    if (next == XmlPullParser.END_TAG && parser.name == "string-set") {
                                        break
                                    }
                                    if (next == XmlPullParser.END_DOCUMENT) {
                                        break
                                    }
                                }
                                stringSets[keyName] = values
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            val restoredKeyNames =
                booleans.keys + ints.keys + longs.keys + floats.keys + strings.keys + stringSets.keys

            context.dataStore.edit { prefs ->
                prefs
                    .asMap()
                    .entries
                    .filter { (key, value) ->
                        key.name !in restoredKeyNames &&
                            key.name !in excludedKeyNames &&
                            value.isBackedUpPreferenceValue() &&
                            replacesKey(key.name)
                    }.forEach { (key, _) -> prefs -= key }
                booleans.forEach { (k, v) -> prefs[booleanPreferencesKey(k)] = v }
                ints.forEach { (k, v) -> prefs[intPreferencesKey(k)] = v }
                longs.forEach { (k, v) -> prefs[longPreferencesKey(k)] = v }
                floats.forEach { (k, v) -> prefs[floatPreferencesKey(k)] = v }
                strings.forEach { (k, v) -> prefs[stringPreferencesKey(k)] = v }
                stringSets.forEach { (k, v) -> prefs[stringSetPreferencesKey(k)] = v }
            }
            return scheduledBackupEnabled
        }

        private fun normalizeCsvHeaderCell(value: String): String =
            value
                .trim()
                .trimStart('\uFEFF')
                .lowercase()
                .replace(" ", "")
                .replace("_", "")
                .replace("-", "")

        suspend fun importPlaylistFromCsv(
            context: Context,
            uri: Uri,
        ): ArrayList<Song> {
            val songs =
                withContext(Dispatchers.IO) {
                    val out = arrayListOf<Song>()

                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val reader = PushbackReader(InputStreamReader(stream, Charsets.UTF_8), 1)
                            val iterator = readCsvRecords(reader).iterator()
                            if (!iterator.hasNext()) return@use

                            val firstRecord = iterator.next()
                            val normalizedHeader = firstRecord.map(::normalizeCsvHeaderCell)

                            val titleIndex =
                                normalizedHeader.indexOfFirst { it == "title" || it == "tracktitle" || it == "songtitle" }
                            val artistIndex =
                                normalizedHeader.indexOfFirst { it == "artist" || it == "artists" || it == "artistname" }

                            val hasHeader = titleIndex >= 0 && artistIndex >= 0
                            val resolvedTitleIndex = if (hasHeader) titleIndex else 0
                            val resolvedArtistIndex = if (hasHeader) artistIndex else 1

                            fun addFromRecord(record: List<String>) {
                                val titleRaw = record.getOrNull(resolvedTitleIndex).orEmpty()
                                val artistRaw = record.getOrNull(resolvedArtistIndex).orEmpty()

                                val title = titleRaw.trim().trimStart('\uFEFF')
                                if (title.isBlank()) return

                                val artistStr = artistRaw.trim()
                                val artists =
                                    artistStr
                                        .split(';', '|')
                                        .map { it.trim() }
                                        .filter { it.isNotEmpty() }
                                        .map { ArtistEntity(id = "", name = it) }

                                out.add(
                                    Song(
                                        song = SongEntity(id = "", title = title),
                                        artists = if (artists.isEmpty()) listOf(ArtistEntity("", "")) else artists,
                                    ),
                                )
                            }

                            if (!hasHeader) {
                                addFromRecord(firstRecord)
                            }
                            while (iterator.hasNext()) {
                                addFromRecord(iterator.next())
                            }
                        }
                    }.onFailure {
                        reportException(it)
                    }

                    out
                }

            if (songs.isEmpty()) {
                Toast
                    .makeText(
                        context,
                        "No songs found. Invalid file, or perhaps no song matches were found.",
                        Toast.LENGTH_SHORT,
                    ).show()
            }

            return songs
        }

        suspend fun loadM3UOnline(
            context: Context,
            uri: Uri,
        ): ArrayList<Song> {
            val songs =
                withContext(Dispatchers.IO) {
                    val out = ArrayList<Song>()

                    runCatching {
                        context.applicationContext.contentResolver.openInputStream(uri)?.use { stream ->
                            val lines = stream.bufferedReader().readLines()
                            if (lines.firstOrNull()?.startsWith("#EXTM3U") == true) {
                                lines.forEach { rawLine ->
                                    if (rawLine.startsWith("#EXTINF:")) {
                                        val artists =
                                            rawLine
                                                .substringAfter("#EXTINF:")
                                                .substringAfter(',')
                                                .substringBefore(" - ")
                                                .split(';')
                                        val title =
                                            rawLine
                                                .substringAfter("#EXTINF:")
                                                .substringAfter(',')
                                                .substringAfter(" - ")

                                        out.add(
                                            Song(
                                                song = SongEntity(id = "", title = title),
                                                artists = artists.map { ArtistEntity("", it) },
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }.onFailure {
                        reportException(it)
                    }

                    out
                }

            if (songs.isEmpty()) {
                Toast
                    .makeText(
                        context,
                        "No songs found. Invalid file, or perhaps no song matches were found.",
                        Toast.LENGTH_SHORT,
                    ).show()
            }

            return songs
        }

        suspend fun validateBackup(
            context: Context,
            uri: Uri,
        ): BackupValidationResult =
            withContext(Dispatchers.IO) {
                try {
                    val stream =
                        context.applicationContext.contentResolver.openInputStream(uri)
                    if (stream == null) {
                        return@withContext BackupValidationResult(
                            isValid = false,
                            availableCategories = emptySet(),
                            errorMessage = context.getString(R.string.restore_file_not_found),
                        )
                    }
                    stream.use { inputStream ->
                        val zipStream = inputStream.zipInputStream()
                        val entryNames = mutableSetOf<String>()
                        zipStream.use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                entryNames.add(entry.name)
                                entry = zip.nextEntry
                            }
                        }
                        if (entryNames.isEmpty()) {
                            return@withContext BackupValidationResult(
                                isValid = false,
                                availableCategories = emptySet(),
                                errorMessage = context.getString(R.string.restore_invalid_file),
                            )
                        }
                        val categories = mutableSetOf<BackupCategory>()
                        val hasSettings = SETTINGS_XML_FILENAME in entryNames || SETTINGS_FILENAME in entryNames
                        val hasDb = entryNames.any { it.startsWith(InternalDatabase.DB_NAME) }
                        if (hasSettings) {
                            categories.add(BackupCategory.SETTINGS)
                            categories.add(BackupCategory.ACCOUNT)
                        }
                        if (hasDb) {
                            categories.add(BackupCategory.LIBRARY)
                            categories.add(BackupCategory.DOWNLOADS)
                        }
                        if (HOME_XML_FILENAME in entryNames) {
                            categories.add(BackupCategory.HOME)
                        }
                        if (categories.isEmpty()) {
                            return@withContext BackupValidationResult(
                                isValid = false,
                                availableCategories = emptySet(),
                                errorMessage = context.getString(R.string.restore_missing_content),
                            )
                        }
                        BackupValidationResult(
                            isValid = true,
                            availableCategories = categories,
                            errorMessage = null,
                        )
                    }
                } catch (e: Exception) {
                    reportException(e)
                    BackupValidationResult(
                        isValid = false,
                        availableCategories = emptySet(),
                        errorMessage = context.getString(R.string.restore_corrupted),
                    )
                }
            }

        companion object {
            const val SETTINGS_FILENAME = "settings.preferences_pb"
            const val SETTINGS_XML_FILENAME = BackupArchiveRepository.SETTINGS_XML_FILENAME
            const val HOME_XML_FILENAME = BackupArchiveRepository.HOME_XML_FILENAME

            val ACCOUNT_PREF_KEYS: Set<String> = BackupArchiveRepository.ACCOUNT_PREFERENCE_KEYS

            /**
             * Whether the settings entry of a backup decides the value of [key], so that a value
             * missing from it means "default". Keys a backup never carries in that entry keep this
             * device's value: account data (kept unless the backup restores it), Home items (in
             * their own entry), device-bound folders and schedules, and the pending re-download flag.
             */
            private fun isRestoredBySettingsEntry(key: String): Boolean =
                key !in ACCOUNT_PREF_KEYS &&
                    key !in BackupArchiveRepository.HOME_PREFERENCE_KEYS &&
                    key != RedownloadOnRestoreKey.name &&
                    BackupArchiveRepository.isPortablePreferenceKey(key)

            /** The value types a backup writes; keys of any other type are never in a backup. */
            private fun Any.isBackedUpPreferenceValue(): Boolean =
                this is Boolean || this is Int || this is Long || this is Float || this is String || this is Set<*>
        }
    }
