/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveErrorLogArchiveSettingsUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        operator fun invoke(): Flow<ErrorLogArchiveSettings> = repository.observeSettings()
    }

/** Re-reads the archive folder, which no observer covers, so settings can show its real contents. */
class RefreshErrorLogArchiveUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        operator fun invoke() = repository.refreshArchivedFiles()
    }

class SelectErrorLogDirectoryUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        suspend operator fun invoke(uri: Uri) = repository.selectDirectory(uri)
    }

/** Runs on launch: writes every completed day to the archive folder and clears it from the database. */
class ExportClosedDayErrorLogsUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        suspend operator fun invoke(): ErrorLogExportResult = repository.exportStoredLogs()
    }

/** Triggered from settings, so it also exports the day that is still being written to. */
class ExportErrorLogsNowUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        suspend operator fun invoke(): ErrorLogExportResult =
            repository.exportStoredLogs(
                includeToday = true,
                ignoreAutoExportPreference = true,
            )
    }

class SetErrorLogAutoExportUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        suspend operator fun invoke(enabled: Boolean) = repository.setAutoExportEnabled(enabled)
    }

class SetErrorLogTypesUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        suspend operator fun invoke(types: Set<ErrorType>) = repository.setEnabledTypes(types)
    }

class ClearStoredErrorLogsUseCase
    @Inject
    constructor(
        private val repository: ErrorLogArchiveRepository,
    ) {
        suspend operator fun invoke() = repository.clearStoredLogs()
    }
