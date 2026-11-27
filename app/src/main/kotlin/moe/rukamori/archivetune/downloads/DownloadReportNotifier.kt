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
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Posts a summary once a run of downloads is over: how many songs were downloaded out of how many
 * were requested, and how many could not be downloaded.
 *
 * A run starts with the first download that is queued while none is tracked, and grows with every
 * download queued before it ends. It ends when the download manager has nothing left to do for it:
 * each of its songs is downloaded or failed. A run the user paused part of is dropped without a
 * summary, since it did not finish; one still waiting for the network, or a restored backup that is
 * still being handed over a few songs at a time, keeps going.
 *
 * A run made only of songs an automation setting downloaded (see [AutoDownloadTriggers]) is reported
 * with the name of that setting and the song that joined it last, like its download notification.
 */
@Singleton
class DownloadReportNotifier
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val downloadUtil: DownloadUtil,
        private val restoredDownloads: RestoredDownloadsRepository,
        private val database: MusicDatabase,
    ) {
        private val notificationManager: NotificationManager? by lazy {
            context.getSystemService(NotificationManager::class.java)
        }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        // Main thread only, like every download manager callback.
        private val run = LinkedHashSet<String>()
        private val downloaded = HashSet<String>()
        private val failed = HashSet<String>()

        /** The title each song of the run was requested with. */
        private val titles = HashMap<String, String>()

        /** Reads the artist for the report of an automation run; cancelled when a new run starts. */
        private var automationReport: Job? = null

        private val listener =
            object : DownloadManager.Listener {
                override fun onInitialized(downloadManager: DownloadManager) {
                    downloadManager.currentDownloads.forEach(::track)
                }

                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?,
                ) {
                    track(download)
                }

                override fun onDownloadRemoved(
                    downloadManager: DownloadManager,
                    download: Download,
                ) {
                    // Removed by the user: it was neither downloaded nor failed.
                    val songId = download.request.id
                    run.remove(songId)
                    downloaded.remove(songId)
                    failed.remove(songId)
                    titles.remove(songId)
                    AutoDownloadTriggers.forget(songId)
                }

                override fun onIdle(downloadManager: DownloadManager) {
                    reportIfFinished(downloadManager)
                }
            }

        init {
            val register = {
                val manager = downloadUtil.downloadManager
                manager.addListener(listener)
                if (manager.isInitialized) manager.currentDownloads.forEach(::track)
            }
            // The download service creates this on the main thread, before handling its first command.
            if (Looper.myLooper() == Looper.getMainLooper()) register() else Handler(Looper.getMainLooper()).post(register)
        }

        private fun track(download: Download) {
            val songId = download.request.id
            when (download.state) {
                Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING -> {
                    // A new run replaces the summary of the previous one.
                    if (run.isEmpty()) {
                        automationReport?.cancel()
                        notificationManager?.cancel(NOTIFICATION_ID)
                    }
                    run += songId
                    downloaded -= songId
                    failed -= songId
                    titles[songId] = Util.fromUtf8Bytes(download.request.data)
                }

                Download.STATE_COMPLETED -> {
                    if (songId in run) {
                        downloaded += songId
                        failed -= songId
                    }
                }

                Download.STATE_FAILED -> {
                    if (songId in run) {
                        failed += songId
                        downloaded -= songId
                    }
                }
            }
        }

        private fun reportIfFinished(manager: DownloadManager) {
            if (run.isEmpty()) return
            // The restored queue hands over its next songs as earlier ones finish.
            if (restoredDownloads.isDownloading()) return
            val states = manager.currentDownloads.associate { download -> download.request.id to download.state }
            var paused = false
            for (songId in run) {
                when (states[songId]) {
                    // Waiting for the network or for the user to resume all downloads.
                    Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING -> return
                    Download.STATE_STOPPED -> paused = true
                }
            }
            val downloadedCount = downloaded.size
            val failedCount = failed.size
            // The song an automation run names: the one that joined it last.
            val lastSongId = run.lastOrNull()
            val lastSongTitle = lastSongId?.let { songId -> titles[songId] }.orEmpty()
            val trigger =
                if (run.all { songId -> AutoDownloadTriggers.triggerOf(songId) != null }) {
                    lastSongId?.let { songId -> AutoDownloadTriggers.triggerOf(songId) }
                } else {
                    null
                }
            run.clear()
            downloaded.clear()
            failed.clear()
            titles.clear()
            if (paused || downloadedCount + failedCount == 0) return
            if (lastSongId == null || trigger == null) {
                showReport(downloadedCount, failedCount)
                return
            }
            automationReport?.cancel()
            automationReport =
                scope.launch {
                    val songLabel = downloadSongLabel(database, lastSongId, lastSongTitle)
                    showAutomationReport(downloadedCount, failedCount, trigger, songLabel)
                }
        }

        private fun showReport(
            downloadedCount: Int,
            failedCount: Int,
        ) {
            val summary = summaryText(downloadedCount, failedCount)
            val builder =
                reportBuilder(failedCount)
                    .setContentTitle(context.getString(R.string.download_report_title))
                    .setContentText(summary)
            if (failedCount > 0) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n${failedText(failedCount)}"))
            }
            post(builder)
        }

        /** MaxTune • X of Y downloaded / name of the setting that started the downloads / title - artist */
        private fun showAutomationReport(
            downloadedCount: Int,
            failedCount: Int,
            trigger: AutoDownloadTrigger,
            songLabel: String,
        ) {
            val builder =
                reportBuilder(failedCount)
                    .setSubText(summaryText(downloadedCount, failedCount))
                    .setContentTitle(context.getString(trigger.settingName))
                    .setContentText(songLabel)
            if (failedCount > 0) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText("$songLabel\n${failedText(failedCount)}"))
            }
            post(builder)
        }

        private fun summaryText(
            downloadedCount: Int,
            failedCount: Int,
        ): String =
            context.getString(
                R.string.restored_downloads_summary,
                downloadedCount,
                downloadedCount + failedCount,
            )

        private fun failedText(failedCount: Int): String =
            context.resources.getQuantityString(R.plurals.download_report_failed, failedCount, failedCount)

        private fun reportBuilder(failedCount: Int): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, ExoDownloadService.CHANNEL_ID)
                .setSmallIcon(if (failedCount > 0) R.drawable.error else R.drawable.done)
                .setContentIntent(RestoredDownloadsNotifications.openManageDownloadsIntent(context))
                .setAutoCancel(true)

        private fun post(builder: NotificationCompat.Builder) {
            val manager = notificationManager ?: return
            if (!canPostNotifications()) return
            ensureChannel(manager)
            try {
                manager.notify(NOTIFICATION_ID, builder.build())
            } catch (e: SecurityException) {
                reportException(e)
            }
        }

        private fun canPostNotifications(): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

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

        private companion object {
            const val NOTIFICATION_ID = 0x44524550 // "DREP"
        }
    }
