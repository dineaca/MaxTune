/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.backup

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveScheduledBackupSettingsUseCase
    @Inject
    constructor(
        private val repository: ScheduledBackupRepository,
    ) {
        operator fun invoke(): Flow<ScheduledBackupSettings?> = repository.observeSettings()
    }

class ObserveScheduledBackupRunStatusUseCase
    @Inject
    constructor(
        private val repository: ScheduledBackupRepository,
    ) {
        operator fun invoke(): Flow<ScheduledBackupRunStatus> = repository.observeRunStatus()
    }

/** Checks whether the backup location can be written to. Performs I/O. */
class CheckScheduledBackupDirectoryUseCase
    @Inject
    constructor(
        private val repository: ScheduledBackupRepository,
    ) {
        operator fun invoke(uri: Uri?): ScheduledBackupDirectoryStatus = repository.directoryStatus(uri)
    }

class UpdateScheduledBackupUseCase
    @Inject
    constructor(
        private val repository: ScheduledBackupRepository,
        private val scheduler: ScheduledBackupScheduler,
    ) {
        suspend fun setEnabled(enabled: Boolean): ScheduledBackupSettings = repository.updateEnabled(enabled).also(scheduler::replace)

        suspend fun setFrequency(frequency: ScheduledBackupFrequency): ScheduledBackupSettings =
            repository.updateFrequency(frequency).also(scheduler::replace)

        suspend fun setCustomDate(epochDay: Long): ScheduledBackupSettings = repository.updateCustomDate(epochDay).also(scheduler::replace)

        suspend fun setDirectory(uri: Uri): ScheduledBackupSettings = repository.updateDirectory(uri).also(scheduler::replace)

        suspend fun setOverwrite(overwriteExisting: Boolean): ScheduledBackupSettings = repository.updateOverwrite(overwriteExisting)

        /**
         * Applies the "Enable scheduled backup" state of a restored backup. Performs I/O. The app
         * restarts after a restore, and [EnsureScheduledBackupUseCase] then schedules the result.
         */
        suspend fun applyRestoredEnabled(enabled: Boolean?): ScheduledBackupSettings = repository.applyRestoredEnabled(enabled)
    }

/**
 * Run on app start: restores the automatic backup schedule if WorkManager lost it, and starts a
 * backup right away when the last one is overdue.
 */
class EnsureScheduledBackupUseCase
    @Inject
    constructor(
        private val repository: ScheduledBackupRepository,
        private val scheduler: ScheduledBackupScheduler,
    ) {
        suspend operator fun invoke() {
            scheduler.ensureScheduled(
                settings = repository.getSettings(),
                lastSuccessfulRunAtMillis = repository.getLastSuccessfulRunAt(),
            )
        }
    }

class CreateBackupUseCase
    @Inject
    constructor(
        private val repository: BackupArchiveRepository,
    ) {
        suspend operator fun invoke(
            uri: Uri,
            categories: Set<BackupArchiveCategory>,
            onProgress: (BackupArchiveProgress) -> Unit = {},
        ) = repository.createBackup(uri, categories, onProgress)
    }
