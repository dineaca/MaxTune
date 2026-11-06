/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import timber.log.Timber
import java.io.IOException
import kotlin.coroutines.coroutineContext

internal data class NextTrackCachePolicyInput(
    val enabled: Boolean,
    val maxCacheSizeMb: Int,
    val networkConnected: Boolean,
    val lowDataModeActive: Boolean,
    val castConnected: Boolean,
    val repeatMode: Int,
    val currentIndex: Int,
    val nextIndex: Int,
    val mediaItemCount: Int,
    val currentMediaId: String?,
    val nextMediaId: String?,
    val nextIsLocal: Boolean,
)

internal fun resolveNextTrackCacheIndex(input: NextTrackCachePolicyInput): Int? {
    if (!input.enabled || input.maxCacheSizeMb == 0) return null
    if (!input.networkConnected || input.lowDataModeActive || input.castConnected) return null
    if (input.repeatMode == Player.REPEAT_MODE_ONE) return null
    if (input.currentIndex !in 0 until input.mediaItemCount) return null
    if (input.nextIndex == C.INDEX_UNSET || input.nextIndex !in 0 until input.mediaItemCount) return null
    if (input.nextIndex == input.currentIndex) return null
    val nextMediaId = input.nextMediaId?.takeIf(String::isNotBlank) ?: return null
    if (nextMediaId == input.currentMediaId || input.nextIsLocal) return null
    return input.nextIndex
}

internal interface NextTrackCacheWriter {
    fun cache()

    fun cancel()
}

internal class NextTrackCacheCoordinator(
    private val scope: CoroutineScope,
    private val isFullyCached: suspend (String) -> Boolean,
    private val createWriter: (String) -> NextTrackCacheWriter,
    // Settle time before a new target resolves its stream. Cancelling a stream resolution that is
    // already running discards the shared resolver runtime, so a skip shortly after a song starts
    // must find nothing to cancel.
    private val startDelayMs: Long = 0L,
) {
    private val lock = Any()
    private var generation = 0L
    private var activeMediaId: String? = null
    private var activeJob: Job? = null
    private var activeWriter: NextTrackCacheWriter? = null
    private var failedMediaId: String? = null

    /**
     * Makes [mediaId] the only caching target. With [startAllowed] false, a target that is already
     * being cached is kept, but a different one is not started yet: the current song is still
     * buffering and must not compete with a background download for the resolver or bandwidth.
     */
    fun reconcile(
        mediaId: String?,
        startAllowed: Boolean = true,
    ) {
        synchronized(lock) {
            if (mediaId != null && (mediaId == activeMediaId || mediaId == failedMediaId)) return
            cancelLocked()
            failedMediaId = null
            if (mediaId == null || !startAllowed) return

            val requestGeneration = generation
            activeMediaId = mediaId
            activeJob =
                scope.launch {
                    try {
                        if (startDelayMs > 0L) delay(startDelayMs)
                        for (attempt in 1..3) {
                            coroutineContext.ensureActive()
                            try {
                                if (isFullyCached(mediaId)) return@launch
                                val writer = createWriter(mediaId)
                                synchronized(lock) {
                                    if (requestGeneration != generation || activeMediaId != mediaId) {
                                        writer.cancel()
                                        return@launch
                                    }
                                    activeWriter = writer
                                }
                                // Interrupt blocking resolution/read/lock waits on target changes.
                                runInterruptible(Dispatchers.IO) { writer.cache() }
                                coroutineContext.ensureActive()
                                if (isFullyCached(mediaId)) {
                                    Timber.tag(TAG).d("Next track fully cached: %s", mediaId)
                                    return@launch
                                }
                                throw IOException("Next-track writer finished without a complete playable cache")
                            } catch (error: Exception) {
                                // A resolver may cancel obsolete background work without cancelling us.
                                coroutineContext.ensureActive()
                                if (attempt == 3) throw IOException("Next-track cache attempts exhausted", error)
                                Timber.tag(TAG).d(error, "Retrying next-track cache %s (attempt %d)", mediaId, attempt)
                            } finally {
                                synchronized(lock) {
                                    if (requestGeneration == generation) activeWriter = null
                                }
                            }
                            delay(attempt * 2_000L)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Timber.tag(TAG).w(error, "Failed to cache next track %s", mediaId)
                        synchronized(lock) {
                            if (requestGeneration == generation && activeMediaId == mediaId) {
                                failedMediaId = mediaId
                            }
                        }
                    } finally {
                        synchronized(lock) {
                            if (requestGeneration == generation && activeMediaId == mediaId) {
                                activeWriter = null
                                activeJob = null
                                activeMediaId = null
                            }
                        }
                    }
                }
        }
    }

    fun cancel() {
        synchronized(lock) {
            cancelLocked()
            failedMediaId = null
        }
    }

    fun destroy() = cancel()

    private fun cancelLocked() {
        generation++
        activeWriter?.cancel()
        activeWriter = null
        activeJob?.cancel()
        activeJob = null
        activeMediaId = null
    }

    private companion object {
        const val TAG = "NextTrackCache"
    }
}
