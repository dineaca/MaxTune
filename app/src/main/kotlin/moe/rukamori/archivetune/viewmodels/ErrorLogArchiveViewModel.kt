/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.errorlog.ClearStoredErrorLogsUseCase
import moe.rukamori.archivetune.errorlog.ErrorLogArchiveSettings
import moe.rukamori.archivetune.errorlog.ErrorLogFolderStatus
import moe.rukamori.archivetune.errorlog.ErrorType
import moe.rukamori.archivetune.errorlog.ExportErrorLogsNowUseCase
import moe.rukamori.archivetune.errorlog.ObserveErrorLogArchiveSettingsUseCase
import moe.rukamori.archivetune.errorlog.RefreshErrorLogArchiveUseCase
import moe.rukamori.archivetune.errorlog.SelectErrorLogDirectoryUseCase
import moe.rukamori.archivetune.errorlog.SetErrorLogAutoExportUseCase
import moe.rukamori.archivetune.errorlog.SetErrorLogTypesUseCase
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject

/** One-off feedback for actions that have no visible effect on the settings state. */
data class ErrorLogArchiveMessage(
    val messageResId: Int,
    val formatArgs: List<Any> = emptyList(),
)

@HiltViewModel
class ErrorLogArchiveViewModel
    @Inject
    constructor(
        observeErrorLogArchiveSettings: ObserveErrorLogArchiveSettingsUseCase,
        private val refreshErrorLogArchive: RefreshErrorLogArchiveUseCase,
        private val selectErrorLogDirectory: SelectErrorLogDirectoryUseCase,
        private val exportErrorLogsNow: ExportErrorLogsNowUseCase,
        private val setErrorLogAutoExport: SetErrorLogAutoExportUseCase,
        private val setErrorLogTypes: SetErrorLogTypesUseCase,
        private val clearStoredErrorLogs: ClearStoredErrorLogsUseCase,
    ) : ViewModel() {
        val settings: StateFlow<ErrorLogArchiveSettings> =
            observeErrorLogArchiveSettings().stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = ErrorLogArchiveSettings(),
            )

        private val messageChannel = Channel<ErrorLogArchiveMessage>(capacity = Channel.BUFFERED)
        val messages: Flow<ErrorLogArchiveMessage> = messageChannel.receiveAsFlow()

        /**
         * Counts the files in the archive folder again. The folder can change without this app
         * being told, so the count is re-read whenever the screen showing it comes back into view.
         */
        fun refreshArchivedFiles() {
            refreshErrorLogArchive()
        }

        fun selectDirectory(uri: Uri) {
            launchGuarded {
                selectErrorLogDirectory(uri)
                // Exporting right away proves the folder is writable before an error happens.
                exportNowInternal()
            }
        }

        fun setAutoExportEnabled(enabled: Boolean) {
            launchGuarded { setErrorLogAutoExport(enabled) }
        }

        fun setTypeEnabled(
            type: ErrorType,
            enabled: Boolean,
        ) {
            val current = settings.value.enabledTypes
            val updated = if (enabled) current + type else current - type
            if (updated == current) return
            launchGuarded { setErrorLogTypes(updated) }
        }

        fun exportNow() {
            launchGuarded { exportNowInternal() }
        }

        fun clearStoredErrors() {
            launchGuarded {
                clearStoredErrorLogs()
                messageChannel.send(ErrorLogArchiveMessage(R.string.error_log_cleared))
            }
        }

        private suspend fun exportNowInternal() {
            // The folder state is taken from the export run itself rather than from [settings]:
            // that snapshot can still be the initial value or predate a folder just chosen, and it
            // cannot tell a missing folder apart from one whose access was revoked. Both used to
            // fall through to "No errors to export" while errors were waiting in the database.
            val result = exportErrorLogsNow()
            val message =
                when {
                    result.folderStatus == ErrorLogFolderStatus.NOT_SELECTED ->
                        ErrorLogArchiveMessage(R.string.error_log_export_no_folder)

                    result.folderStatus == ErrorLogFolderStatus.PERMISSION_LOST ->
                        ErrorLogArchiveMessage(R.string.error_log_archive_permission_lost)

                    result.failedDays > 0 -> ErrorLogArchiveMessage(R.string.error_log_export_failed)
                    result.exportedDays == 0 -> ErrorLogArchiveMessage(R.string.error_log_export_nothing)
                    else ->
                        ErrorLogArchiveMessage(
                            R.string.error_log_export_succeeded,
                            listOf(result.exportedEntries, result.exportedDays),
                        )
                }
            messageChannel.send(message)
        }

        private fun launchGuarded(block: suspend () -> Unit) {
            viewModelScope.launch {
                try {
                    block()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (exception: Exception) {
                    reportException(exception)
                    messageChannel.trySend(ErrorLogArchiveMessage(R.string.error_log_export_failed))
                }
            }
        }
    }
