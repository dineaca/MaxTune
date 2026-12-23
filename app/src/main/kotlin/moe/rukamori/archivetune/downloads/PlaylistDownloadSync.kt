/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.media3.common.util.NotificationUtil
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.Lazy
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.SyncDownloadedPlaylistsKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.PlaylistSongMap
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.utils.completed
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.utils.SyncUtils
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.ensureYouTubeAuthStateLoaded
import moe.rukamori.archivetune.utils.isLocalMediaId
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val CHECK_INTERVAL_HOURS = 12L

/** Songs one check adds per playlist; the rest of a playlist that was replaced as a whole follows in later checks. */
private const val MAX_NEW_SONGS_PER_CHECK = 50

/** A playlist whose download was just requested has no entries in the download index yet. */
private const val TRACKING_GRACE_MS = 10L * 60L * 1000L

/** A download that was just added reaches the download map a moment later. */
private const val HAND_OVER_MS = 5_000L

/** WorkManager stops a job that is not in the foreground after ten minutes. */
private val BACKGROUND_WAIT_MS = TimeUnit.MINUTES.toMillis(8)
private val FOREGROUND_WAIT_MS = TimeUnit.HOURS.toMillis(2)

private val ACTIVE_STATES = setOf(Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING)

/**
 * Downloads songs that were added to a playlist after it was downloaded. Nothing is ever deleted:
 * songs removed from a playlist stay downloaded, and songs the user deleted do not come back.
 */
@Singleton
class PlaylistDownloadSync
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val downloadUtil: DownloadUtil,
        private val syncUtils: SyncUtils,
        // Injected only to exist before the downloads start; it reports finished runs on its own.
        @Suppress("unused") private val downloadReport: DownloadReportNotifier,
    ) {
        private val mutex = Mutex()

        private class CurrentSongs(
            val songs: List<MediaMetadata>,
            /** False when the list may be missing songs, e.g. because YouTube Music could not be reached. */
            val isComplete: Boolean,
        )

        /** Requests the missing downloads. Returns true when downloads are waiting or running afterwards. */
        suspend fun sync(): Boolean =
            mutex.withLock {
                context.ensureYouTubeAuthStateLoaded()
                val states = downloadStates()
                if (!DownloadedPlaylists.hasAdoptedExisting(context)) {
                    adoptDownloadedPlaylists(states)
                    DownloadedPlaylists.setAdoptedExisting(context)
                }
                var requestedCount = 0
                for (playlist in DownloadedPlaylists.all(context)) {
                    try {
                        requestedCount += syncPlaylist(playlist, states)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (error: Exception) {
                        Timber.w(error, "Downloaded playlist %s could not be checked", playlist.key)
                    }
                }
                DownloadedPlaylists.setLastCheckAt(context, System.currentTimeMillis())
                requestedCount > 0 || states.values.any { it in ACTIVE_STATES }
            }

        /** Waits until no download is waiting or running any more, or [timeoutMs] is over. */
        suspend fun awaitDownloads(timeoutMs: Long) {
            withContext(Dispatchers.Main) {
                // Downloads left over from an earlier run continue as well.
                downloadUtil.downloadManager.resumeDownloads()
            }
            withTimeoutOrNull(timeoutMs) {
                delay(HAND_OVER_MS)
                downloadUtil.downloads.first { downloads -> downloads.values.none { it.state in ACTIVE_STATES } }
            }
        }

        private suspend fun syncPlaylist(
            playlist: DownloadedPlaylist,
            states: MutableMap<String, Int>,
        ): Int {
            val isNew = System.currentTimeMillis() - playlist.trackedAtMs < TRACKING_GRACE_MS
            if (!isNew && playlist.knownSongIds.none { id -> states[id].isDownloadedOrActive() }) {
                // Its downloads were removed one by one or with "Clear all downloads".
                DownloadedPlaylists.untrack(context, playlist.browseId, playlist.playlistId)
                return 0
            }

            val current = currentSongs(playlist) ?: return 0
            val known = playlist.knownSongIds.toHashSet()
            val newSongs =
                current.songs
                    .filter { song -> song.id !in known && !song.id.isLocalMediaId() }
                    .take(MAX_NEW_SONGS_PER_CHECK)
            val missingSongs = newSongs.filterNot { song -> states[song.id].isDownloadedOrActive() }

            if (missingSongs.isNotEmpty()) {
                database.withTransaction {
                    missingSongs.forEach { song ->
                        // The download list and the artist in the notification are read from the library.
                        if (getSongByIdBlocking(song.id) == null) insert(song)
                    }
                }
                requestDownloads(missingSongs)
                missingSongs.forEach { song -> states[song.id] = Download.STATE_QUEUED }
            }

            val currentIds = current.songs.mapTo(HashSet()) { it.id }
            // A song that left the playlist is forgotten, so it is downloaded if it is added again.
            val stillKnown =
                if (current.isComplete) playlist.knownSongIds.filter { it in currentIds } else playlist.knownSongIds
            DownloadedPlaylists.updateKnownSongs(context, playlist.key, stillKnown + newSongs.map { it.id })
            return missingSongs.size
        }

        private suspend fun currentSongs(playlist: DownloadedPlaylist): CurrentSongs? {
            val browseId = playlist.browseId
            val entity =
                playlist.playlistId?.let { id -> database.playlist(id).first() }
                    ?: browseId?.let { id -> database.playlistByBrowseId(id).first() }

            if (browseId == null) {
                if (entity == null) {
                    DownloadedPlaylists.untrack(context, null, playlist.playlistId)
                    return null
                }
                return CurrentSongs(librarySongs(entity.id), isComplete = true)
            }

            val page =
                YouTube
                    .playlist(browseId)
                    .completed()
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        Timber.w(error, "Playlist %s could not be loaded", browseId)
                    }.getOrNull()
            val remoteSongs = page?.songs.orEmpty().map { it.toMediaMetadata() }
            if (entity == null) {
                if (remoteSongs.isEmpty()) return null
                return CurrentSongs(remoteSongs.distinctBy { it.id }, isComplete = page?.isComplete == true)
            }

            val known = playlist.knownSongIds.toHashSet()
            if (!entity.playlist.isLocal && remoteSongs.any { it.id !in known }) {
                // Shows the new songs in the playlist of the library too. Does nothing while
                // synchronisation with YouTube Music is turned off.
                syncUtils.syncPlaylistNow(browseId = browseId, playlistId = entity.id)
            }
            return CurrentSongs(
                songs = (remoteSongs + librarySongs(entity.id)).distinctBy { it.id },
                isComplete = page?.isComplete == true && remoteSongs.isNotEmpty(),
            )
        }

        private suspend fun librarySongs(playlistId: String): List<MediaMetadata> =
            database
                .playlistSongs(playlistId)
                .first()
                .filterNot { it.song.song.isLocal }
                .map { it.song.toMediaMetadata() }

        /** Playlists downloaded by an earlier version of the app: every song of them is downloaded. */
        private suspend fun adoptDownloadedPlaylists(states: Map<String, Int>) {
            val trackedKeys = DownloadedPlaylists.all(context).mapTo(HashSet()) { it.key }
            val songIdsByPlaylist =
                database
                    .allPlaylistSongMapsForDownloads()
                    .first()
                    .groupBy(PlaylistSongMap::playlistId, PlaylistSongMap::songId)
            for (playlist in database.allPlaylistsForDownloads().first()) {
                val browseId = playlist.playlist.browseId
                if (DownloadedPlaylists.keyOf(browseId, playlist.id) in trackedKeys) continue
                val songIds = songIdsByPlaylist[playlist.id].orEmpty().filterNot { it.isLocalMediaId() }
                if (songIds.size < 2 || songIds.any { states[it] != Download.STATE_COMPLETED }) continue
                DownloadedPlaylists.track(context, browseId, playlist.id, songIds)
            }
        }

        /** Read from the index: right after the process started the download map is still empty. */
        private suspend fun downloadStates(): MutableMap<String, Int> =
            withContext(Dispatchers.IO) {
                val states = HashMap<String, Int>()
                downloadUtil.downloadManager.downloadIndex.getDownloads().use { cursor ->
                    while (cursor.moveToNext()) {
                        states[cursor.download.request.id] = cursor.download.state
                    }
                }
                states
            }

        private suspend fun requestDownloads(songs: List<MediaMetadata>) {
            withContext(Dispatchers.Main) {
                // The download service must not be started from the background, where it could not
                // enter the foreground. The worker keeps the process alive for the downloads instead.
                val useService = isAppInForeground()
                songs.forEach { song ->
                    AutoDownloadTriggers.mark(song.id, AutoDownloadTrigger.PLAYLIST_SYNC, downloadUtil.downloads.value)
                    val request =
                        DownloadRequest
                            .Builder(song.id, song.id.toUri())
                            .setCustomCacheKey(song.id)
                            .setData(song.title.toByteArray())
                            .build()
                    if (useService) {
                        try {
                            DownloadService.sendAddDownload(context, ExoDownloadService::class.java, request, false)
                            return@forEach
                        } catch (error: IllegalStateException) {
                            Timber.w(error, "Download service could not be started")
                        }
                    }
                    downloadUtil.downloadManager.addDownload(request)
                }
            }
        }

        private fun Int?.isDownloadedOrActive(): Boolean = this == Download.STATE_COMPLETED || this in ACTIVE_STATES
    }

private fun isAppInForeground(): Boolean {
    val processInfo = ActivityManager.RunningAppProcessInfo()
    ActivityManager.getMyMemoryState(processInfo)
    return processInfo.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}

/** Decides when the downloaded playlists are checked, following the setting and changes in the library. */
@Singleton
class PlaylistDownloadSyncScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: Lazy<MusicDatabase>,
    ) {
        /** Runs for as long as the app does. */
        @OptIn(FlowPreview::class)
        suspend fun watch() {
            context.dataStore.data
                .map { preferences -> preferences[SyncDownloadedPlaylistsKey] == true }
                .distinctUntilChanged()
                .collectLatest { enabled ->
                    if (!enabled) {
                        PlaylistDownloadSyncWorker.cancel(context)
                        DownloadedPlaylists.resetChecks(context)
                        return@collectLatest
                    }
                    PlaylistDownloadSyncWorker.schedule(context)
                    val sinceLastCheck = System.currentTimeMillis() - DownloadedPlaylists.lastCheckAt(context)
                    if (sinceLastCheck >= TimeUnit.HOURS.toMillis(CHECK_INTERVAL_HOURS)) {
                        PlaylistDownloadSyncWorker.runNow(context)
                    }
                    database
                        .get()
                        .allPlaylistSongMapsForDownloads()
                        .debounce(LIBRARY_CHANGE_DEBOUNCE_MS)
                        .collect { maps ->
                            if (hasNewSongs(maps)) PlaylistDownloadSyncWorker.runNow(context)
                        }
                }
        }

        private fun hasNewSongs(maps: List<PlaylistSongMap>): Boolean {
            val playlists = DownloadedPlaylists.all(context).filter { it.playlistId != null }
            if (playlists.isEmpty()) return false
            val knownByPlaylist = playlists.associate { it.playlistId to it.knownSongIds.toHashSet() }
            return maps.any { map ->
                val known = knownByPlaylist[map.playlistId]
                known != null && map.songId !in known && !map.songId.isLocalMediaId()
            }
        }

        private companion object {
            const val LIBRARY_CHANGE_DEBOUNCE_MS = 10_000L
        }
    }

/** Checks the downloaded playlists for new songs, on unmetered networks only. */
class PlaylistDownloadSyncWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        if (applicationContext.dataStore.data.first()[SyncDownloadedPlaylistsKey] != true) return Result.success()
        return try {
            // Created on the main thread like in the download service.
            val sync =
                withContext(Dispatchers.Main) {
                    EntryPointAccessors
                        .fromApplication(applicationContext, PlaylistDownloadSyncWorkerEntryPoint::class.java)
                        .playlistDownloadSync()
                }
            val hasDownloads = sync.sync()
            // While the app is open the download service runs the downloads and shows their progress.
            if (hasDownloads && !isAppInForeground()) {
                sync.awaitDownloads(if (enterForeground()) FOREGROUND_WAIT_MS else BACKGROUND_WAIT_MS)
            }
            Result.success()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Timber.w(error, "Downloaded playlists could not be checked")
            Result.failure()
        }
    }

    /** Not always allowed from the background (Android 12+); the downloads then run as a regular job. */
    private suspend fun enterForeground(): Boolean =
        try {
            setForeground(getForegroundInfo())
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Timber.d(error, "Playlist downloads run without a foreground notification")
            false
        }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        NotificationUtil.createNotificationChannel(
            applicationContext,
            ExoDownloadService.CHANNEL_ID,
            R.string.downloading,
            0,
            NotificationManager.IMPORTANCE_LOW,
        )
        val notification =
            NotificationCompat
                .Builder(applicationContext, ExoDownloadService.CHANNEL_ID)
                .setSmallIcon(R.drawable.download)
                .setContentTitle(applicationContext.getString(R.string.sync_downloaded_playlists))
                .setContentText(applicationContext.getString(R.string.downloading))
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

    companion object {
        private const val PERIODIC_WORK_NAME = "downloaded_playlists_sync"
        private const val IMMEDIATE_WORK_NAME = "downloaded_playlists_sync_now"
        private const val NOTIFICATION_ID = 2110

        fun schedule(context: Context) {
            WorkManager
                .getInstance(context)
                .enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<PlaylistDownloadSyncWorker>(CHECK_INTERVAL_HOURS, TimeUnit.HOURS)
                        .setConstraints(constraints(requireBattery = true))
                        .setInitialDelay(CHECK_INTERVAL_HOURS, TimeUnit.HOURS)
                        .build(),
                )
        }

        fun runNow(context: Context) {
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(
                    IMMEDIATE_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<PlaylistDownloadSyncWorker>()
                        .setConstraints(constraints(requireBattery = false))
                        .build(),
                )
        }

        fun cancel(context: Context) {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
        }

        private fun constraints(requireBattery: Boolean): Constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true)
                .setRequiresBatteryNotLow(requireBattery)
                .build()
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PlaylistDownloadSyncWorkerEntryPoint {
    fun playlistDownloadSync(): PlaylistDownloadSync
}
