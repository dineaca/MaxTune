/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import java.util.concurrent.atomic.AtomicReference

/**
 * Stream details for the most recent playback failure.
 *
 * Only [MusicService] can resolve the audio track that was actually handed to the player, so it
 * publishes the details here for the error dialog to show. The service and the UI share a process,
 * so a plain holder is enough.
 */
data class PlaybackErrorStreamInfo(
    val mediaId: String,
    val watchUrl: String?,
    val audioTrackUrl: String?,
    val formatSummary: String?,
)

object PlaybackErrorReport {
    private val lastStreamInfo = AtomicReference<PlaybackErrorStreamInfo?>(null)

    fun publish(info: PlaybackErrorStreamInfo) {
        lastStreamInfo.set(info)
    }

    /** Returns the details only when they belong to [mediaId], so a stale report is never shown. */
    fun streamInfoFor(mediaId: String?): PlaybackErrorStreamInfo? {
        if (mediaId.isNullOrBlank()) return null
        return lastStreamInfo.get()?.takeIf { it.mediaId == mediaId }
    }
}
