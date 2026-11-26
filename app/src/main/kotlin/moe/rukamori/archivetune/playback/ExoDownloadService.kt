/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.util.NotificationUtil
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Scheduler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.downloads.AutoDownloadTriggers
import moe.rukamori.archivetune.downloads.DownloadReportNotifier
import moe.rukamori.archivetune.downloads.RestoredDownloadsNotifications
import moe.rukamori.archivetune.downloads.RestoredDownloadsRepository
import moe.rukamori.archivetune.utils.reportException
import timber.log.Timber
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

@AndroidEntryPoint
class ExoDownloadService :
    DownloadService(
        NOTIFICATION_ID,
        1000L,
        CHANNEL_ID,
        R.string.downloading,
        0,
    ) {
    @Inject
    lateinit var downloadUtil: DownloadUtil

    @Inject
    lateinit var restoredDownloads: RestoredDownloadsRepository

    // Injected only to exist before any download runs; it reports finished runs on its own.
    @Inject
    lateinit var downloadReport: DownloadReportNotifier

    @Inject
    lateinit var database: MusicDatabase

    private val labelScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Main thread only, like the notification updates that read them.
    private val songLabels = HashMap<String, String>()
    private val loadingSongLabels = HashSet<String>()

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            REMOVE_ALL_PENDING_DOWNLOADS -> {
                // Restored songs go back to their queue first, so it is not refilled as they are removed.
                restoredDownloads.onRemoveAllPendingDownloads()
                downloadManager.currentDownloads.forEach { download ->
                    downloadManager.removeDownload(download.request.id)
                }
            }

            ACTION_RESUME_RESTORED_DOWNLOADS -> {
                restoredDownloads.applyResume(downloadManager)
            }
        }
        return try {
            super.onStartCommand(intent, flags, startId)
        } catch (e: IllegalStateException) {
            // Android 12+ refuses a foreground start while the app is in the background, and Android 15
            // once the daily dataSync allowance is used up. Downloads stay queued in the download index
            // and continue the next time the service is started; the app itself must not crash for it.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                Timber.w(e, "Download service could not enter the foreground")
                stopSelf()
                START_NOT_STICKY
            } else {
                throw e
            }
        }
    }

    override fun getDownloadManager() = downloadUtil.downloadManager

    override fun getScheduler(): Scheduler = PlatformScheduler(this, JOB_ID)

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int,
    ): Notification {
        val activeDownloads = downloads.filter { it.state != Download.STATE_REMOVING }
        val totalPercentage =
            activeDownloads
                .sumOf { download ->
                    if (download.getPercentDownloaded() != C.PERCENTAGE_UNSET.toFloat()) {
                        download.getPercentDownloaded().toDouble()
                    } else {
                        0.0
                    }
                }.toInt()
        val hasKnownProgress = activeDownloads.any { it.getPercentDownloaded() != C.PERCENTAGE_UNSET.toFloat() }
        val contentText =
            if (downloads.size == 1) {
                Util.fromUtf8Bytes(downloads[0].request.data)
            } else {
                resources.getQuantityString(R.plurals.n_song, downloads.size, downloads.size)
            }
        val builder =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.download)
                .setOngoing(true)
                .setShowWhen(false)
        // The song named in the notification: the one being downloaded, else the next one waiting.
        val currentDownload =
            activeDownloads.firstOrNull { it.state == Download.STATE_DOWNLOADING } ?: activeDownloads.firstOrNull()
        val restoredStatus = restoredDownloads.status.value
        val autoDownloadTrigger = currentDownload?.let { AutoDownloadTriggers.triggerOf(it.request.id) }
        if (restoredStatus != null && restoredDownloads.isDownloading()) {
            // MaxTune • X of Y downloaded / Downloading restored songs from backup[ — K songs failed] /
            // title - artist / progress
            val downloadingText =
                if (restoredStatus.failedCount > 0) {
                    resources.getQuantityString(
                        R.plurals.restored_downloads_notification_downloading_failed,
                        restoredStatus.failedCount,
                        restoredStatus.failedCount,
                    )
                } else {
                    getString(R.string.restored_downloads_notification_downloading)
                }
            builder
                .setSubText(
                    getString(
                        R.string.restored_downloads_summary,
                        restoredStatus.completedCount,
                        restoredStatus.totalCount,
                    ),
                ).setContentTitle(downloadingText)
                .setContentText(currentDownload?.let(::songLabel))
                .setProgress(
                    100 * activeDownloads.size,
                    totalPercentage,
                    !hasKnownProgress && activeDownloads.isNotEmpty(),
                ).addAction(
                    Notification.Action
                        .Builder(
                            Icon.createWithResource(this, R.drawable.pause),
                            getString(R.string.restored_downloads_pause_action),
                            RestoredDownloadsNotifications.pausePendingIntent(this),
                        ).build(),
                ).addAction(
                    Notification.Action
                        .Builder(
                            Icon.createWithResource(this, R.drawable.block),
                            getString(R.string.restored_downloads_skip_action),
                            RestoredDownloadsNotifications.skipPendingIntent(this),
                        ).build(),
                )
        } else if (currentDownload != null && autoDownloadTrigger != null) {
            // MaxTune • X of Y downloaded / name of the setting that started the download / title - artist / progress
            val progress = AutoDownloadTriggers.progress(downloadUtil.downloads.value)
            builder
                .setSubText(
                    getString(R.string.restored_downloads_summary, progress.completedCount, progress.totalCount),
                ).setContentTitle(getString(autoDownloadTrigger.settingName))
                .setContentText(songLabel(currentDownload))
                .setProgress(
                    100 * activeDownloads.size,
                    totalPercentage,
                    !hasKnownProgress && activeDownloads.isNotEmpty(),
                )
        } else {
            builder
                .setContentTitle(getString(R.string.downloading))
                .setContentText(contentText)
                .setProgress(
                    100 * activeDownloads.size,
                    totalPercentage,
                    !hasKnownProgress && activeDownloads.isNotEmpty(),
                )
        }
        return builder.build()
    }

    /**
     * "Title - Artist" of the song [download] is for. The artist is read from the library off the main
     * thread, so the first notification of a song shows its title only and the next update adds it.
     */
    private fun songLabel(download: Download): String {
        val songId = download.request.id
        songLabels[songId]?.let { return it }
        val title = Util.fromUtf8Bytes(download.request.data)
        if (loadingSongLabels.add(songId)) {
            labelScope.launch {
                val song =
                    try {
                        withContext(Dispatchers.IO) { database.song(songId).first() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                        null
                    }
                val songTitle = title.ifBlank { song?.song?.title.orEmpty() }
                val artists = song?.artists?.joinToString { it.name }.orEmpty()
                if (songLabels.size >= MAX_SONG_LABELS) songLabels.clear()
                songLabels[songId] = if (artists.isBlank()) songTitle else "$songTitle - $artists"
                loadingSongLabels -= songId
            }
        }
        return title
    }

    override fun onDestroy() {
        labelScope.cancel()
        super.onDestroy()
    }

    /**
     * This helper will outlive the lifespan of a single instance of [ExoDownloadService]
     */
    class TerminalStateNotificationHelper(
        private val context: Context,
        private val notificationHelper: DownloadNotificationHelper,
        private var nextNotificationId: Int,
    ) : DownloadManager.Listener {
        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?,
        ) {
            if (download.state == Download.STATE_FAILED) {
                val title = Util.fromUtf8Bytes(download.request.data)
                val message =
                    if (DownloadUtil.isUnavailableOnYouTube(finalException)) {
                        context.getString(R.string.download_failed_unavailable_on_youtube, title)
                    } else {
                        title
                    }
                val notification =
                    notificationHelper.buildDownloadFailedNotification(
                        context,
                        R.drawable.error,
                        null,
                        message,
                    )
                NotificationUtil.setNotification(context, nextNotificationId++, notification)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "download"
        const val NOTIFICATION_ID = 1
        const val JOB_ID = 1
        private const val MAX_SONG_LABELS = 200
        const val REMOVE_ALL_PENDING_DOWNLOADS = "REMOVE_ALL_PENDING_DOWNLOADS"
        const val ACTION_RESUME_RESTORED_DOWNLOADS = "moe.rukamori.archivetune.action.RESUME_RESTORED_DOWNLOADS"
    }
}
