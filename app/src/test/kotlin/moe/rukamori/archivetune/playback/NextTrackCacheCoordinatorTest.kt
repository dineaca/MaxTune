/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class NextTrackCacheCoordinatorTest {
    @Test
    fun alreadyCompleteTargetDoesNotCreateWriter() = runBlocking {
        withTimeout(5_000L) {
            val checkedIds = mutableListOf<String>()
            val coordinator = NextTrackCacheCoordinator(
                scope = this,
                isFullyCached = { checkedIds += it; true },
                createWriter = { error("A complete cache must not create a writer") },
            )

            coordinator.reconcile("next-cache-key")
            coroutineContext.job.children.toList().joinAll()

            assertEquals(listOf("next-cache-key"), checkedIds)
        }
    }

    @Test
    fun writerReturnIsNotCompletionAndIncompleteWriteIsRetried() = runBlocking {
        withTimeout(10_000L) {
            val writes = AtomicInteger()
            val writerIds = mutableListOf<String>()
            var completionChecks = 0
            val coordinator = NextTrackCacheCoordinator(
                scope = this,
                isFullyCached = {
                    completionChecks++
                    writes.get() == 2
                },
                createWriter = { id ->
                    writerIds += id
                    writer { writes.incrementAndGet() }
                },
            )

            coordinator.reconcile("next-cache-key")
            coroutineContext.job.children.toList().joinAll()

            assertEquals(listOf("next-cache-key", "next-cache-key"), writerIds)
            assertEquals(2, writes.get())
            assertEquals(4, completionChecks)

            // Reconciliation after success must inspect the cache, not fetch the song again.
            coordinator.reconcile("next-cache-key")
            coroutineContext.job.children.toList().joinAll()
            assertEquals(2, writes.get())
            assertEquals(5, completionChecks)
        }
    }

    @Test
    fun replacingTargetInterruptsOldWriterWithoutCancellingNewTarget() = runBlocking {
        withTimeout(5_000L) {
            val oldStarted = CompletableDeferred<Unit>()
            val oldStopped = CompletableDeferred<Unit>()
            val neverReleased = CountDownLatch(1)
            val cancellations = AtomicInteger()
            val writes = AtomicInteger()
            val writerIds = mutableListOf<String>()
            val coordinator = NextTrackCacheCoordinator(
                scope = this,
                isFullyCached = { it == "following" && writes.get() == 1 },
                createWriter = { id ->
                    writerIds += id
                    if (id == "next") {
                        object : NextTrackCacheWriter {
                            override fun cache() {
                                oldStarted.complete(Unit)
                                try {
                                    neverReleased.await()
                                } finally {
                                    oldStopped.complete(Unit)
                                }
                            }

                            override fun cancel() {
                                cancellations.incrementAndGet()
                            }
                        }
                    } else {
                        writer { writes.incrementAndGet() }
                    }
                },
            )

            coordinator.reconcile("next")
            oldStarted.await()
            coordinator.reconcile("next")
            assertEquals(listOf("next"), writerIds)

            // The old next item became current; prefetch now belongs to the following item.
            coordinator.reconcile("following")
            oldStopped.await()
            coroutineContext.job.children.toList().joinAll()

            assertEquals(listOf("next", "following"), writerIds)
            assertEquals(1, cancellations.get())
            assertEquals(1, writes.get())
            assertTrue(oldStopped.isCompleted)
        }
    }

    @Test
    fun bufferingKeepsRunningTargetButDoesNotStartNewOne() = runBlocking {
        withTimeout(5_000L) {
            val started = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val writerIds = mutableListOf<String>()
            val coordinator = NextTrackCacheCoordinator(
                scope = this,
                isFullyCached = { false },
                createWriter = { id ->
                    writerIds += id
                    object : NextTrackCacheWriter {
                        override fun cache() {
                            started.complete(Unit)
                            release.await()
                        }

                        override fun cancel() = release.countDown()
                    }
                },
            )

            // Not ready yet: nothing may start.
            coordinator.reconcile("next", startAllowed = false)
            assertTrue(coroutineContext.job.children.toList().isEmpty())

            coordinator.reconcile("next")
            started.await()
            // Transient buffering of the current song keeps the running target.
            coordinator.reconcile("next", startAllowed = false)
            assertEquals(listOf("next"), writerIds)

            // A different target while buffering stops the old writer and waits for readiness.
            coordinator.reconcile("following", startAllowed = false)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("next"), writerIds)
        }
    }

    @Test
    fun policyUsesQueueNextIndexAndRejectsSameCacheIdentity() {
        val input = policyInput()
        assertEquals(2, resolveNextTrackCacheIndex(input))
        assertNull(resolveNextTrackCacheIndex(input.copy(nextMediaId = input.currentMediaId)))
        assertNull(resolveNextTrackCacheIndex(input.copy(nextMediaId = " ")))
        assertNull(resolveNextTrackCacheIndex(input.copy(nextMediaId = null)))
        assertNull(resolveNextTrackCacheIndex(input.copy(nextIndex = input.currentIndex)))
        assertNull(resolveNextTrackCacheIndex(input.copy(nextIndex = C.INDEX_UNSET)))
        assertNull(resolveNextTrackCacheIndex(input.copy(nextIndex = input.mediaItemCount)))
    }

    @Test
    fun policyRejectsDisabledOfflineLowDataCastLocalAndRepeatOneTargets() {
        val input = policyInput()
        val excluded = listOf(
            input.copy(enabled = false),
            input.copy(maxCacheSizeMb = 0),
            input.copy(networkConnected = false),
            input.copy(lowDataModeActive = true),
            input.copy(castConnected = true),
            input.copy(nextIsLocal = true),
            input.copy(repeatMode = Player.REPEAT_MODE_ONE),
        )
        excluded.forEach { assertNull(resolveNextTrackCacheIndex(it)) }
    }

    private fun writer(write: () -> Unit) = object : NextTrackCacheWriter {
        override fun cache() = write()

        override fun cancel() = Unit
    }

    private fun policyInput() = NextTrackCachePolicyInput(
        enabled = true,
        maxCacheSizeMb = 1024,
        networkConnected = true,
        lowDataModeActive = false,
        castConnected = false,
        repeatMode = Player.REPEAT_MODE_OFF,
        currentIndex = 0,
        nextIndex = 2,
        mediaItemCount = 3,
        currentMediaId = "current-cache-key",
        nextMediaId = "next-cache-key",
        nextIsLocal = false,
    )
}
