/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.extensions.metadata
import kotlin.time.Duration.Companion.minutes

class SleepTimer(
    private val scope: CoroutineScope,
    val player: Player,
    private val service: MusicService,
) : Player.Listener {
    private var sleepTimerJob: Job? = null
    var triggerTime by mutableStateOf(-1L)
        private set
    var pauseWhenSongEnd by mutableStateOf(false)
        private set

    /** Songs left to play in "after a number of songs" mode, the current one included; 0 in the other modes. */
    var songsRemaining by mutableIntStateOf(0)
        private set
    private var fadeOutLastSong = false
    val isActive: Boolean
        get() = triggerTime != -1L || pauseWhenSongEnd || songsRemaining > 0

    fun start(
        minute: Int,
        finishCurrentSong: Boolean = false,
        fadeOut: Boolean = false,
    ) {
        clear()
        if (minute == -1) {
            pauseWhenSongEnd = true
            if (fadeOut) sleepTimerJob = scope.launch { fadeBeforeSongEnd() }
            return
        }
        val durationMs = minute.coerceAtLeast(1).minutes.inWholeMilliseconds
        val target = System.currentTimeMillis() + durationMs
        triggerTime = target
        sleepTimerJob =
            scope.launch {
                if (finishCurrentSong) {
                    delay(durationMs)
                    triggerTime = -1L
                    pauseWhenSongEnd = true
                    if (fadeOut) fadeBeforeSongEnd()
                } else {
                    if (fadeOut) fadeUntil(target) else delay(durationMs)
                    service.pauseFromSleepTimer()
                }
            }
    }

    fun startAfterSongs(
        songs: Int,
        fadeOut: Boolean = false,
    ) {
        clear()
        fadeOutLastSong = fadeOut
        songsRemaining = songs.coerceAtLeast(1)
        if (songsRemaining == 1) finishWithCurrentSong()
    }

    /** Counts a song that played to its end. Songs the user skips are not counted. */
    fun countFinishedSong() {
        if (songsRemaining <= 1) return
        songsRemaining--
        if (songsRemaining == 1) finishWithCurrentSong()
    }

    /** Whether moving to another song for [reason] ends the timer. Skipping does not end a song count. */
    fun pausesOnTransition(
        @Player.MediaItemTransitionReason reason: Int,
    ): Boolean = pauseWhenSongEnd && (songsRemaining == 0 || isSongFinished(reason))

    /** Time until playback pauses. In song count mode it adds the known lengths of the next songs in the queue. */
    fun timeLeftMs(): Long {
        if (triggerTime != -1L) return triggerTime - System.currentTimeMillis()
        val duration = player.duration
        var total = if (duration == C.TIME_UNSET) 0L else (duration - player.currentPosition).coerceAtLeast(0L)
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return total
        var index = player.currentMediaItemIndex
        repeat(songsRemaining - 1) {
            index = timeline.getNextWindowIndex(index, player.repeatMode, player.shuffleModeEnabled)
            if (index == C.INDEX_UNSET) return total
            total += (player.getMediaItemAt(index).metadata?.duration ?: 0).coerceAtLeast(0) * 1_000L
        }
        return total
    }

    fun clear() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        songsRemaining = 0
        fadeOutLastSong = false
        pauseWhenSongEnd = false
        triggerTime = -1L
        service.setSleepTimerVolumeFactor(1f)
    }

    private fun finishWithCurrentSong() {
        pauseWhenSongEnd = true
        if (fadeOutLastSong) sleepTimerJob = scope.launch { fadeBeforeSongEnd() }
    }

    /** A crossfade moves to the next song with a seek, although the previous song played to its end. */
    private fun isSongFinished(reason: Int): Boolean =
        reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
            service.isCrossfadeHandoffInProgress

    private suspend fun fadeUntil(target: Long) {
        val fadeStart = target - FadeOutDurationMs
        val wait = fadeStart - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        while (true) {
            val remaining = target - System.currentTimeMillis()
            if (remaining <= 0L) break
            service.setSleepTimerVolumeFactor(remaining.toFloat() / FadeOutDurationMs)
            delay(FadeOutFrameMs)
        }
        service.setSleepTimerVolumeFactor(0f)
    }

    private suspend fun fadeBeforeSongEnd() {
        while (pauseWhenSongEnd) {
            val duration = player.duration
            if (duration == C.TIME_UNSET || duration <= 0L) {
                service.setSleepTimerVolumeFactor(1f)
                delay(FadeOutIdleCheckMs)
                continue
            }
            val remaining = (duration - player.currentPosition).coerceAtLeast(0L)
            service.setSleepTimerVolumeFactor((remaining.toFloat() / FadeOutDurationMs).coerceIn(0f, 1f))
            val speed = player.playbackParameters.speed.takeIf { it > 0f } ?: 1f
            val untilFade = ((remaining - FadeOutDurationMs) / speed).toLong()
            delay(if (untilFade > 0L) untilFade.coerceAtMost(FadeOutIdleCheckMs) else FadeOutFrameMs)
        }
    }

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        if (pausesOnTransition(reason)) {
            service.pauseFromSleepTimer()
        } else if (isSongFinished(reason)) {
            countFinishedSong()
        }
    }

    override fun onPlaybackStateChanged(
        @Player.State playbackState: Int,
    ) {
        if (playbackState != Player.STATE_ENDED) return
        if (pauseWhenSongEnd) {
            service.pauseFromSleepTimer()
        } else if (songsRemaining > 0 && player.mediaItemCount > 0 && !player.hasNextMediaItem()) {
            clear()
        }
    }

    companion object {
        const val FadeOutDurationMs = 10_000L
        private const val FadeOutFrameMs = 50L
        private const val FadeOutIdleCheckMs = 500L
    }
}
