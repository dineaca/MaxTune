/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeKey
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeMode
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeModeKey
import moe.rukamori.archivetune.constants.RedownloadOnRestoreKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.PlayCountEntity
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume

/** What the user chose for the songs of a restored backup. */
enum class RestoredQueueMode {
    /** Nothing is downloading; a notification offers to resume on every app start. */
    PAUSED,

    /** Downloading, a few songs at a time. */
    RESUMED,

    /** Nothing is downloading and no notification is shown; only Manage downloads can resume. */
    SKIPPED,
}

/** Progress of the songs of a restored backup that are not downloaded yet. */
data class RestoredQueueStatus(
    val mode: RestoredQueueMode,
    val totalCount: Int,
    val remainingCount: Int,
    val failedCount: Int,
) {
    val completedCount: Int get() = (totalCount - remainingCount).coerceAtLeast(0)
}

/**
 * The songs a restored backup asks to download again.
 *
 * The list is kept here, not in the download manager. The download manager only ever receives a
 * few of these songs at a time: every download it holds is copied into each of its update
 * messages, into the download notification and into every download observer, so handing it
 * thousands of songs at once froze the app until Android closed it.
 *
 * Nothing starts on its own. After a restore, and on every app start while songs are left, a
 * notification offers to resume or skip. Resuming downloads the songs; pausing stops them and
 * brings the notification back on the next start; skipping stops them and hides the notification
 * for good, leaving Manage downloads as the only place to resume.
 */
@Singleton
class RestoredDownloadsRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val downloadUtil: DownloadUtil,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        @OptIn(ExperimentalCoroutinesApi::class)
        private val diskDispatcher = Dispatchers.IO.limitedParallelism(1)
        private val preferences by lazy { context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) }
        private val stateFile by lazy { AtomicFile(File(context.filesDir, STATE_FILE_NAME)) }
        private val notifications by lazy { RestoredDownloadsNotifications(context) }
        private val lock = Any()
        private val appStartHandled = AtomicBoolean(false)
        private val persistScheduled = AtomicBoolean(false)

        // Guarded by [lock].
        private var mode: RestoredQueueMode? = null
        private val pending = LinkedHashMap<String, String>()
        private val handedOff = LinkedHashMap<String, String>()
        private val failed = LinkedHashMap<String, String>()
        private var totalCount = 0

        @Volatile private var loaded = false

        private val statusState = MutableStateFlow<RestoredQueueStatus?>(null)

        /** Current restored queue, or null when there is none or every song of it is downloaded. */
        val status: StateFlow<RestoredQueueStatus?> = statusState.asStateFlow()

        private val listener =
            object : DownloadManager.Listener {
                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?,
                ) {
                    when (download.state) {
                        Download.STATE_COMPLETED -> onSongDownloaded(downloadManager, download.request.id)
                        Download.STATE_FAILED -> onSongFailed(downloadManager, download, finalException)
                    }
                }

                override fun onDownloadRemoved(
                    downloadManager: DownloadManager,
                    download: Download,
                ) {
                    onSongRemoved(downloadManager, download.request.id)
                }
            }

        init {
            val leftRunning = takeDownloadsLeftRunning()
            runOnMain {
                val manager = downloadUtil.downloadManager
                leftRunning.forEach { songId -> manager.setStopReason(songId, PAUSED_STOP_REASON) }
                manager.addListener(listener)
            }
            scope.launch(diskDispatcher) { ensureLoaded() }
        }

        /**
         * Called once per process from the main screen: turns the songs of a just-restored backup
         * into the restored queue and shows the resume notification while songs are left, unless
         * the user skipped them.
         */
        suspend fun onAppStarted() {
            if (!appStartHandled.compareAndSet(false, true)) return
            try {
                withContext(Dispatchers.IO) {
                    ensureLoaded()
                    importPendingRestore()
                    migrateLegacyQueue()
                }
                val current = status.value
                if (current != null && current.mode == RestoredQueueMode.PAUSED) {
                    notifications.showPaused(current)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
            }
        }

        /**
         * Resumes the restored queue. Starts the download service in the foreground, so it must be
         * called while the app is visible; the notification uses its own foreground-service intent.
         */
        fun resume() {
            ContextCompat.startForegroundService(context, resumeIntent(context))
        }

        /** Pauses the restored queue; the notification offers to resume it again on the next app start. */
        suspend fun pause() = changeMode(RestoredQueueMode.PAUSED)

        /** Stops the restored queue without any notification; Manage downloads can still resume it. */
        suspend fun skip() = changeMode(RestoredQueueMode.SKIPPED)

        /** Called by the download service, on the main thread, for [resume] and the notification's resume action. */
        fun applyResume(manager: DownloadManager) {
            ensureLoaded()
            val resumedIds =
                synchronized(lock) {
                    if (remainingCountLocked() == 0) return@synchronized null
                    mode = RestoredQueueMode.RESUMED
                    // Failed songs are retried first.
                    if (failed.isNotEmpty()) {
                        val reordered = LinkedHashMap(failed)
                        reordered.putAll(pending)
                        pending.clear()
                        pending.putAll(reordered)
                        failed.clear()
                    }
                    handedOff.keys.toList()
                }
            notifications.cancel()
            if (resumedIds == null) {
                clearIfFinished()
                return
            }
            resumedIds.forEach { songId -> manager.setStopReason(songId, Download.STOP_REASON_NONE) }
            persist()
            whenInitialized(manager) { initialized ->
                reconcileHandedOff(initialized)
                refill(initialized)
            }
        }

        /**
         * Called by the download service, on the main thread, before it removes every pending download:
         * the restored songs go back to the queue, which is skipped rather than refilled.
         */
        fun onRemoveAllPendingDownloads() {
            ensureLoaded()
            synchronized(lock) {
                if (mode == null) return
                returnHandedOffToPendingLocked()
                mode = RestoredQueueMode.SKIPPED
            }
            notifications.cancel()
            persist()
        }

        /** The first download date of each restored song; see [RestoredDownloadDates]. */
        val restoredDownloadDates: Flow<Map<String, Long>>
            get() = RestoredDownloadDates.observe(context)

        /** Whether the download service notification should offer to pause and skip the restored queue. */
        fun isDownloading(): Boolean = status.value?.mode == RestoredQueueMode.RESUMED

        private suspend fun changeMode(newMode: RestoredQueueMode) {
            withContext(Dispatchers.IO) { ensureLoaded() }
            withContext(Dispatchers.Main) {
                val pausedIds =
                    synchronized(lock) {
                        if (mode == null || remainingCountLocked() == 0) return@synchronized null
                        mode = newMode
                        handedOff.keys.toList()
                    } ?: return@withContext
                val manager = downloadUtil.downloadManager
                pausedIds.forEach { songId -> manager.setStopReason(songId, PAUSED_STOP_REASON) }
                persist()
                val current = status.value
                if (newMode == RestoredQueueMode.PAUSED && current != null) {
                    notifications.showPaused(current)
                } else {
                    notifications.cancel()
                }
            }
        }

        /**
         * Hands the download manager the next songs while the queue is resumed, keeping at most
         * [DOWNLOAD_WINDOW] of them there, then forgets the queue if nothing of it is left.
         */
        private fun refill(manager: DownloadManager) {
            val known = downloadUtil.downloads.value
            val toAdd = ArrayList<Pair<String, String>>()
            var onlyFailedLeft = false
            synchronized(lock) {
                if (mode == RestoredQueueMode.RESUMED) {
                    val iterator = pending.entries.iterator()
                    while (handedOff.size < DOWNLOAD_WINDOW && iterator.hasNext()) {
                        val (songId, title) = iterator.next()
                        iterator.remove()
                        // Downloaded meanwhile, e.g. by the user: nothing left to do for it.
                        if (known[songId]?.state == Download.STATE_COMPLETED) continue
                        handedOff[songId] = title
                        toAdd += songId to title
                    }
                    if (handedOff.isEmpty() && pending.isEmpty() && failed.isNotEmpty()) {
                        // Only failed songs are left; they wait for the next resume.
                        mode = RestoredQueueMode.PAUSED
                        onlyFailedLeft = true
                    }
                }
            }
            toAdd.forEach { (songId, title) ->
                manager.addDownload(downloadRequest(songId, title), Download.STOP_REASON_NONE)
            }
            persist()
            if (onlyFailedLeft) status.value?.let(notifications::showPaused)
            clearIfFinished()
        }

        /** Songs recorded as handed off but no longer in the download manager are queued again. */
        private fun reconcileHandedOff(manager: DownloadManager) {
            val inManager = manager.currentDownloads.mapTo(HashSet()) { it.request.id }
            val known = downloadUtil.downloads.value
            synchronized(lock) {
                val missing = handedOff.entries.filter { (songId, _) -> songId !in inManager }
                if (missing.isEmpty()) return
                val requeued = LinkedHashMap<String, String>()
                missing.forEach { (songId, title) ->
                    handedOff.remove(songId)
                    when (known[songId]?.state) {
                        Download.STATE_COMPLETED -> Unit
                        Download.STATE_FAILED -> failed[songId] = title
                        else -> requeued[songId] = title
                    }
                }
                requeued.putAll(pending)
                pending.clear()
                pending.putAll(requeued)
            }
        }

        private fun onSongDownloaded(
            manager: DownloadManager,
            songId: String,
        ) {
            ensureLoaded()
            val changed =
                synchronized(lock) {
                    handedOff.remove(songId) != null ||
                        pending.remove(songId) != null ||
                        failed.remove(songId) != null
                }
            if (!changed) return
            persist()
            refill(manager)
        }

        private fun onSongFailed(
            manager: DownloadManager,
            download: Download,
            finalException: Exception?,
        ) {
            ensureLoaded()
            val songId = download.request.id
            synchronized(lock) {
                val title = handedOff.remove(songId) ?: return
                if (DownloadUtil.isUnavailableOnYouTube(finalException)) {
                    // Unavailable on YouTube: every resume would retry it and fail again, leaving the
                    // queue paused on it for good. It leaves the queue; its failed download stays in
                    // Manage downloads, where it can still be retried.
                    totalCount = (totalCount - 1).coerceAtLeast(0)
                } else {
                    failed[songId] = title
                }
            }
            persist()
            refill(manager)
        }

        private fun onSongRemoved(
            manager: DownloadManager,
            songId: String,
        ) {
            ensureLoaded()
            // A removed download is no longer one "Auto download frequently played" made, unless the
            // song only went back to the restored queue (e.g. remove all pending downloads).
            val stillQueued = synchronized(lock) { songId in pending || songId in failed }
            // Off the listener (main) thread: the first access reads the marks from disk. A song
            // downloaded again after its removal counts as newly added.
            if (!stillQueued) {
                scope.launch(diskDispatcher) {
                    FrequentlyPlayedDownloads.unmark(context, songId)
                    RestoredDownloadDates.remove(context, songId)
                }
            }
            synchronized(lock) {
                // Removed by the user: the song leaves the restored queue.
                if (handedOff.remove(songId) == null) return
                totalCount = (totalCount - 1).coerceAtLeast(0)
            }
            persist()
            refill(manager)
        }

        /**
         * A process that ended while the restored queue was downloading left its songs without a stop
         * reason, so the next start of the download service would continue them on its own. The queue
         * is marked paused here, before anything loads it, and the returned songs are paused in the
         * download manager before the service can resume it.
         */
        private fun takeDownloadsLeftRunning(): List<String> {
            if (preferences.getString(KEY_MODE, null) != RestoredQueueMode.RESUMED.name) return emptyList()
            val songIds =
                preferences
                    .getStringSet(KEY_HANDED_OFF, null)
                    .orEmpty()
                    .map { entry -> decodeEntryId(entry) }
                    .filter { songId -> songId.isNotEmpty() }
            preferences.edit().putString(KEY_MODE, RestoredQueueMode.PAUSED.name).apply()
            return songIds
        }

        private suspend fun importPendingRestore() {
            val storedSettings = context.dataStore.data.first()
            if (storedSettings[RedownloadOnRestoreKey] != true) return
            // Before the songs are downloaded again, so each keeps the date it was first added.
            try {
                restorePendingSongHistory()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The history is a bonus; the songs are still queued for download without it.
                reportException(e)
            }
            val restoredSongs = withoutSongsSkippedByAutoDownloadOnLike(loadPendingRestore(), storedSettings)
            synchronized(lock) {
                var added = 0
                restoredSongs.forEach { song ->
                    if (song.id !in pending && song.id !in handedOff && song.id !in failed) {
                        pending[song.id] = song.title
                        added++
                    }
                }
                totalCount += added
                // A new restore asks again, even if an earlier restored queue was skipped. Songs of
                // this backup that are still queued from an earlier restore count too: without them
                // the same backup restored again added nothing, and a skipped queue never asked again.
                if (restoredSongs.isNotEmpty() && mode != RestoredQueueMode.RESUMED) mode = RestoredQueueMode.PAUSED
            }
            persistNow()
            pendingManifestFile(context).delete()
            context.dataStore.edit { settings -> settings[RedownloadOnRestoreKey] = false }
        }

        /**
         * The previous version queued every restored song in the download manager at once. Those songs
         * move into the restored queue, and are removed from the download manager a few at a time so the
         * removal itself does not flood it.
         */
        private suspend fun migrateLegacyQueue() {
            val legacyIds = preferences.getStringSet(LEGACY_KEY_SONG_IDS, null) ?: return
            val manager = downloadUtil.downloadManager
            val legacyDownloads =
                withContext(Dispatchers.Main) {
                    awaitInitialized(manager)
                    manager.currentDownloads.filter { download ->
                        download.request.id in legacyIds && download.state != Download.STATE_REMOVING
                    }
                }
            synchronized(lock) {
                var added = 0
                legacyDownloads.forEach { download ->
                    val songId = download.request.id
                    if (songId !in pending && songId !in handedOff && songId !in failed) {
                        pending[songId] = download.request.data.toString(Charsets.UTF_8)
                        added++
                    }
                }
                totalCount += added
                if (added > 0 && mode == null) mode = RestoredQueueMode.PAUSED
            }
            persistNow()
            legacyDownloads.chunked(LEGACY_REMOVAL_BATCH_SIZE).forEach { batch ->
                withContext(Dispatchers.Main) {
                    batch.forEach { download -> manager.removeDownload(download.request.id) }
                }
                delay(LEGACY_REMOVAL_BATCH_DELAY_MS)
            }
            preferences.edit().remove(LEGACY_KEY_SONG_IDS).apply()
        }

        /**
         * Gives the songs of the restored backup back the date they were first added, their
         * listening time and their monthly play counts, which "Date added", "Play time" and
         * "Play count" show and sort by. What this device already has is merged, not replaced: the
         * earlier date and the larger value win, so restoring the library database as well changes
         * nothing, and plays made on this device since are kept.
         */
        private suspend fun restorePendingSongHistory() {
            val manifest = pendingManifestFile(context)
            if (!manifest.isFile) return
            val lines = manifest.readLines(Charsets.UTF_8)
            val histories = parseHistories(lines.asSequence()).distinctBy(SongHistory::id)
            if (histories.isEmpty()) return
            // Downloading the songs again gives them a new download date; Downloads shows this one.
            RestoredDownloadDates.keepEarliest(
                context,
                histories.mapNotNull { history -> history.downloadedAtMs?.let { date -> history.id to date } }.toMap(),
            )
            val libraryHistories = histories.filter(SongHistory::hasLibraryData)
            if (libraryHistories.isEmpty()) return
            val titles = parseManifest(lines.asSequence()).associate { song -> song.id to song.title }
            database.withTransaction {
                libraryHistories.chunked(SONG_QUERY_CHUNK_SIZE).forEach { chunk ->
                    val songIds = chunk.map(SongHistory::id)
                    val existingSongs = songEntitiesByIds(songIds).associateBy(SongEntity::id)
                    val existingCounts =
                        playCountsOfSongs(songIds).associate { playCount ->
                            Triple(playCount.song, playCount.year, playCount.month) to playCount.count
                        }
                    chunk.forEach { history ->
                        val existing = existingSongs[history.id]
                        if (existing == null) {
                            // Not known here yet: a row carries the history until the download fills
                            // in the rest of the song. Left out of the library, as before the restore.
                            insert(
                                SongEntity(
                                    id = history.id,
                                    title = titles[history.id]?.takeIf { it.isNotBlank() } ?: history.id,
                                    totalPlayTime = history.totalPlayTime,
                                    dateDownload = history.dateDownload,
                                ),
                            )
                        } else {
                            val merged =
                                existing.copy(
                                    dateDownload = earliest(existing.dateDownload, history.dateDownload),
                                    // Only an earlier date for a song already in the library; the
                                    // library itself is restored with the library database.
                                    inLibrary = existing.inLibrary?.let { current -> earliest(current, history.inLibrary) },
                                    totalPlayTime = maxOf(existing.totalPlayTime, history.totalPlayTime),
                                )
                            if (merged != existing) update(merged)
                        }
                        history.playCounts.forEach { playCount ->
                            val current = existingCounts[Triple(history.id, playCount.year, playCount.month)] ?: 0
                            if (playCount.count > current) {
                                upsert(PlayCountEntity(history.id, playCount.year, playCount.month, playCount.count))
                            }
                        }
                    }
                }
            }
        }

        private fun earliest(
            first: LocalDateTime?,
            second: LocalDateTime?,
        ): LocalDateTime? =
            when {
                first == null -> second
                second == null -> first
                else -> minOf(first, second)
            }

        private fun loadPendingRestore(): List<RestoredSong> {
            val manifest = pendingManifestFile(context)
            val restoredSongs =
                if (manifest.isFile) {
                    manifest.useLines { lines -> parseManifest(lines) }.map { song ->
                        if (song.title.isNotBlank()) {
                            song
                        } else {
                            song.copy(title = database.getSongByIdBlocking(song.id)?.song?.title ?: song.id)
                        }
                    }
                } else {
                    // Backups made before the list of downloaded songs was stored carry no such list; the
                    // closest record is every song whose stream format is known. Playback stores formats
                    // too, so this also lists songs that were only played.
                    database.downloadedSongsList().map { song -> RestoredSong(song.id, song.title) }
                }
            // Keeps them known as frequently played, so the next backup records them again. Done before
            // songs already in the download manager are left out, since those stay downloaded too.
            FrequentlyPlayedDownloads.mark(
                context,
                restoredSongs.filter(RestoredSong::frequentlyPlayed).map(RestoredSong::id),
            )
            val trackedIds = trackedDownloadIds()
            return restoredSongs
                .filter { song -> song.id.isNotBlank() && song.id !in trackedIds }
                .distinctBy(RestoredSong::id)
        }

        /**
         * With "Auto download on like" set to "liked more songs only", a restore downloads the
         * restored "Liked more songs" but not songs that are only liked, the same as liking does.
         * Songs that are not liked at all were downloaded for another reason and are kept, and so are
         * songs that "Auto download frequently played" downloaded.
         */
        private fun withoutSongsSkippedByAutoDownloadOnLike(
            songs: List<RestoredSong>,
            settings: Preferences,
        ): List<RestoredSong> {
            if (songs.isEmpty()) return songs
            if (settings[AutoDownloadOnLikeKey] != true) return songs
            val mode = settings[AutoDownloadOnLikeModeKey].toEnum(AutoDownloadOnLikeMode.LIKED)
            if (mode != AutoDownloadOnLikeMode.LIKED_MORE) return songs
            val likedOnlyIds = database.likedButNotLikedMoreSongIds().toHashSet()
            if (likedOnlyIds.isEmpty()) return songs
            // Also covers restores without a manifest, which carry no frequently played marks.
            val frequentlyPlayedIds = FrequentlyPlayedDownloads.songIds(context)
            return songs.filter { song ->
                song.frequentlyPlayed || song.id in frequentlyPlayedIds || song.id !in likedOnlyIds
            }
        }

        private fun trackedDownloadIds(): Set<String> {
            val ids = HashSet<String>()
            downloadUtil.downloadManager.downloadIndex.getDownloads().use { cursor ->
                while (cursor.moveToNext()) {
                    ids += cursor.download.request.id
                }
            }
            return ids
        }

        private fun returnHandedOffToPendingLocked() {
            if (handedOff.isEmpty()) return
            val requeued = LinkedHashMap(handedOff)
            requeued.putAll(pending)
            pending.clear()
            pending.putAll(requeued)
            handedOff.clear()
        }

        private fun remainingCountLocked(): Int = pending.size + handedOff.size + failed.size

        /** Forgets the restored queue once every song of it is downloaded. */
        private fun clearIfFinished() {
            val finished =
                synchronized(lock) {
                    if (mode == null || remainingCountLocked() > 0) return
                    mode = null
                    totalCount = 0
                    true
                }
            if (finished) {
                notifications.cancel()
                persist()
            }
        }

        private fun ensureLoaded() {
            if (loaded) return
            synchronized(lock) {
                if (loaded) return
                mode = preferences.getString(KEY_MODE, null)?.let { name ->
                    RestoredQueueMode.entries.firstOrNull { it.name == name }
                }
                preferences.getStringSet(KEY_HANDED_OFF, null).orEmpty().forEach { entry ->
                    val songId = decodeEntryId(entry)
                    if (songId.isNotEmpty()) handedOff[songId] = decodeEntryTitle(entry)
                }
                readStateFile()
                // A song handed off just before the process ended may still be listed as pending.
                handedOff.keys.forEach { songId -> pending.remove(songId) }
                if (mode != null && remainingCountLocked() == 0) mode = null
                loaded = true
            }
            publishStatus()
        }

        private fun readStateFile() {
            val lines =
                try {
                    stateFile.readFully().toString(Charsets.UTF_8).lineSequence()
                } catch (e: FileNotFoundException) {
                    return
                } catch (e: IOException) {
                    reportException(e)
                    return
                }
            var section: MutableMap<String, String>? = null
            for (line in lines) {
                if (line.startsWith(TOTAL_PREFIX)) {
                    totalCount = line.removePrefix(TOTAL_PREFIX).toIntOrNull() ?: 0
                } else if (line == PENDING_SECTION) {
                    section = pending
                } else if (line == FAILED_SECTION) {
                    section = failed
                } else if (line.isNotBlank()) {
                    val songId = decodeEntryId(line)
                    if (songId.isNotEmpty()) section?.put(songId, decodeEntryTitle(line))
                }
            }
            totalCount = totalCount.coerceAtLeast(pending.size + failed.size + handedOff.size)
        }

        /** Publishes the status and schedules the queue to be written to disk. */
        private fun persist() {
            val (currentMode, handedOffEntries) =
                synchronized(lock) { mode to handedOff.map { (songId, title) -> encodeEntry(songId, title) }.toSet() }
            preferences
                .edit()
                .apply {
                    if (currentMode == null) remove(KEY_MODE) else putString(KEY_MODE, currentMode.name)
                    if (handedOffEntries.isEmpty()) remove(KEY_HANDED_OFF) else putStringSet(KEY_HANDED_OFF, handedOffEntries)
                }.apply()
            publishStatus()
            if (persistScheduled.compareAndSet(false, true)) {
                scope.launch(diskDispatcher) {
                    delay(PERSIST_DELAY_MS)
                    persistScheduled.set(false)
                    writeStateFile()
                }
            }
        }

        private suspend fun persistNow() {
            persist()
            withContext(diskDispatcher) { writeStateFile() }
        }

        private fun writeStateFile() {
            val content =
                synchronized(lock) {
                    if (mode == null) {
                        null
                    } else {
                        buildString {
                            append(TOTAL_PREFIX).append(totalCount).append('\n')
                            append(PENDING_SECTION).append('\n')
                            pending.forEach { (songId, title) -> append(encodeEntry(songId, title)).append('\n') }
                            append(FAILED_SECTION).append('\n')
                            failed.forEach { (songId, title) -> append(encodeEntry(songId, title)).append('\n') }
                        }
                    }
                }
            if (content == null) {
                stateFile.delete()
                return
            }
            var output: FileOutputStream? = null
            try {
                output = stateFile.startWrite()
                output.write(content.toByteArray(Charsets.UTF_8))
                stateFile.finishWrite(output)
            } catch (e: IOException) {
                output?.let(stateFile::failWrite)
                reportException(e)
            }
        }

        private fun publishStatus() {
            statusState.value =
                synchronized(lock) {
                    val currentMode = mode ?: return@synchronized null
                    val remaining = remainingCountLocked()
                    if (remaining == 0) return@synchronized null
                    RestoredQueueStatus(
                        mode = currentMode,
                        totalCount = totalCount.coerceAtLeast(remaining),
                        remainingCount = remaining,
                        failedCount = failed.size,
                    )
                }
        }

        private fun runOnMain(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                action()
            } else {
                Handler(Looper.getMainLooper()).post(action)
            }
        }

        private fun whenInitialized(
            manager: DownloadManager,
            action: (DownloadManager) -> Unit,
        ) {
            if (manager.isInitialized) {
                action(manager)
                return
            }
            manager.addListener(
                object : DownloadManager.Listener {
                    override fun onInitialized(downloadManager: DownloadManager) {
                        downloadManager.removeListener(this)
                        action(downloadManager)
                    }
                },
            )
        }

        private suspend fun awaitInitialized(manager: DownloadManager) {
            if (manager.isInitialized) return
            suspendCancellableCoroutine<Unit> { continuation ->
                whenInitialized(manager) { if (continuation.isActive) continuation.resume(Unit) }
            }
        }

        data class RestoredSong(
            val id: String,
            val title: String,
            /** Downloaded by "Auto download frequently played"; see [FrequentlyPlayedDownloads]. */
            val frequentlyPlayed: Boolean = false,
        )

        /**
         * What a backup keeps of a downloaded song besides the download itself, so a restore gives it
         * back even without the library database.
         */
        data class SongHistory(
            val id: String,
            /** When the song was first added; what "Date added" shows and sorts by. */
            val dateDownload: LocalDateTime?,
            /** When the song was added to the library, or null when it is not in it. */
            val inLibrary: LocalDateTime?,
            /** Listening time, in milliseconds. */
            val totalPlayTime: Long,
            val playCounts: List<MonthlyPlayCount>,
            /**
             * When the song was first downloaded, in epoch milliseconds; what "Date added" shows in
             * Downloads. See [RestoredDownloadDates].
             */
            val downloadedAtMs: Long? = null,
        ) {
            /** Whether there is anything to keep in the song's database row. */
            val hasLibraryData: Boolean
                get() = dateDownload != null || inLibrary != null || totalPlayTime > 0L || playCounts.isNotEmpty()
        }

        /** Plays of a song in one month, as the `playCount` table counts them. */
        data class MonthlyPlayCount(
            val year: Int,
            val month: Int,
            val count: Int,
        )

        companion object {
            /** Name of the backup entry listing the songs that were downloaded when the backup was made. */
            const val DOWNLOADED_SONGS_BACKUP_ENTRY = "downloaded_songs.tsv"

            /** Stop reason of a paused download; the same one Manage downloads uses for its pause button. */
            const val PAUSED_STOP_REASON = 1

            /** How many restored songs the download manager holds at a time. */
            private const val DOWNLOAD_WINDOW = 6

            private const val PREFERENCES_NAME = "restored_downloads"
            private const val KEY_MODE = "mode"
            private const val KEY_HANDED_OFF = "handed_off"
            private const val LEGACY_KEY_SONG_IDS = "song_ids"
            private const val STATE_FILE_NAME = "restored_downloads_queue.tsv"
            private const val TOTAL_PREFIX = "#total="
            private const val PENDING_SECTION = "#pending"
            private const val FAILED_SECTION = "#failed"
            private const val PENDING_MANIFEST_FILE_NAME = "restored_downloads_pending.tsv"
            private const val MANIFEST_HEADER = "#downloaded-songs-v1"

            // Starts a manifest line naming a song that "Auto download frequently played" downloaded.
            private const val FREQUENTLY_PLAYED_PREFIX = "#frequently-played\t"

            // Starts a manifest line with a song's date added, listening time and play counts.
            private const val SONG_HISTORY_PREFIX = "#song-history\t"

            // Songs read or written per query, below SQLite's limit of 999 bound variables.
            private const val SONG_QUERY_CHUNK_SIZE = 500
            private const val PERSIST_DELAY_MS = 500L
            private const val LEGACY_REMOVAL_BATCH_SIZE = 20
            private const val LEGACY_REMOVAL_BATCH_DELAY_MS = 250L

            /** Where a restore leaves the downloaded-songs list of the backup until the next start. */
            fun pendingManifestFile(context: Context): File = File(context.filesDir, PENDING_MANIFEST_FILE_NAME)

            /**
             * The songs of the restored queue that are not downloaded again yet, also when the queue is
             * paused or skipped. A backup lists them with the downloaded songs, so a backup made soon
             * after a restore still offers to download them when it is restored.
             *
             * Read from what the queue keeps on disk rather than from the repository, so a backup
             * running in the background does not create the download manager, which would start
             * queued downloads without the download service. The queue writes its changes within
             * [PERSIST_DELAY_MS]. Performs I/O.
             */
            fun queuedSongs(context: Context): List<RestoredSong> {
                val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
                if (preferences.getString(KEY_MODE, null) == null) return emptyList()
                val queued = LinkedHashMap<String, String>()
                preferences.getStringSet(KEY_HANDED_OFF, null).orEmpty().forEach { entry ->
                    val songId = decodeEntryId(entry)
                    if (songId.isNotEmpty()) queued[songId] = decodeEntryTitle(entry)
                }
                val lines =
                    try {
                        AtomicFile(File(context.filesDir, STATE_FILE_NAME)).readFully().toString(Charsets.UTF_8).lines()
                    } catch (e: FileNotFoundException) {
                        emptyList()
                    }
                // Pending and failed songs; the other lines starting with '#' mark the sections.
                lines.forEach { line ->
                    if (line.isBlank() || line.startsWith('#')) return@forEach
                    val songId = decodeEntryId(line)
                    if (songId.isNotEmpty()) queued.putIfAbsent(songId, decodeEntryTitle(line))
                }
                if (queued.isEmpty()) return emptyList()
                val frequentlyPlayedIds = FrequentlyPlayedDownloads.songIds(context)
                return queued.map { (songId, title) ->
                    RestoredSong(id = songId, title = title, frequentlyPlayed = songId in frequentlyPlayedIds)
                }
            }

            /** Intent that makes the download service resume the restored queue in the foreground. */
            fun resumeIntent(context: Context): Intent =
                Intent(context, ExoDownloadService::class.java)
                    .setAction(ExoDownloadService.ACTION_RESUME_RESTORED_DOWNLOADS)
                    .putExtra(DownloadService.KEY_FOREGROUND, true)

            fun writeManifest(
                output: OutputStream,
                songs: List<RestoredSong>,
                histories: Collection<SongHistory> = emptyList(),
            ) {
                val writer = output.bufferedWriter(Charsets.UTF_8)
                writer.write(MANIFEST_HEADER)
                writer.write("\n")
                songs.forEach { song ->
                    writer.write(encodeEntry(song.id, song.title))
                    writer.write("\n")
                }
                // Comment lines, so versions that do not know them still read the list above.
                songs.filter(RestoredSong::frequentlyPlayed).forEach { song ->
                    writer.write(FREQUENTLY_PLAYED_PREFIX)
                    writer.write(song.id.sanitized())
                    writer.write("\n")
                }
                histories.forEach { history ->
                    writer.write(encodeHistory(history))
                    writer.write("\n")
                }
                // Flushed, not closed: the caller owns the stream (e.g. a zip entry).
                writer.flush()
            }

            /**
             * One comment line per song: `#song-history`, id, date added, library date (both in the
             * database's UTC epoch milliseconds, empty when unknown), listening time in milliseconds,
             * the monthly play counts as `year-month:count` joined by commas, then the date the song
             * was first downloaded in epoch milliseconds (empty when unknown).
             */
            private fun encodeHistory(history: SongHistory): String =
                buildString {
                    append(SONG_HISTORY_PREFIX)
                    append(history.id.sanitized())
                    append('\t').append(history.dateDownload?.toEpochMillis()?.toString().orEmpty())
                    append('\t').append(history.inLibrary?.toEpochMillis()?.toString().orEmpty())
                    append('\t').append(history.totalPlayTime.coerceAtLeast(0L))
                    append('\t')
                    history.playCounts
                        .filter { it.count > 0 }
                        .joinTo(this, ",") { "${it.year}-${it.month}:${it.count}" }
                    append('\t').append(history.downloadedAtMs?.takeIf { it > 0L }?.toString().orEmpty())
                }

            /** Reads the lines written by [encodeHistory]; unreadable values are left out. */
            private fun parseHistories(lines: Sequence<String>): List<SongHistory> =
                lines
                    .filter { line -> line.startsWith(SONG_HISTORY_PREFIX) }
                    .mapNotNull { line ->
                        val fields = line.removePrefix(SONG_HISTORY_PREFIX).split('\t')
                        val songId = fields.getOrNull(0)?.trim().orEmpty()
                        if (songId.isEmpty()) return@mapNotNull null
                        SongHistory(
                            id = songId,
                            dateDownload = fields.getOrNull(1)?.trim()?.toLongOrNull()?.toLocalDateTime(),
                            inLibrary = fields.getOrNull(2)?.trim()?.toLongOrNull()?.toLocalDateTime(),
                            totalPlayTime = fields.getOrNull(3)?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                            playCounts =
                                fields
                                    .getOrNull(4)
                                    .orEmpty()
                                    .split(',')
                                    .mapNotNull { value ->
                                        val month = value.substringBefore(':').trim()
                                        val count = value.substringAfter(':', "").trim().toIntOrNull()
                                        val year = month.substringBefore('-').toIntOrNull()
                                        val monthValue = month.substringAfter('-', "").toIntOrNull()
                                        if (count == null || count <= 0 || year == null || monthValue == null) {
                                            null
                                        } else {
                                            MonthlyPlayCount(year, monthValue, count)
                                        }
                                    },
                            downloadedAtMs = fields.getOrNull(5)?.trim()?.toLongOrNull()?.takeIf { it > 0L },
                        )
                    }.toList()

            // The same conversion as the database's Converters, so a date reads back unchanged.
            private fun LocalDateTime.toEpochMillis(): Long = atZone(ZoneOffset.UTC).toInstant().toEpochMilli()

            private fun Long.toLocalDateTime(): LocalDateTime? =
                runCatching { LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneOffset.UTC) }.getOrNull()

            private fun downloadRequest(
                songId: String,
                title: String,
            ): DownloadRequest =
                DownloadRequest
                    .Builder(songId, songId.toUri())
                    .setCustomCacheKey(songId)
                    .setData(title.toByteArray())
                    .build()

            private fun parseManifest(lines: Sequence<String>): List<RestoredSong> {
                val songs = ArrayList<RestoredSong>()
                val frequentlyPlayedIds = HashSet<String>()
                lines.forEach { line ->
                    when {
                        line.startsWith(FREQUENTLY_PLAYED_PREFIX) -> {
                            val songId = line.removePrefix(FREQUENTLY_PLAYED_PREFIX).trim()
                            if (songId.isNotEmpty()) frequentlyPlayedIds += songId
                        }

                        line.isBlank() || line.startsWith("#") -> Unit

                        else -> {
                            val songId = decodeEntryId(line)
                            if (songId.isNotEmpty()) songs += RestoredSong(songId, decodeEntryTitle(line))
                        }
                    }
                }
                if (frequentlyPlayedIds.isEmpty()) return songs
                return songs.map { song ->
                    if (song.id in frequentlyPlayedIds) song.copy(frequentlyPlayed = true) else song
                }
            }

            private fun encodeEntry(
                songId: String,
                title: String,
            ): String = songId.sanitized() + "\t" + title.sanitized()

            private fun decodeEntryId(entry: String): String = entry.substringBefore('\t').trim()

            private fun decodeEntryTitle(entry: String): String = if ('\t' in entry) entry.substringAfter('\t').trim() else ""

            private fun String.sanitized(): String = replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
        }
    }
