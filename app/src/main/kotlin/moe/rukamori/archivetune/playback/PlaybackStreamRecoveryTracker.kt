/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

internal class PlaybackStreamRecoveryTracker {
    private var attemptedMediaId: String? = null
    private var attempts = 0

    /**
     * Records a retry for [mediaId] and tells whether it may run. At most [maxAttempts] retries
     * (counting every kind of retry) run for a song until its playback recovers.
     */
    fun registerRetryAttempt(
        mediaId: String,
        maxAttempts: Int = 1,
    ): Boolean {
        if (attemptedMediaId != mediaId) {
            attemptedMediaId = mediaId
            attempts = 0
        }
        if (attempts >= maxAttempts) return false
        attempts++
        return true
    }

    /** Retries already registered for [mediaId] since its playback last recovered. */
    fun attemptsFor(mediaId: String): Int = if (attemptedMediaId == mediaId) attempts else 0

    fun onPlaybackRecovered(mediaId: String?) {
        if (mediaId != null && attemptedMediaId == mediaId) {
            attemptedMediaId = null
            attempts = 0
        }
    }

    fun onMediaItemChanged(currentMediaId: String?) {
        if (attemptedMediaId != currentMediaId) {
            attemptedMediaId = null
            attempts = 0
        }
    }
}
