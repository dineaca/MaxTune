/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.stream

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.WorkerThread
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.guava.future
import moe.rukamori.archivetune.constants.InnerTubeCookieKey
import moe.rukamori.archivetune.constants.VisitorDataKey
import moe.rukamori.archivetune.innertube.PlaybackAuthState
import moe.rukamori.archivetune.innertube.utils.hasYouTubeLoginCookie
import moe.rukamori.archivetune.utils.YTPlayerUtils
import moe.rukamori.archivetune.utils.dataStore
import timber.log.Timber
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

@Singleton
class ResolveAudioStreamUseCase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val youtubeiRepository: YoutubeiStreamRepository,
        private val moduleAudio: moe.rukamori.archivetune.modules.ResolveModuleAudioUseCase,
    ) {
        private data class CacheKey(
            val mediaId: String,
            val quality: String,
            val networkMetered: Boolean,
            val purpose: StreamPurpose,
            val authFingerprint: String,
            val pinnedFormatId: Int?,
            val requiresSongMetadata: Boolean,
        )

        private data class InFlightKey(
            val cacheKey: CacheKey,
            val priority: StreamResolutionPriority,
        )

        private class InFlightResolution(
            val deferred: Deferred<ResolvedAudioStream>,
            var playbackOwners: Int = 0,
            var preloadOwners: Int = 0,
        )

        private sealed interface ResolutionLease {
            data class Cached(val stream: ResolvedAudioStream) : ResolutionLease

            data class Active(
                val key: InFlightKey,
                val resolution: InFlightResolution,
            ) : ResolutionLease
        }

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val cache = ConcurrentHashMap<CacheKey, ResolvedAudioStream>()
        private val inFlightLock = Any()
        private val inFlight = mutableMapOf<InFlightKey, InFlightResolution>()

        suspend operator fun invoke(request: AudioStreamRequest): ResolvedAudioStream =
            resolve(request, StreamResolutionConsumer.FOREGROUND)

        suspend fun preload(request: AudioStreamRequest) {
            resolve(request, StreamResolutionConsumer.BACKGROUND)
        }

        private suspend fun resolve(
            request: AudioStreamRequest,
            consumer: StreamResolutionConsumer,
        ): ResolvedAudioStream {
            if (request.allowModules && request.pinnedFormatId == null) {
                moduleAudio.resolve(request.mediaId, request.moduleMetadata)?.let { return it.toResolvedAudioStream() }
            }
            val key = request.cacheKey()
            val priority = request.resolutionPriority(consumer)
            val lease = acquireResolution(key, request, consumer, priority)
            if (lease is ResolutionLease.Cached) return lease.stream

            val activeLease = lease as ResolutionLease.Active
            val resolution = activeLease.resolution
            return try {
                resolution.deferred.start()
                resolution.deferred.await()
            } finally {
                releaseResolution(activeLease.key, resolution, consumer)
            }
        }

        private fun acquireResolution(
            key: CacheKey,
            request: AudioStreamRequest,
            consumer: StreamResolutionConsumer,
            priority: StreamResolutionPriority,
        ): ResolutionLease {
            var preloadsToCancel: List<Deferred<ResolvedAudioStream>> = emptyList()
            val lease =
                synchronized(inFlightLock) {
                    cache[key]?.let { cached ->
                        if (isFresh(cached)) return@synchronized ResolutionLease.Cached(cached)
                        cache.remove(key, cached)
                    }

                    val requestedInFlightKey = InFlightKey(key, priority)
                    val alternateInFlightKey =
                        InFlightKey(
                            cacheKey = key,
                            priority =
                                when (priority) {
                                    StreamResolutionPriority.FOREGROUND -> StreamResolutionPriority.BACKGROUND
                                    StreamResolutionPriority.BACKGROUND -> StreamResolutionPriority.FOREGROUND
                                },
                        )
                    val reusableInFlightKey =
                        requestedInFlightKey.takeIf(inFlight::containsKey)
                            ?: alternateInFlightKey.takeIf(inFlight::containsKey)
                    if (reusableInFlightKey != null) {
                        inFlight[reusableInFlightKey]?.let { resolution ->
                            resolution.addOwner(consumer)
                            return@synchronized ResolutionLease.Active(reusableInFlightKey, resolution)
                        }
                    }

                    if (priority == StreamResolutionPriority.FOREGROUND) {
                        val obsoletePreloads =
                            inFlight.entries
                                .filter { (inFlightKey, resolution) ->
                                    inFlightKey.priority == StreamResolutionPriority.BACKGROUND &&
                                        resolution.hasOnlyPreloadOwners() &&
                                        !resolution.deferred.isCompleted
                                }.map { (inFlightKey, resolution) -> inFlightKey to resolution }
                        preloadsToCancel =
                            obsoletePreloads.mapNotNull { (inFlightKey, resolution) ->
                                if (inFlight.remove(inFlightKey, resolution)) {
                                    resolution.deferred
                                } else {
                                    null
                                }
                            }
                    }

                    lateinit var resolution: InFlightResolution
                    val deferred =
                        scope.async(start = CoroutineStart.LAZY) {
                            val resolved =
                                resolveUncached(
                                    request = request,
                                    priority = priority,
                                )
                            val resolutionContext = coroutineContext
                            resolutionContext.ensureActive()
                            synchronized(inFlightLock) {
                                resolutionContext.ensureActive()
                                if (
                                    inFlight[requestedInFlightKey] !== resolution ||
                                    !resolution.hasOwners()
                                ) {
                                    throw CancellationException(
                                        "Audio stream resolution no longer has active consumers",
                                    )
                                }
                                storeResolvedStream(key, resolved)
                            }
                            resolved
                        }

                    resolution = InFlightResolution(deferred)
                    resolution.addOwner(consumer)
                    deferred.invokeOnCompletion {
                        synchronized(inFlightLock) {
                            if (inFlight[requestedInFlightKey] === resolution) {
                                inFlight.remove(requestedInFlightKey)
                            }
                        }
                    }
                    inFlight[requestedInFlightKey] = resolution
                    ResolutionLease.Active(requestedInFlightKey, resolution)
                }
            preloadsToCancel.forEach { deferred -> deferred.cancel() }
            return lease
        }

        private fun releaseResolution(
            key: InFlightKey,
            resolution: InFlightResolution,
            consumer: StreamResolutionConsumer,
        ) {
            val deferredToCancel =
                synchronized(inFlightLock) {
                    resolution.removeOwner(consumer)
                    if (
                        resolution.playbackOwners == 0 &&
                        resolution.preloadOwners == 0 &&
                        !resolution.deferred.isCompleted &&
                        inFlight[key] === resolution
                    ) {
                        inFlight.remove(key)
                        resolution.deferred
                    } else {
                        null
                    }
                }
            deferredToCancel?.cancel()
        }

        private fun InFlightResolution.addOwner(consumer: StreamResolutionConsumer) {
            when (consumer) {
                StreamResolutionConsumer.FOREGROUND -> playbackOwners += 1
                StreamResolutionConsumer.BACKGROUND -> preloadOwners += 1
            }
        }

        private fun InFlightResolution.hasOwners(): Boolean =
            playbackOwners > 0 || preloadOwners > 0

        private fun InFlightResolution.hasOnlyPreloadOwners(): Boolean =
            playbackOwners == 0 && preloadOwners > 0

        private fun InFlightResolution.removeOwner(consumer: StreamResolutionConsumer) {
            when (consumer) {
                StreamResolutionConsumer.FOREGROUND -> playbackOwners -= 1
                StreamResolutionConsumer.BACKGROUND -> preloadOwners -= 1
            }
        }

        @WorkerThread
        fun resolveBlocking(
            request: AudioStreamRequest,
            consumer: StreamResolutionConsumer = StreamResolutionConsumer.FOREGROUND,
        ): ResolvedAudioStream {
            check(Looper.myLooper() != Looper.getMainLooper())
            val timeoutSeconds =
                if (request.purpose == StreamPurpose.DOWNLOAD) {
                    DOWNLOAD_RESOLUTION_TIMEOUT_SECONDS
                } else {
                    PLAYBACK_RESOLUTION_TIMEOUT_SECONDS
                }
            val startedAt = SystemClock.elapsedRealtime()
            Timber.tag(TAG).d(
                "Resolving mediaId=%s purpose=%s watchdogSeconds=%d",
                request.mediaId,
                request.purpose,
                timeoutSeconds,
            )
            val future = scope.future { resolve(request, consumer) }
            return try {
                future.get(timeoutSeconds, TimeUnit.SECONDS).also {
                    Timber.tag(TAG).d("Resolution delivered elapsedMs=%d", SystemClock.elapsedRealtime() - startedAt)
                }
            } catch (throwable: TimeoutException) {
                future.cancel(true)
                Timber.tag(TAG).w("Resolution watchdog expired elapsedMs=%d", SystemClock.elapsedRealtime() - startedAt)
                throw SocketTimeoutException(
                    "Audio stream resolution timed out after $timeoutSeconds seconds",
                ).apply { initCause(throwable) }
            } catch (throwable: InterruptedException) {
                future.cancel(true)
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Audio stream resolution interrupted").apply {
                    initCause(throwable)
                }
            } catch (throwable: ExecutionException) {
                future.cancel(true)
                val cause = throwable.cause ?: throwable
                if (cause is CancellationException && request.purpose == StreamPurpose.DOWNLOAD) {
                    throw InterruptedIOException("Download stream resolution was invalidated").apply {
                        initCause(cause)
                    }
                }
                throw cause
            } catch (throwable: CancellationException) {
                future.cancel(true)
                if (request.purpose == StreamPurpose.DOWNLOAD) {
                    throw InterruptedIOException("Download stream resolution was cancelled").apply {
                        initCause(throwable)
                    }
                }
                throw throwable
            } catch (throwable: Throwable) {
                future.cancel(true)
                throw throwable
            }
        }

        fun invalidate(mediaId: String, purpose: StreamPurpose? = null) {
            val deferredsToCancel =
                synchronized(inFlightLock) {
                    cache.keys.removeIf { it.mediaId == mediaId && (purpose == null || it.purpose == purpose) }
                    inFlight.keys
                        .filter {
                            it.cacheKey.mediaId == mediaId &&
                                (purpose == null || it.cacheKey.purpose == purpose)
                        }
                        .mapNotNull { inFlight.remove(it)?.deferred }
                }
            deferredsToCancel.forEach { it.cancel() }
        }

        fun invalidateUrl(url: String) {
            cache.entries.removeIf { it.value.url == url }
        }

        /**
         * Reports that googlevideo answered [url] with [httpStatus]. Drops every cached resolution
         * of [mediaId] and lets the repository steer the next resolution away from a client whose
         * streams are being refused.
         */
        fun reportStreamRejected(
            mediaId: String,
            url: String,
            httpStatus: Int,
        ) {
            youtubeiRepository.reportStreamRejected(mediaId, url, httpStatus)
            invalidateUrl(url)
            invalidate(mediaId)
        }

        fun peek(request: AudioStreamRequest): ResolvedAudioStream? {
            if (request.allowModules && request.pinnedFormatId == null && moduleAudio.enabled()) {
                return moduleAudio.peek(request.mediaId, request.moduleMetadata)?.toResolvedAudioStream()
            }
            val key = request.cacheKey()
            val resolved = cache[key] ?: return null
            if (isFresh(resolved)) return resolved
            cache.remove(key, resolved)
            return null
        }

        fun clear() {
            val deferredsToCancel =
                synchronized(inFlightLock) {
                    cache.clear()
                    inFlight.values.map(InFlightResolution::deferred).also { inFlight.clear() }
                }
            deferredsToCancel.forEach { it.cancel() }
        }

        private suspend fun resolveUncached(
            request: AudioStreamRequest,
            priority: StreamResolutionPriority,
        ): ResolvedAudioStream {
            val resolvedAuthState =
                if (request.authState.hasLoginCookie) {
                    YTPlayerUtils.ensureYoutubeiPoTokensForPlayback(
                        videoId = request.mediaId,
                        authState = request.authState,
                    )
                } else {
                    // Logged out, the visitor ID is the whole identity of the player request, and
                    // YouTube refuses nearly every track that arrives without one.
                    YTPlayerUtils
                        .ensureLoggedOutVisitorData(request.mediaId, request.authState)
                        .also { persistLoggedOutVisitorData(request.authState, it) }
                }
            return try {
                youtubeiRepository.resolve(
                    request = request.copy(authState = resolvedAuthState),
                    priority = priority,
                )
            } catch (failure: Exception) {
                coroutineContext.ensureActive()
                if (!request.authState.hasLoginCookie) {
                    // "Sign in to confirm you're not a bot": YouTube no longer accepts this visitor
                    // ID. A new one is requested and the track is resolved once more. Other login
                    // demands (age-restricted or private tracks) are not caused by the ID.
                    if (failure !is YTPlayerUtils.BotDetectionPlaybackException) throw failure
                    val refreshedAuthState =
                        YTPlayerUtils.ensureLoggedOutVisitorData(
                            videoId = request.mediaId,
                            authState = resolvedAuthState,
                            rejected = true,
                        )
                    if (refreshedAuthState.hasLoginCookie ||
                        refreshedAuthState.visitorData == resolvedAuthState.visitorData
                    ) {
                        throw failure
                    }
                    Timber.tag(TAG).i("Retrying logged-out playback of %s with a new visitor ID", request.mediaId)
                    persistLoggedOutVisitorData(resolvedAuthState, refreshedAuthState)
                    return youtubeiRepository.resolve(
                        request = request.copy(authState = refreshedAuthState),
                        priority = priority,
                    )
                }
                if (failure !is YTPlayerUtils.LoginRequiredForPlaybackException &&
                    failure !is YTPlayerUtils.BotDetectionPlaybackException
                ) {
                    throw failure
                }
                Timber.tag(TAG).i("Refreshing authenticated playback session for %s", request.mediaId)
                youtubeiRepository.invalidateSessions()
                val refreshedAuthState =
                    YTPlayerUtils.ensureYoutubeiPoTokensForPlayback(
                        videoId = request.mediaId,
                        authState = request.authState,
                        forceRefresh = true,
                    )
                youtubeiRepository.resolve(
                    request = request.copy(authState = refreshedAuthState),
                    priority = priority,
                )
            }
        }

        /**
         * Saves a visitor ID obtained during logged-out resolution, so the next app start does not
         * begin with the missing or refused one again. Nothing is written once an account is logged
         * in: its visitor ID belongs to the login.
         */
        private suspend fun persistLoggedOutVisitorData(
            previous: PlaybackAuthState,
            current: PlaybackAuthState,
        ) {
            val visitorData = current.visitorData?.takeIf { it.isNotBlank() } ?: return
            if (current.hasLoginCookie || visitorData == previous.visitorData) return
            try {
                context.dataStore.edit { preferences ->
                    if (hasYouTubeLoginCookie(preferences[InnerTubeCookieKey])) return@edit
                    preferences[VisitorDataKey] = visitorData
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Timber.tag(TAG).w(failure, "Could not save the logged-out visitor ID")
            }
        }

        private fun AudioStreamRequest.resolutionPriority(
            consumer: StreamResolutionConsumer,
        ): StreamResolutionPriority =
            if (consumer == StreamResolutionConsumer.FOREGROUND && purpose == StreamPurpose.PLAYBACK) {
                StreamResolutionPriority.FOREGROUND
            } else {
                StreamResolutionPriority.BACKGROUND
            }

        private fun AudioStreamRequest.cacheKey(): CacheKey =
            CacheKey(
                mediaId = mediaId,
                quality = quality.name,
                networkMetered = networkMetered,
                purpose = purpose,
                authFingerprint = authState.streamCacheFingerprint,
                pinnedFormatId = pinnedFormatId,
                requiresSongMetadata = requiresSongMetadata,
            )

        private fun storeResolvedStream(
            key: CacheKey,
            resolved: ResolvedAudioStream,
        ) {
            putResolvedStream(key, resolved)
            if (resolved.source == StreamSource.YOUTUBEI) {
                val alternatePurpose =
                    when (key.purpose) {
                        StreamPurpose.PLAYBACK -> StreamPurpose.DOWNLOAD
                        StreamPurpose.DOWNLOAD -> StreamPurpose.PLAYBACK
                    }
                putResolvedStream(
                    key.copy(
                        purpose = alternatePurpose,
                        requiresSongMetadata = false,
                    ),
                    resolved,
                )
            }
            Timber.tag(TAG).d(
                "Resolved %s via %s (%s)",
                key.mediaId,
                resolved.source,
                resolved.runtimeVersion ?: "native",
            )
            if (cache.size <= MAX_CACHE_ENTRIES) return
            cache.entries.removeIf { !isFresh(it.value) }
            val excess = cache.size - MAX_CACHE_ENTRIES
            if (excess <= 0) return
            cache.entries
                .sortedBy { it.value.expiresAtMs }
                .take(excess)
                .forEach { entry -> cache.remove(entry.key, entry.value) }
        }

        private fun putResolvedStream(
            key: CacheKey,
            resolved: ResolvedAudioStream,
        ) {
            cache[key] = resolved
            cache[
                key.copy(
                    authFingerprint = resolved.authFingerprint,
                ),
            ] = resolved
            // Once bytes land on disk, playback pins this format. Reuse its URL and headers
            // without crossing quality, purpose, metadata or authenticated-session boundaries.
            if (resolved.formatId > 0 && (key.pinnedFormatId == null || key.pinnedFormatId == resolved.formatId)) {
                cache[key.copy(pinnedFormatId = resolved.formatId)] = resolved
                cache[key.copy(authFingerprint = resolved.authFingerprint, pinnedFormatId = resolved.formatId)] = resolved
            }
        }

        private fun isFresh(stream: ResolvedAudioStream): Boolean =
            stream.expiresAtMs > System.currentTimeMillis() + STREAM_EXPIRY_SAFETY_MS

        private companion object {
            const val TAG = "AudioStreamResolver"
            const val STREAM_EXPIRY_SAFETY_MS = 60_000L
            const val MAX_CACHE_ENTRIES = 256
            const val PLAYBACK_RESOLUTION_TIMEOUT_SECONDS = 45L
            const val DOWNLOAD_RESOLUTION_TIMEOUT_SECONDS = 180L
        }
    }
