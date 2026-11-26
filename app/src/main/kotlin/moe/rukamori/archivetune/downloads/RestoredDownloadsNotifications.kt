/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.MainActivity
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.utils.reportException
import kotlin.coroutines.cancellation.CancellationException

/** The notification that offers to resume or skip the songs of a restored backup while they are paused. */
internal class RestoredDownloadsNotifications(
    private val context: Context,
) {
    private val notificationManager: NotificationManager? by lazy {
        context.getSystemService(NotificationManager::class.java)
    }

    fun showPaused(status: RestoredQueueStatus) {
        val manager = notificationManager ?: return
        if (!canPostNotifications()) return
        ensureChannel(manager)
        val pausedText =
            context.resources.getQuantityString(
                R.plurals.restored_downloads_notification_paused,
                status.remainingCount,
                status.remainingCount,
            )
        val notification =
            NotificationCompat
                .Builder(context, ExoDownloadService.CHANNEL_ID)
                .setSmallIcon(R.drawable.download)
                // The header reads "MaxTune • X of Y downloaded"; the text below it is the whole body.
                .setSubText(
                    context.getString(R.string.restored_downloads_summary, status.completedCount, status.totalCount),
                ).setContentText(pausedText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(pausedText))
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setAutoCancel(false)
                .setContentIntent(openManageDownloadsIntent(context))
                .addAction(
                    R.drawable.play,
                    context.getString(R.string.restored_downloads_resume_action),
                    resumePendingIntent(context),
                ).addAction(
                    R.drawable.block,
                    context.getString(R.string.restored_downloads_skip_action),
                    skipPendingIntent(context),
                ).build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            reportException(e)
        }
    }

    fun cancel() {
        notificationManager?.cancel(NOTIFICATION_ID)
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** The download service creates this channel too, but only once it has run in this install. */
    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(ExoDownloadService.CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                ExoDownloadService.CHANNEL_ID,
                context.getString(R.string.downloading),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    companion object {
        private const val NOTIFICATION_ID = 0x52444C // "RDL"
        private const val REQUEST_RESUME = 0x52444C
        private const val REQUEST_PAUSE = 0x52444D
        private const val REQUEST_SKIP = 0x52444E
        private const val REQUEST_OPEN = 0x52444F
        private const val MANAGE_DOWNLOADS_ROUTE = "auto_playlist/downloaded?tab=manage"

        /** Starts the download service in the foreground; allowed because the user tapped the notification. */
        fun resumePendingIntent(context: Context): PendingIntent =
            PendingIntent.getForegroundService(
                context,
                REQUEST_RESUME,
                RestoredDownloadsRepository.resumeIntent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        fun pausePendingIntent(context: Context): PendingIntent =
            actionPendingIntent(context, REQUEST_PAUSE, RestoredDownloadsActionReceiver.ACTION_PAUSE)

        fun skipPendingIntent(context: Context): PendingIntent =
            actionPendingIntent(context, REQUEST_SKIP, RestoredDownloadsActionReceiver.ACTION_SKIP)

        private fun actionPendingIntent(
            context: Context,
            requestCode: Int,
            action: String,
        ): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, RestoredDownloadsActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        fun openManageDownloadsIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                REQUEST_OPEN,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra("navigate_to", MANAGE_DOWNLOADS_ROUTE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}

/** Handles the pause and skip buttons of the restored-songs notifications. */
class RestoredDownloadsActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action
        if (action != ACTION_PAUSE && action != ACTION_SKIP) return
        if (action == ACTION_SKIP) {
            Toast
                .makeText(
                    context.applicationContext,
                    R.string.restored_downloads_skipped_toast,
                    Toast.LENGTH_LONG,
                ).show()
        }
        val repository =
            EntryPointAccessors
                .fromApplication(context.applicationContext, RestoredDownloadsEntryPoint::class.java)
                .restoredDownloads()
        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                if (action == ACTION_PAUSE) repository.pause() else repository.skip()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "moe.rukamori.archivetune.action.PAUSE_RESTORED_DOWNLOADS"
        const val ACTION_SKIP = "moe.rukamori.archivetune.action.SKIP_RESTORED_DOWNLOADS"

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RestoredDownloadsEntryPoint {
    fun restoredDownloads(): RestoredDownloadsRepository
}
