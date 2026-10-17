/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.queues

import androidx.media3.common.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.models.MediaMetadata
import timber.log.Timber

/**
 * Plays a YouTube playlist from the songs a screen has already loaded, starting at [startIndex],
 * and appends the rest of the playlist page by page through the playlist's browse continuation.
 *
 * Unlike [YouTubeQueue.playlist], the queue never depends on YouTube's watch-next response, which
 * for personal playlists (Liked songs, "Mixed for you" mixes, ...) can come back with only the
 * started song, leaving the rest of the playlist out of the queue.
 */
class YouTubePlaylistQueue(
    private val playlistId: String,
    private val title: String?,
    private val songs: List<MediaMetadata>,
    startIndex: Int = 0,
    continuation: String? = null,
) : Queue {
    private val startIndex = if (songs.isEmpty()) 0 else startIndex.coerceIn(songs.indices)

    // The started song plays immediately, even while a full expansion (auto load more disabled)
    // is still fetching the remaining pages.
    override val preloadItem: MediaMetadata? = songs.getOrNull(this.startIndex)

    private val pageMutex = Mutex()
    private val seenContinuations = mutableSetOf<String>()
    private var consecutiveEmptyPages = 0
    private var consecutiveFailures = 0

    @Volatile
    private var continuation: String? = continuation?.takeIf { it.isNotBlank() }

    override suspend fun getInitialStatus(): Queue.Status =
        Queue.Status(
            title = title,
            items = songs.map { it.toMediaItem() },
            mediaItemIndex = startIndex,
        )

    override fun hasNextPage(): Boolean = continuation != null

    override fun shouldExpandToFullQueueWhenAutoLoadMoreDisabled(): Boolean = true

    // Playlist continuation pages hold only new songs.
    override fun nextPageRepeatsLastItem(): Boolean = false

    override suspend fun nextPage(): List<MediaItem> =
        pageMutex.withLock {
            val token = continuation ?: return@withLock emptyList()
            // YouTube looping on a token would otherwise queue the same page forever.
            if (!seenContinuations.add(token)) {
                continuation = null
                return@withLock emptyList()
            }

            val page =
                try {
                    withContext(IO) { YouTube.playlistContinuation(token, playlistId).getOrThrow() }
                } catch (cancellation: CancellationException) {
                    seenContinuations.remove(token)
                    throw cancellation
                } catch (failure: Exception) {
                    // Keep the token so the next auto-load can retry it, but give up on a page
                    // that keeps failing instead of retrying it on every song change.
                    seenContinuations.remove(token)
                    consecutiveFailures++
                    if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) continuation = null
                    Timber.tag(TAG).w(failure, "Failed to load the next page of playlist %s", playlistId)
                    return@withLock emptyList()
                }
            consecutiveFailures = 0

            continuation = page.continuation?.takeIf { it.isNotBlank() }
            if (page.songs.isEmpty()) {
                consecutiveEmptyPages++
                if (consecutiveEmptyPages >= MAX_CONSECUTIVE_EMPTY_PAGES) continuation = null
            } else {
                consecutiveEmptyPages = 0
            }
            page.songs.map { it.toMediaItem() }
        }

    private companion object {
        const val TAG = "YouTubePlaylistQueue"
        const val MAX_CONSECUTIVE_FAILURES = 3
        const val MAX_CONSECUTIVE_EMPTY_PAGES = 2
    }
}
