/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongPlayedShare
import moe.rukamori.archivetune.db.entities.averagePlayedFraction
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import javax.inject.Inject
import kotlin.math.roundToInt

enum class DownloadMediaType {
    PLAYLIST,
    ALBUM,
    SONG,
}

@Immutable
data class DownloadEntryUiModel(
    val id: String,
    val title: String,
    val supportingText: String?,
    val thumbnailUrl: String?,
    val destinationRoute: String?,
    val playbackMetadata: MediaMetadata?,
    val durationSeconds: Int?,
    val songIds: List<String>,
    val totalCount: Int,
    val progress: Float,
    val percent: Int,
    val speedBytesPerSecond: Long,
    val paused: Boolean,
    val failed: Boolean,
    val children: List<DownloadEntryUiModel> = emptyList(),
    /** Bytes on disk for [songIds], used for sorting. */
    val sizeBytes: Long = 0L,
    /** Summed lifetime play count of [songIds]. */
    val playCount: Long = 0L,
    /** Summed listening time of [songIds], in milliseconds. */
    val playTimeMs: Long = 0L,
    /**
     * Average share of a song played per recorded play of [songIds] (0 to 1), every play
     * weighing the same; null when none of them has a recorded play.
     */
    val averagePlayedFraction: Double? = null,
    /** Summed duration of [songIds], in seconds. */
    val totalDurationSeconds: Long = 0L,
    /** Most recent date one of [songIds] was first downloaded, in epoch milliseconds. */
    val downloadedAtMs: Long = 0L,
    /** Stream bitrate in bits per second; the average over [songIds] with a known format, 0 if unknown. */
    val bitrate: Int = 0,
)

@Immutable
data class DownloadSectionUiModel(
    val mediaType: DownloadMediaType,
    val entries: List<DownloadEntryUiModel>,
) {
    val songIds: List<String> = entries.flatMap(DownloadEntryUiModel::songIds).distinct()
    val paused: Boolean = entries.isNotEmpty() && entries.all(DownloadEntryUiModel::paused)
    val percent: Int =
        entries
            .map(DownloadEntryUiModel::progress)
            .average()
            .times(100)
            .roundToInt()
            .coerceIn(0, 100)
    val speedBytesPerSecond: Long = entries.sumOf(DownloadEntryUiModel::speedBytesPerSecond)
}

/** The songs a restored backup queued for download that are not downloaded yet. */
@Immutable
data class RestoredDownloadQueueUiModel(
    val totalCount: Int,
    val completedCount: Int,
    val remainingCount: Int,
    val failedCount: Int,
    val mode: RestoredQueueMode,
    val progress: Float,
)

@Immutable
data class DownloadLibraryUiModel(
    val downloadedSections: List<DownloadSectionUiModel>,
    val progressSections: List<DownloadSectionUiModel>,
    val restoredQueue: RestoredDownloadQueueUiModel? = null,
) {
    val isEmpty: Boolean = downloadedSections.isEmpty() && progressSections.isEmpty() && restoredQueue == null
}

class ManageDownloadsUseCase
    @Inject
    constructor(
        private val repository: Media3DownloadRepository,
        private val restoredDownloads: RestoredDownloadsRepository,
    ) {
        private val byteSamples = mutableMapOf<String, ByteSample>()

        fun observe(): Flow<DownloadLibraryUiModel> =
            repository
                .observeDownloads()
                .combine(restoredDownloads.status) { snapshot, restoredStatus -> snapshot to restoredStatus }
                .combine(restoredDownloads.restoredDownloadDates) { (snapshot, restoredStatus), restoredDates ->
                    mapSnapshot(snapshot, restoredDates).copy(restoredQueue = restoredStatus?.toUiModel())
                }.flowOn(Dispatchers.Default)

        fun pause(songIds: Collection<String>) = repository.pause(songIds)

        fun resume(songIds: Collection<String>) = repository.resume(songIds)

        fun remove(songIds: Collection<String>) = repository.remove(songIds)

        suspend fun pauseRestoredQueue() = restoredDownloads.pause()

        fun resumeRestoredQueue() = restoredDownloads.resume()

        private fun RestoredQueueStatus.toUiModel(): RestoredDownloadQueueUiModel =
            RestoredDownloadQueueUiModel(
                totalCount = totalCount,
                completedCount = completedCount,
                remainingCount = remainingCount,
                failedCount = failedCount,
                mode = mode,
                progress = if (totalCount > 0) (completedCount.toFloat() / totalCount).coerceIn(0f, 1f) else 0f,
            )

        private fun mapSnapshot(
            snapshot: DownloadRepositorySnapshot,
            restoredDates: Map<String, Long>,
        ): DownloadLibraryUiModel {
            val now = SystemClock.elapsedRealtime()
            val speeds = calculateSpeeds(snapshot.downloads, now)
            val songsById = snapshot.songs.associateBy { it.song.id }
            val completedIds =
                snapshot.downloads.values
                    .filter { it.state == Download.STATE_COMPLETED }
                    .mapTo(mutableSetOf()) { it.request.id }
            val activeIds =
                snapshot.downloads.values
                    .filter { it.isVisibleInProgress() }
                    .mapTo(mutableSetOf()) { it.request.id }

            val albumSongIds =
                snapshot.songs
                    .mapNotNull { song ->
                        val albumId = song.album?.id ?: song.song.albumId
                        albumId?.let { it to song.song.id }
                    }.groupBy({ it.first }, { it.second })
            val playlistSongIds =
                snapshot.playlistSongMaps
                    .groupBy({ it.playlistId }, { it.songId })

            val downloadedSections =
                buildList {
                    buildPlaylistEntries(
                        snapshot = snapshot,
                        groupSongIds = playlistSongIds,
                        relevantIds = completedIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = true,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.PLAYLIST, it))
                    }
                    buildAlbumEntries(
                        snapshot = snapshot,
                        groupSongIds = albumSongIds,
                        relevantIds = completedIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = true,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.ALBUM, it))
                    }
                    buildSongEntries(
                        songIds = completedIds,
                        songsById = songsById,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.SONG, it))
                    }
                }.map { section ->
                    section.copy(
                        entries =
                            section.entries.map { entry ->
                                entry.withSortMetrics(
                                    songsById,
                                    snapshot.downloads,
                                    snapshot.playCounts,
                                    snapshot.playedShares,
                                    restoredDates,
                                )
                            },
                    )
                }

            val progressSections =
                buildList {
                    buildPlaylistEntries(
                        snapshot = snapshot,
                        groupSongIds = playlistSongIds,
                        relevantIds = activeIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = false,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.PLAYLIST, it))
                    }
                    buildAlbumEntries(
                        snapshot = snapshot,
                        groupSongIds = albumSongIds,
                        relevantIds = activeIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = false,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.ALBUM, it))
                    }
                    buildSongEntries(
                        songIds = activeIds,
                        songsById = songsById,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.SONG, it))
                    }
                }

            return DownloadLibraryUiModel(
                downloadedSections = downloadedSections,
                progressSections = progressSections,
            )
        }

        private fun buildPlaylistEntries(
            snapshot: DownloadRepositorySnapshot,
            groupSongIds: Map<String, List<String>>,
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
            requireCompleted: Boolean,
            songsById: Map<String, Song>,
        ): List<DownloadEntryUiModel> =
            snapshot.playlists
                .mapNotNull { playlist ->
                    val songIds = groupSongIds[playlist.id].orEmpty().distinct()
                    if (!songIds.isCollectionMatch(relevantIds, downloads, requireCompleted)) return@mapNotNull null
                    val completedSongIds = songIds.filter { it in relevantIds }
                    val children = if (requireCompleted) {
                        completedSongIds.mapNotNull { songId ->
                            val song = songsById[songId]
                            val download = downloads[songId] ?: return@mapNotNull null
                            buildEntry(
                                id = "song:$songId",
                                title = song?.song?.title ?: download.requestTitle(),
                                supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                                thumbnailUrl = song?.song?.thumbnailUrl,
                                destinationRoute = null,
                                playbackMetadata = song?.toMediaMetadata() ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                ),
                                durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                                songIds = listOf(songId),
                                downloads = downloads,
                                speeds = speeds,
                            )
                        }
                    } else {
                        emptyList()
                    }
                    buildEntry(
                        id = "playlist:${playlist.id}",
                        title = playlist.title,
                        supportingText = null,
                        thumbnailUrl = playlist.thumbnails.firstOrNull(),
                        destinationRoute =
                            playlist.playlist.browseId?.let { "online_playlist/$it" }
                                ?: "local_playlist/${playlist.id}",
                        playbackMetadata = null,
                        durationSeconds = null,
                        songIds = if (requireCompleted) completedSongIds else songIds,
                        downloads = downloads,
                        speeds = speeds,
                        children = children,
                    )
                }.sortedByDescending { entry -> entry.songIds.maxOfOrNull { downloads[it]?.updateTimeMs ?: 0L } ?: 0L }

        private fun buildAlbumEntries(
            snapshot: DownloadRepositorySnapshot,
            groupSongIds: Map<String, List<String>>,
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
            requireCompleted: Boolean,
            songsById: Map<String, Song>,
        ): List<DownloadEntryUiModel> =
            snapshot.albums
                .mapNotNull { album ->
                    val songIds = groupSongIds[album.id].orEmpty().distinct()
                    if (!songIds.isCollectionMatch(relevantIds, downloads, requireCompleted)) return@mapNotNull null
                    val completedSongIds = songIds.filter { it in relevantIds }
                    val children = if (requireCompleted) {
                        completedSongIds.mapNotNull { songId ->
                            val song = songsById[songId]
                            val download = downloads[songId] ?: return@mapNotNull null
                            buildEntry(
                                id = "song:$songId",
                                title = song?.song?.title ?: download.requestTitle(),
                                supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                                thumbnailUrl = song?.song?.thumbnailUrl,
                                destinationRoute = null,
                                playbackMetadata = song?.toMediaMetadata() ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                ),
                                durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                                songIds = listOf(songId),
                                downloads = downloads,
                                speeds = speeds,
                            )
                        }
                    } else {
                        emptyList()
                    }
                    buildEntry(
                        id = "album:${album.id}",
                        title = album.title,
                        supportingText = album.artists.joinToString { it.name }.ifBlank { null },
                        thumbnailUrl = album.thumbnailUrl,
                        destinationRoute = "album/${album.id}",
                        playbackMetadata = null,
                        durationSeconds = null,
                        songIds = if (requireCompleted) completedSongIds else songIds,
                        downloads = downloads,
                        speeds = speeds,
                        children = children,
                    )
                }.sortedByDescending { entry -> entry.songIds.maxOfOrNull { downloads[it]?.updateTimeMs ?: 0L } ?: 0L }

        private fun buildSongEntries(
            songIds: Set<String>,
            songsById: Map<String, Song>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
        ): List<DownloadEntryUiModel> =
            songIds
                .mapNotNull { songId ->
                    val download = downloads[songId] ?: return@mapNotNull null
                    val song = songsById[songId]
                    buildEntry(
                        id = "song:$songId",
                        title = song?.song?.title ?: download.requestTitle(),
                        supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                        thumbnailUrl = song?.song?.thumbnailUrl,
                        destinationRoute = null,
                        playbackMetadata =
                            song?.toMediaMetadata()
                                ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                ),
                        durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                        songIds = listOf(songId),
                        downloads = downloads,
                        speeds = speeds,
                    )
                }.sortedByDescending { downloads[it.songIds.single()]?.updateTimeMs ?: 0L }

        private fun buildEntry(
            id: String,
            title: String,
            supportingText: String?,
            thumbnailUrl: String?,
            destinationRoute: String?,
            playbackMetadata: MediaMetadata?,
            durationSeconds: Int?,
            songIds: List<String>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
            children: List<DownloadEntryUiModel> = emptyList(),
        ): DownloadEntryUiModel {
            val entries = songIds.mapNotNull(downloads::get)
            val activeEntries = entries.filter { it.isVisibleInProgress() }
            val progress =
                songIds
                    .map { songId ->
                        when (val download = downloads[songId]) {
                            null -> {
                                0f
                            }

                            else -> {
                                if (download.state == Download.STATE_COMPLETED) {
                                    1f
                                } else {
                                    download.percentDownloaded.takeIf { it >= 0f }?.div(100f) ?: 0f
                                }
                            }
                        }
                    }.average()
                    .toFloat()
                    .coerceIn(0f, 1f)
            return DownloadEntryUiModel(
                id = id,
                title = title,
                supportingText = supportingText,
                thumbnailUrl = thumbnailUrl,
                destinationRoute = destinationRoute,
                playbackMetadata = playbackMetadata,
                durationSeconds = durationSeconds,
                songIds = songIds,
                totalCount = songIds.size,
                progress = progress,
                percent = (progress * 100f).roundToInt().coerceIn(0, 100),
                speedBytesPerSecond = activeEntries.sumOf { speeds[it.request.id] ?: 0L },
                paused = activeEntries.isNotEmpty() && activeEntries.all { it.state.isPausedState() },
                failed = activeEntries.any { it.state == Download.STATE_FAILED },
                children = children,
            )
        }

        /** Fills the aggregate values the Downloaded tab sorts by, recursing into grouped children. */
        private fun DownloadEntryUiModel.withSortMetrics(
            songsById: Map<String, Song>,
            downloads: Map<String, Download>,
            playCounts: Map<String, Long>,
            playedShares: Map<String, SongPlayedShare>,
            restoredDates: Map<String, Long>,
        ): DownloadEntryUiModel =
            copy(
                sizeBytes =
                    songIds.sumOf { songId ->
                        downloads[songId]
                            ?.let { download ->
                                download.contentLength.takeIf { it > 0L }
                                    ?: download.bytesDownloaded.takeIf { it > 0L }
                            }
                            ?: songsById[songId]?.format?.contentLength?.coerceAtLeast(0L)
                            ?: 0L
                    },
                playCount = songIds.sumOf { songId -> playCounts[songId] ?: 0L },
                playTimeMs = songIds.sumOf { songId -> songsById[songId]?.song?.totalPlayTime ?: 0L },
                // Pooled over every recorded play of the group, so each play weighs the same.
                averagePlayedFraction =
                    songIds
                        .mapNotNull { songId -> playedShares[songId] }
                        .let { shares ->
                            SongPlayedShare(
                                songId = id,
                                plays = shares.sumOf { it.plays },
                                playedFractionSum = shares.sumOf { it.playedFractionSum },
                            ).averagePlayedFraction()
                        },
                totalDurationSeconds =
                    songIds.sumOf { songId ->
                        (songsById[songId]?.song?.duration ?: 0).coerceAtLeast(0).toLong()
                    },
                downloadedAtMs =
                    songIds.maxOfOrNull { songId ->
                        addedAtMs(restoredDates[songId], downloads[songId])
                    } ?: 0L,
                bitrate =
                    songIds
                        .mapNotNull { songId -> songsById[songId]?.format?.bitrate?.takeIf { it > 0 } }
                        .takeIf { it.isNotEmpty() }
                        ?.average()
                        ?.roundToInt()
                        ?: 0,
                children =
                    children.map { child ->
                        child.withSortMetrics(songsById, downloads, playCounts, playedShares, restoredDates)
                    },
            )

        /**
         * When the song was first downloaded: the date a restored backup recorded for it (see
         * [RestoredDownloadDates]), since downloading it again after the restore starts a new
         * download, otherwise when its download was started. Not the song's database date, which is
         * set the first time the song is seen, e.g. played, long before it may be downloaded.
         */
        private fun addedAtMs(
            restoredDate: Long?,
            download: Download?,
        ): Long {
            val downloadStartedAtMs =
                download?.startTimeMs?.takeIf { it > 0L }
                    ?: download?.updateTimeMs?.takeIf { it > 0L }
            val restoredAtMs = restoredDate?.takeIf { it > 0L }
            return when {
                restoredAtMs == null -> downloadStartedAtMs ?: 0L
                downloadStartedAtMs == null -> restoredAtMs
                else -> minOf(restoredAtMs, downloadStartedAtMs)
            }
        }

        private fun calculateSpeeds(
            downloads: Map<String, Download>,
            now: Long,
        ): Map<String, Long> {
            byteSamples.keys.retainAll(downloads.keys)
            return downloads.mapValues { (songId, download) ->
                val previous = byteSamples[songId]
                val currentBytes = download.bytesDownloaded.coerceAtLeast(0L)
                if (download.state != Download.STATE_DOWNLOADING || previous == null || currentBytes < previous.bytes) {
                    byteSamples[songId] = ByteSample(currentBytes, now, 0L)
                    return@mapValues 0L
                }

                if (currentBytes == previous.bytes) {
                    return@mapValues if (now - previous.timestampMs <= SPEED_SAMPLE_HOLD_MS) {
                        previous.speedBytesPerSecond
                    } else {
                        0L
                    }
                }

                val elapsedMs = (now - previous.timestampMs).coerceAtLeast(1L)
                val downloadedBytes = currentBytes - previous.bytes
                val speed = downloadedBytes * 1_000L / elapsedMs
                byteSamples[songId] = ByteSample(currentBytes, now, speed)
                speed
            }
        }

        private fun List<String>.isCollectionMatch(
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            requireCompleted: Boolean,
        ): Boolean {
            if (size < MIN_COLLECTION_SIZE || none(relevantIds::contains)) return false
            return if (requireCompleted) {
                any { downloads[it]?.state == Download.STATE_COMPLETED }
            } else {
                all { downloads[it]?.state?.isTrackedState() == true }
            }
        }

        private fun Download.requestTitle(): String = request.data.toString(Charsets.UTF_8).ifBlank { request.id }

        private fun Download.isVisibleInProgress(): Boolean = state.isProgressState()

        private fun Int.isTrackedState(): Boolean = this == Download.STATE_COMPLETED || isProgressState()

        private fun Int.isProgressState(): Boolean =
            this == Download.STATE_QUEUED ||
                this == Download.STATE_DOWNLOADING ||
                this == Download.STATE_RESTARTING ||
                this == Download.STATE_STOPPED ||
                this == Download.STATE_FAILED

        private fun Int.isPausedState(): Boolean = this == Download.STATE_STOPPED || this == Download.STATE_FAILED

        private data class ByteSample(
            val bytes: Long,
            val timestampMs: Long,
            val speedBytesPerSecond: Long,
        )

        private companion object {
            const val MIN_COLLECTION_SIZE = 2
            const val SPEED_SAMPLE_HOLD_MS = 2_500L
        }
    }
