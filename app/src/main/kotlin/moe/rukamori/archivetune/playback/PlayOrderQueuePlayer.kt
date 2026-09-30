/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import timber.log.Timber

/**
 * The player the media session publishes to controllers outside the app: Android Auto, the media
 * notification, Bluetooth and any other MediaController / MediaControllerCompat client.
 *
 * Media3 builds the platform session's queue, which Android Auto shows as its "Queue", from the
 * timeline in media-item index order and ignores the shuffle order (androidx/media#1439). Android
 * Auto also resets the queue's scroll position whenever the playback state changes
 * (androidx/media#2192). So with shuffle on, the car listed the songs in an order they do not play
 * in, and the playing song was rarely the one in view.
 *
 * This wrapper publishes the queue the way it actually plays: a few of the items played just before
 * the current one (so the list can be scrolled back), the current item, then the upcoming items in
 * play order, with shuffle and repeat-all applied. Everything else is forwarded unchanged, and
 * index-based commands from controllers (jumping to a queue item, adding, removing, moving or
 * replacing items) are translated back to the wrapped player's own indices.
 *
 * The app keeps using the wrapped player ([queuePlayer]) directly; only session controllers see
 * this view, and MusicService puts it on the session only while a car is connected.
 */
@UnstableApi
class PlayOrderQueuePlayer(
    wrappedPlayer: Player,
) : ForwardingSimpleBasePlayer(wrappedPlayer) {
    /** The wrapped player, whose indices follow the queue's own (unshuffled) order. */
    val queuePlayer: Player
        get() = getPlayer()

    /** Wrapped-player index of each published position, as last published. */
    private var publishedOrder = IntArray(0)

    // The published timeline is reused while nothing it depends on changed, so the base class sees
    // the same instance and does not compare the whole queue on every player event.
    private var cachedSource: Timeline? = null
    private var cachedTimeline: PlayOrderTimeline? = null

    override fun getState(): SimpleBasePlayer.State {
        val state = super.getState()
        val source = state.timeline
        if (source.isEmpty) {
            clearPublishedOrder()
            return state
        }
        val currentIndex =
            state.currentMediaItemIndex.takeIf { it in 0 until source.windowCount } ?: 0
        val published = playOrder(source, currentIndex, state.repeatMode, state.shuffleModeEnabled)
        val order = published.order
        val cached = cachedTimeline
        val timeline =
            if (cached != null && cachedSource === source && cached.hasOrder(order)) {
                cached
            } else {
                PlayOrderTimeline.create(source, order)
                    ?.also {
                        cachedSource = source
                        cachedTimeline = it
                    }
            }
        if (timeline == null) {
            // The wrapped timeline is not in a shape that can be reordered: publish it as it is.
            clearPublishedOrder()
            return state
        }
        // The reordered view is a presentation nicety: should the state it produces ever be rejected,
        // the queue is published as it is instead of failing the session.
        val reordered =
            try {
                state
                    .buildUpon()
                    .setPlaylist(timeline, state.currentTracks, state.currentMetadata)
                    .setCurrentMediaItemIndex(published.currentPosition)
                    .build()
            } catch (error: RuntimeException) {
                Timber.w(error, "Publishing the queue in play order failed; publishing it unchanged")
                null
            }
        if (reordered == null) {
            clearPublishedOrder()
            return state
        }
        publishedOrder = order
        return reordered
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        // Only a seek to a given item carries a meaningful index; the others (next, previous,
        // within the current item, ...) are forwarded as they are and resolved by the wrapped player.
        if (seekCommand != Player.COMMAND_SEEK_TO_MEDIA_ITEM) {
            return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
        val target = queueIndexAt(mediaItemIndex) ?: return done()
        return super.handleSeek(target, positionMs, seekCommand)
    }

    override fun handleAddMediaItems(
        index: Int,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<*> = super.handleAddMediaItems(queueInsertionIndex(index), mediaItems)

    override fun handleRemoveMediaItems(
        fromIndex: Int,
        toIndex: Int,
    ): ListenableFuture<*> {
        val targets = queueIndicesIn(fromIndex, toIndex) ?: return done()
        if (targets.isEmpty()) return done()
        if (targets.isContiguousAscending()) {
            return super.handleRemoveMediaItems(targets.first(), targets.last() + 1)
        }
        targets.sortedDescending().forEach(queuePlayer::removeMediaItem)
        return done()
    }

    override fun handleMoveMediaItems(
        fromIndex: Int,
        toIndex: Int,
        newIndex: Int,
    ): ListenableFuture<*> {
        // Nothing reordered: published positions already are the wrapped player's indices.
        if (publishedOrder.isEmpty()) return super.handleMoveMediaItems(fromIndex, toIndex, newIndex)
        val block = queueIndicesIn(fromIndex, toIndex) ?: return done()
        // A block that is not one run of the wrapped queue (a shuffled stretch) has no single move
        // that reproduces it; reordering play order would mean rewriting the shuffle order.
        if (block.isEmpty() || !block.isContiguousAscending()) return done()
        val first = block.first()
        val count = block.size
        val remaining = publishedOrder.filterIndexed { position, _ -> position !in fromIndex until toIndex }
        // Wrapped-player index of an item once the block has been taken out of the queue.
        fun withoutBlock(index: Int): Int = if (index > first) index - count else index
        val anchor = remaining.getOrNull(newIndex)
        val target =
            when {
                // Moved in front of the item now published at newIndex.
                anchor != null -> withoutBlock(anchor)
                // Moved after the last published item.
                remaining.isNotEmpty() -> withoutBlock(remaining.last()) + 1
                else -> 0
            }
        return super.handleMoveMediaItems(first, first + count, target)
    }

    override fun handleReplaceMediaItems(
        fromIndex: Int,
        toIndex: Int,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<*> {
        val targets = queueIndicesIn(fromIndex, toIndex) ?: return done()
        if (targets.isEmpty()) return handleAddMediaItems(fromIndex, mediaItems)
        if (targets.isContiguousAscending()) {
            return super.handleReplaceMediaItems(targets.first(), targets.last() + 1, mediaItems)
        }
        if (targets.size == mediaItems.size) {
            targets.forEachIndexed { position, target -> queuePlayer.replaceMediaItem(target, mediaItems[position]) }
            return done()
        }
        // Scattered targets and a different number of replacements: remove them, then insert the
        // replacements where the first target was.
        val first = targets.first()
        val insertAt = first - targets.count { it < first }
        targets.sortedDescending().forEach(queuePlayer::removeMediaItem)
        queuePlayer.addMediaItems(insertAt.coerceIn(0, queuePlayer.mediaItemCount), mediaItems)
        return done()
    }

    private fun clearPublishedOrder() {
        publishedOrder = IntArray(0)
        cachedSource = null
        cachedTimeline = null
    }

    /** Wrapped-player index of the item published at [position], or null when there is none. */
    private fun queueIndexAt(position: Int): Int? {
        if (publishedOrder.isEmpty()) {
            // Nothing was reordered: published positions are the wrapped player's indices.
            return position.takeIf { it in 0 until queuePlayer.mediaItemCount }
        }
        return publishedOrder.getOrNull(position)
    }

    /** Wrapped-player indices of the published range, or null if part of it is not published. */
    private fun queueIndicesIn(
        fromIndex: Int,
        toIndex: Int,
    ): List<Int>? = (fromIndex until toIndex).map { position -> queueIndexAt(position) ?: return null }

    /** Wrapped-player index at which items published at [position] have to be inserted. */
    private fun queueInsertionIndex(position: Int): Int {
        val count = queuePlayer.mediaItemCount
        if (publishedOrder.isEmpty()) return position.coerceIn(0, count)
        publishedOrder.getOrNull(position)?.let { return it }
        // After the last published item. With shuffle on the wrapped player places new items in its
        // shuffle order itself, so appending is as close as an index can get.
        return if (queuePlayer.shuffleModeEnabled) count else (publishedOrder.last() + 1).coerceAtMost(count)
    }

    private fun List<Int>.isContiguousAscending(): Boolean = indices.drop(1).all { this[it] == this[it - 1] + 1 }

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    /** Wrapped-player indices in published order, and the published position of the current item. */
    private class PublishedOrder(
        val order: IntArray,
        val currentPosition: Int,
    )

    private companion object {
        /**
         * Most items published. The car and other controllers receive the whole list on every
         * change of song, and nobody scrolls further than this through a queue while driving.
         */
        const val MAX_PUBLISHED_ITEMS = 200

        /**
         * Most already-played items listed above the current one, so the Queue can be scrolled
         * back as well. Android Auto opens the Queue at the top and jumps back there whenever the
         * playback state changes (androidx/media#2192), so this stays small enough for the
         * playing song and the one after it to remain on the first screen of the list.
         */
        const val MAX_HISTORY_ITEMS = 2

        /**
         * Up to [MAX_HISTORY_ITEMS] items played before the current one, the current item, then
         * the items that play after it, all in play order: shuffle order when shuffle is on,
         * wrapping around the queue with repeat-all. Every item is listed at most once, so with
         * repeat-all the upcoming items stop where the listed history begins. Repeat-one plays on
         * through the queue on "next", so it is listed like repeat-off.
         */
        fun playOrder(
            timeline: Timeline,
            currentIndex: Int,
            repeatMode: Int,
            shuffleModeEnabled: Boolean,
        ): PublishedOrder {
            val navigationRepeatMode =
                if (repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            val limit = minOf(timeline.windowCount, MAX_PUBLISHED_ITEMS)
            val listed = BooleanArray(timeline.windowCount)
            listed[currentIndex] = true

            // History never wraps around: only what actually played before the current item in
            // this pass through the queue is listed above it.
            val history = ArrayList<Int>(MAX_HISTORY_ITEMS)
            var previous = timeline.getPreviousWindowIndex(currentIndex, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
            while (previous != C.INDEX_UNSET &&
                !listed[previous] &&
                history.size < MAX_HISTORY_ITEMS &&
                history.size + 1 < limit
            ) {
                history += previous
                listed[previous] = true
                previous = timeline.getPreviousWindowIndex(previous, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
            }
            history.reverse()

            val order = ArrayList<Int>(limit)
            order += history
            order += currentIndex
            var next = timeline.getNextWindowIndex(currentIndex, navigationRepeatMode, shuffleModeEnabled)
            while (next != C.INDEX_UNSET && !listed[next] && order.size < limit) {
                order += next
                listed[next] = true
                next = timeline.getNextWindowIndex(next, navigationRepeatMode, shuffleModeEnabled)
            }
            return PublishedOrder(order.toIntArray(), currentPosition = history.size)
        }
    }
}

/**
 * [source] with its windows (and their periods) listed in [windowOrder]; windows not in the order
 * are left out. Window and period uids are those of [source], so items keep their identity when the
 * order changes.
 */
@UnstableApi
private class PlayOrderTimeline private constructor(
    private val source: Timeline,
    private val windowOrder: IntArray,
    private val firstPeriodIndexByWindow: IntArray,
    private val lastPeriodIndexByWindow: IntArray,
    private val sourcePeriodIndexByPeriod: IntArray,
    private val windowIndexByPeriod: IntArray,
    private val periodIndexBySourcePeriod: IntArray,
) : Timeline() {
    fun hasOrder(order: IntArray): Boolean = windowOrder.contentEquals(order)

    override fun getWindowCount(): Int = windowOrder.size

    override fun getWindow(
        windowIndex: Int,
        window: Timeline.Window,
        defaultPositionProjectionUs: Long,
    ): Timeline.Window {
        source.getWindow(windowOrder[windowIndex], window, defaultPositionProjectionUs)
        window.firstPeriodIndex = firstPeriodIndexByWindow[windowIndex]
        window.lastPeriodIndex = lastPeriodIndexByWindow[windowIndex]
        return window
    }

    override fun getPeriodCount(): Int = sourcePeriodIndexByPeriod.size

    override fun getPeriod(
        periodIndex: Int,
        period: Timeline.Period,
        setIds: Boolean,
    ): Timeline.Period {
        source.getPeriod(sourcePeriodIndexByPeriod[periodIndex], period, setIds)
        period.windowIndex = windowIndexByPeriod[periodIndex]
        return period
    }

    override fun getIndexOfPeriod(uid: Any): Int {
        val sourceIndex = source.getIndexOfPeriod(uid)
        if (sourceIndex !in periodIndexBySourcePeriod.indices) return C.INDEX_UNSET
        return periodIndexBySourcePeriod[sourceIndex]
    }

    override fun getUidOfPeriod(periodIndex: Int): Any = source.getUidOfPeriod(sourcePeriodIndexByPeriod[periodIndex])

    companion object {
        /** The reordered timeline, or null if [source] has a window without a valid period range. */
        fun create(
            source: Timeline,
            windowOrder: IntArray,
        ): PlayOrderTimeline? {
            val window = Timeline.Window()
            val sourcePeriodCount = source.periodCount
            var periodCount = 0
            for (sourceWindow in windowOrder) {
                source.getWindow(sourceWindow, window)
                if (window.firstPeriodIndex < 0 ||
                    window.lastPeriodIndex < window.firstPeriodIndex ||
                    window.lastPeriodIndex >= sourcePeriodCount
                ) {
                    return null
                }
                periodCount += window.lastPeriodIndex - window.firstPeriodIndex + 1
            }
            val firstPeriodIndexByWindow = IntArray(windowOrder.size)
            val lastPeriodIndexByWindow = IntArray(windowOrder.size)
            val sourcePeriodIndexByPeriod = IntArray(periodCount)
            val windowIndexByPeriod = IntArray(periodCount)
            val periodIndexBySourcePeriod = IntArray(sourcePeriodCount) { C.INDEX_UNSET }
            var periodIndex = 0
            windowOrder.forEachIndexed { windowIndex, sourceWindow ->
                source.getWindow(sourceWindow, window)
                firstPeriodIndexByWindow[windowIndex] = periodIndex
                for (sourcePeriod in window.firstPeriodIndex..window.lastPeriodIndex) {
                    sourcePeriodIndexByPeriod[periodIndex] = sourcePeriod
                    windowIndexByPeriod[periodIndex] = windowIndex
                    periodIndexBySourcePeriod[sourcePeriod] = periodIndex
                    periodIndex++
                }
                lastPeriodIndexByWindow[windowIndex] = periodIndex - 1
            }
            return PlayOrderTimeline(
                source = source,
                windowOrder = windowOrder,
                firstPeriodIndexByWindow = firstPeriodIndexByWindow,
                lastPeriodIndexByWindow = lastPeriodIndexByWindow,
                sourcePeriodIndexByPeriod = sourcePeriodIndexByPeriod,
                windowIndexByPeriod = windowIndexByPeriod,
                periodIndexBySourcePeriod = periodIndexBySourcePeriod,
            )
        }
    }
}
