/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.extensions

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Player.REPEAT_MODE_ALL
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.REPEAT_MODE_ONE
import androidx.media3.common.Timeline
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.models.MediaMetadata
import java.util.ArrayDeque

fun Player.togglePlayPause() {
    if (!playWhenReady && playbackState == Player.STATE_IDLE) {
        prepare()
    } else if (playbackState == Player.STATE_ENDED) {
        seekToDefaultPosition()
        playWhenReady = true
        return
    }
    playWhenReady = !playWhenReady
}

fun Player.toggleRepeatMode() {
    repeatMode =
        when (repeatMode) {
            REPEAT_MODE_OFF -> REPEAT_MODE_ALL
            REPEAT_MODE_ALL -> REPEAT_MODE_ONE
            REPEAT_MODE_ONE -> REPEAT_MODE_OFF
            else -> throw IllegalStateException()
        }
}

/**
 * Display-only repeat state for "repeat the current song infinitely". The player itself is in
 * [REPEAT_MODE_ONE] for this and for "repeat once"; MusicService keeps the flag telling them apart.
 */
const val REPEAT_MODE_SONG_INFINITE = 100

/** Icon for a display repeat state (a player repeat mode or [REPEAT_MODE_SONG_INFINITE]). */
@DrawableRes
fun repeatModeIconRes(
    displayRepeatMode: Int,
    repeatOnceIconRes: Int = R.drawable.repeat_one_on,
): Int =
    when (displayRepeatMode) {
        REPEAT_MODE_ONE -> repeatOnceIconRes
        REPEAT_MODE_SONG_INFINITE, REPEAT_MODE_ALL -> R.drawable.repeat_on
        else -> R.drawable.repeat
    }

/** Label for a display repeat state (a player repeat mode or [REPEAT_MODE_SONG_INFINITE]). */
@StringRes
fun repeatModeLabelRes(displayRepeatMode: Int): Int =
    when (displayRepeatMode) {
        REPEAT_MODE_ONE, REPEAT_MODE_SONG_INFINITE -> R.string.repeat_mode_one
        REPEAT_MODE_ALL -> R.string.repeat_mode_all
        else -> R.string.repeat_mode_off
    }

fun Player.getQueueWindows(): List<Timeline.Window> {
    val timeline = currentTimeline
    if (timeline.isEmpty) {
        return emptyList()
    }
    val queue = ArrayDeque<Timeline.Window>()
    val queueSize = timeline.windowCount

    val currentMediaItemIndex: Int = currentMediaItemIndex
    queue.add(timeline.getWindow(currentMediaItemIndex, Timeline.Window()))

    var firstMediaItemIndex = currentMediaItemIndex
    var lastMediaItemIndex = currentMediaItemIndex
    val shuffleModeEnabled = shuffleModeEnabled
    while ((firstMediaItemIndex != C.INDEX_UNSET || lastMediaItemIndex != C.INDEX_UNSET) && queue.size < queueSize) {
        if (lastMediaItemIndex != C.INDEX_UNSET) {
            lastMediaItemIndex =
                timeline.getNextWindowIndex(lastMediaItemIndex, REPEAT_MODE_OFF, shuffleModeEnabled)
            if (lastMediaItemIndex != C.INDEX_UNSET) {
                queue.add(timeline.getWindow(lastMediaItemIndex, Timeline.Window()))
            }
        }
        if (firstMediaItemIndex != C.INDEX_UNSET && queue.size < queueSize) {
            firstMediaItemIndex =
                timeline.getPreviousWindowIndex(
                    firstMediaItemIndex,
                    REPEAT_MODE_OFF,
                    shuffleModeEnabled,
                )
            if (firstMediaItemIndex != C.INDEX_UNSET) {
                queue.addFirst(timeline.getWindow(firstMediaItemIndex, Timeline.Window()))
            }
        }
    }
    return queue.toList()
}

fun Player.getCurrentQueueIndex(): Int {
    if (currentTimeline.isEmpty) {
        return -1
    }
    var index = 0
    var currentMediaItemIndex = currentMediaItemIndex
    while (currentMediaItemIndex != C.INDEX_UNSET) {
        currentMediaItemIndex =
            currentTimeline.getPreviousWindowIndex(
                currentMediaItemIndex,
                REPEAT_MODE_OFF,
                shuffleModeEnabled,
            )
        if (currentMediaItemIndex != C.INDEX_UNSET) {
            index++
        }
    }
    return index
}

val Player.currentMetadata: MediaMetadata?
    get() = currentMediaItem?.metadata

val Player.mediaItems: List<MediaItem>
    get() =
        object : AbstractList<MediaItem>() {
            override val size: Int
                get() = mediaItemCount

            override fun get(index: Int): MediaItem = getMediaItemAt(index)
        }

fun Player.findNextMediaItemById(mediaId: String): MediaItem? {
    for (i in currentMediaItemIndex until mediaItemCount) {
        if (getMediaItemAt(i).mediaId == mediaId) {
            return getMediaItemAt(i)
        }
    }
    return null
}
