/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/** Threshold value meaning "always go to the previous song when there is one". */
const val PREVIOUS_RESTART_THRESHOLD_DISABLED = 0
const val PREVIOUS_RESTART_THRESHOLD_MIN = 0
const val PREVIOUS_RESTART_THRESHOLD_MAX = 100

/** Threshold used until the user picks one: restart the song once 10% of it has played. */
const val PREVIOUS_RESTART_THRESHOLD_DEFAULT = 10

/**
 * "Previous" with the app's own rule instead of ExoPlayer's fixed 3-second window:
 *
 * - By default ([thresholdPercent] = [PREVIOUS_RESTART_THRESHOLD_DISABLED]) it goes to the previous
 *   song whenever there is one, and otherwise restarts the current song.
 * - With a threshold of 1..100, once at least that share of the current song has played it restarts
 *   the current song instead; before that it goes to the previous song (or restarts when there is
 *   none).
 */
fun Player.seekToPreviousWithRestartThreshold(thresholdPercent: Int) {
    if (currentTimeline.isEmpty || isPlayingAd) return
    val canSeekToPreviousItem = isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
    val canSeekInCurrentItem = isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
    val hasPrevious = canSeekToPreviousItem && hasPreviousMediaItem()

    if (isCurrentMediaItemLive && !isCurrentMediaItemSeekable) {
        if (hasPrevious) seekToPreviousMediaItem()
        return
    }

    val threshold = thresholdPercent.coerceIn(PREVIOUS_RESTART_THRESHOLD_MIN, PREVIOUS_RESTART_THRESHOLD_MAX)
    val durationMs = duration
    val pastRestartThreshold =
        threshold > PREVIOUS_RESTART_THRESHOLD_DISABLED &&
            durationMs != C.TIME_UNSET &&
            durationMs > 0 &&
            currentPosition.coerceAtLeast(0L) * 100L >= durationMs * threshold

    when {
        hasPrevious && !pastRestartThreshold -> seekToPreviousMediaItem()
        canSeekInCurrentItem -> seekTo(0L)
        hasPrevious -> seekToPreviousMediaItem()
    }
}

/**
 * Session-facing player: routes "previous" from the notification, Android Auto, Bluetooth and other
 * media controllers through [seekToPreviousWithRestartThreshold], so every surface follows the same
 * setting as the in-app buttons.
 *
 * It also keeps the seek commands available while a newly selected song is still being prepared.
 * ExoPlayer withdraws them until the song's real timeline arrives, which removed the seek-to,
 * rewind and fast-forward actions from the platform session for a moment after every skip. The
 * system media controls lay their buttons out differently without a usable seek bar, so the
 * previous, next and custom buttons jumped sideways and back on each Next/Previous press. A seek
 * made in that moment is applied by ExoPlayer once the song is prepared.
 *
 * Everything else is forwarded unchanged.
 */
@UnstableApi
class PreviousPolicyPlayer(
    player: Player,
    private val thresholdPercent: () -> Int,
) : ForwardingPlayer(player) {
    override fun seekToPrevious() {
        wrappedPlayer.seekToPreviousWithRestartThreshold(thresholdPercent())
    }

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands()
        if (!keepsSeekCommands() || STABLE_SEEK_COMMANDS.all(commands::contains)) return commands
        return commands.buildUpon().addAll(*STABLE_SEEK_COMMANDS).build()
    }

    override fun isCommandAvailable(command: Int): Boolean =
        super.isCommandAvailable(command) || (command in STABLE_SEEK_COMMANDS && keepsSeekCommands())

    /** A song is selected but its timeline is not ready yet; live streams keep ExoPlayer's answer. */
    private fun keepsSeekCommands(): Boolean =
        wrappedPlayer.currentMediaItem != null &&
            !wrappedPlayer.isPlayingAd &&
            !wrappedPlayer.isCurrentMediaItemLive

    private companion object {
        val STABLE_SEEK_COMMANDS =
            intArrayOf(
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
            )
    }
}
