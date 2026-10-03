/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.utils.reportException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class ScheduledBackupWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val dependencies =
            EntryPointAccessors.fromApplication(
                applicationContext,
                ScheduledBackupWorkerEntryPoint::class.java,
            )
        val repository = dependencies.repository()
        val settings = repository.getSettings() ?: return Result.success()
        if (!settings.enabled || settings.directoryUri == null) return Result.success()

        // The periodic run and the catch-up run started on app launch can fire close together;
        // one backup is enough.
        val lastSuccess = repository.getLastSuccessfulRunAt()
        if (lastSuccess != null && System.currentTimeMillis() - lastSuccess < DUPLICATE_RUN_WINDOW_MS) {
            return Result.success()
        }

        when (repository.directoryStatus(settings.directoryUri)) {
            ScheduledBackupDirectoryStatus.NO_PERMISSION,
            ScheduledBackupDirectoryStatus.MISSING,
            -> {
                // Retrying cannot help: the user has to choose the location again. Recorded so the
                // settings screen shows why no backup was made.
                repository.recordFailedRun(
                    System.currentTimeMillis(),
                    applicationContext.getString(R.string.scheduled_backup_location_unavailable),
                )
                return Result.failure()
            }

            ScheduledBackupDirectoryStatus.NOT_SET,
            ScheduledBackupDirectoryStatus.OK,
            -> Unit
        }

        // A backup can take a while on a large library; as a foreground job it is neither killed by
        // the OEM battery manager nor cut off by WorkManager's execution limit. Starting a
        // foreground service from the background is not always allowed (Android 12+), in which case
        // the backup still runs as a regular job.
        runCatching { setForeground(getForegroundInfo()) }
            .onFailure { failure -> if (failure is CancellationException) throw failure }

        // The next runs are scheduled by WorkManager itself (periodic work), so a failed run no
        // longer ends the schedule: it only skips this one.
        return try {
            // createBackup already serialises itself through BackupOperationCoordinator. Its Mutex is
            // not reentrant, so taking the lock here as well suspended the worker forever and left the
            // foreground notification on screen.
            val destination = createDestination(settings)
            dependencies.createBackupUseCase()(
                uri = destination,
                categories = BackupArchiveCategory.entries.toSet(),
            )
            repository.recordSuccessfulRun(System.currentTimeMillis())
            Result.success()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: Exception) {
            // SecurityException included: storage may be temporarily unmounted or the system still
            // bootstrapping, so it is retried like any other failure.
            reportException(exception)
            repository.recordFailedRun(
                System.currentTimeMillis(),
                exception.message?.takeIf(String::isNotBlank) ?: exception.javaClass.simpleName,
            )
            if (runAttemptCount < MAX_RUN_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    applicationContext.getString(R.string.scheduled_backup),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val notification =
            NotificationCompat
                .Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.backup)
                .setContentTitle(applicationContext.getString(R.string.scheduled_backup))
                .setContentText(applicationContext.getString(R.string.backup_in_progress))
                .setOngoing(true)
                .setSilent(true)
                .setProgress(0, 0, true)
                .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun createDestination(settings: ScheduledBackupSettings): Uri {
        val treeUri = requireNotNull(settings.directoryUri)
        val fileName =
            if (settings.overwriteExisting) {
                "${applicationContext.getString(R.string.app_name)}.backup"
            } else {
                val timestamp = LocalDateTime.now().format(FILE_TIMESTAMP_FORMATTER)
                "${applicationContext.getString(R.string.app_name)}_$timestamp.backup"
            }

        if (settings.overwriteExisting) {
            findChildDocument(treeUri, fileName)?.let { return it }
        }

        val parentDocumentUri =
            DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            )
        return DocumentsContract.createDocument(
            applicationContext.contentResolver,
            parentDocumentUri,
            BACKUP_MIME_TYPE,
            fileName,
        ) ?: throw IllegalStateException("Failed to create scheduled backup file")
    }

    private fun findChildDocument(
        treeUri: Uri,
        displayName: String,
    ): Uri? {
        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            )
        return applicationContext.contentResolver
            .query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameColumn) == displayName) {
                        return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idColumn))
                    }
                }
                null
            }
    }

    companion object {
        private const val BACKUP_MIME_TYPE = "application/octet-stream"
        private const val MAX_RUN_ATTEMPTS = 5
        private const val DUPLICATE_RUN_WINDOW_MS = 60L * 60L * 1000L
        private const val NOTIFICATION_CHANNEL_ID = "scheduled_backup"
        private const val NOTIFICATION_ID = 2109
        private val FILE_TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ScheduledBackupWorkerEntryPoint {
    fun repository(): ScheduledBackupRepository

    fun createBackupUseCase(): CreateBackupUseCase
}
