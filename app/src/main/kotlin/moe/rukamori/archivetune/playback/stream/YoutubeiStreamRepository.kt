/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.stream

import android.content.Context
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.innertube.NetworkGatekeeper
import moe.rukamori.archivetune.innertube.PlaybackAuthState
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.utils.hasCompleteYouTubeLoginCookies
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiAudioQuality
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiException
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiFailureKind
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiNetworkConfiguration
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiResolutionPriority
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiResolvedStream
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiResolver
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiStreamRequest
import moe.rukamori.archivetune.utils.YTPlayerUtils
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import timber.log.Timber
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class YoutubeiStreamRepository
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : AudioStreamRepository {
        private val resolver =
            YoutubeiResolver(
                context = context,
                diagnostics = { message -> Timber.tag("YoutubeiResolver").d(message) },
            ) {
                YoutubeiNetworkConfiguration(
                    proxy = YouTube.proxy,
                    proxyUsername = YouTube.proxyUsername,
                    proxyPassword = YouTube.proxyPassword,
                    dns = if (YouTube.proxy == null) playbackAddressFamilyDns(context, YouTube.dns) else YouTube.dns,
                    interceptors = listOf(NetworkGatekeeper),
                    networkIdentity = playbackNetworkIdentity(context),
                )
            }

        // Media ids whose WEB_REMIX stream googlevideo rejected. The bundle then resolves them
        // through WEB_CREATOR, whose streams are served, instead of repeating the rejected client.
        private val musicClientRejectedMediaIds = ConcurrentHashMap.newKeySet<String>()
        private val musicClientRejections = AtomicInteger(0)

        @Volatile
        private var musicClientDisabledUntilElapsedMs = 0L

        // Media ids whose WEB_CREATOR stream googlevideo rejected, mapped to the elapsed time until
        // which they are resolved through the logged-out clients. A rejection is reported either by
        // the player (a 403 while streaming) or by the bundle (its probe of the stream failed and a
        // fallback client served it). Retrying WEB_CREATOR reuses the same cached PO token, so a
        // refused track would be refused again.
        private val authenticatedClientRejectedUntil = ConcurrentHashMap<String, Long>()

        @Volatile
        private var authenticatedClientDisabledUntilElapsedMs = 0L

        /**
         * Records that googlevideo refused a resolved stream URL. Only a 403 is acted on:
         * - on a WEB_REMIX URL that client is skipped for [mediaId] from now on, and for every track
         *   for a cool-down period once rejections repeat, so playback and downloads fall back to the
         *   standard client instead of retrying a stream that is refused every time;
         * - on a WEB_CREATOR URL [mediaId] is resolved through the logged-out clients for a
         *   cool-down period (and through the account with a fresh PO token if those cannot serve
         *   it), and so is every track once two different tracks are refused within that period.
         */
        fun reportStreamRejected(
            mediaId: String,
            url: String,
            httpStatus: Int,
        ) {
            if (httpStatus != HTTP_FORBIDDEN) return
            val client = url.toHttpUrlOrNull()?.queryParameter("c") ?: return
            when {
                client.equals(MUSIC_CLIENT_URL_NAME, ignoreCase = true) -> reportMusicClientRejected(mediaId)
                client.equals(AUTHENTICATED_CLIENT_URL_NAME, ignoreCase = true) ->
                    reportAuthenticatedClientRejected(mediaId)
            }
        }

        private fun reportMusicClientRejected(mediaId: String) {
            if (musicClientRejectedMediaIds.size >= MAX_TRACKED_REJECTED_MEDIA_IDS) {
                musicClientRejectedMediaIds.clear()
            }
            musicClientRejectedMediaIds += mediaId
            if (musicClientRejections.incrementAndGet() >= MUSIC_CLIENT_REJECTION_LIMIT) {
                musicClientRejections.set(0)
                musicClientDisabledUntilElapsedMs =
                    SystemClock.elapsedRealtime() + MUSIC_CLIENT_COOL_DOWN_MILLIS
                Timber.tag("YoutubeiResolver").w(
                    "WEB_REMIX streams are being rejected; using WEB_CREATOR for the next %d min",
                    MUSIC_CLIENT_COOL_DOWN_MILLIS / 60_000L,
                )
            }
        }

        private fun reportAuthenticatedClientRejected(mediaId: String) {
            val now = SystemClock.elapsedRealtime()
            authenticatedClientRejectedUntil.entries.removeIf { it.value <= now }
            if (authenticatedClientRejectedUntil.size >= MAX_TRACKED_REJECTED_MEDIA_IDS) {
                authenticatedClientRejectedUntil.clear()
            }
            authenticatedClientRejectedUntil[mediaId] = now + AUTHENTICATED_CLIENT_COOL_DOWN_MILLIS
            Timber.tag("YoutubeiResolver").w(
                "WEB_CREATOR stream of %s was rejected; resolving it through the logged-out clients",
                mediaId,
            )
            // Distinct tracks refused within the cool-down window: the account stream itself is
            // being refused, not one track, so every track skips it for a while.
            if (authenticatedClientRejectedUntil.size >= AUTHENTICATED_CLIENT_REJECTION_LIMIT &&
                now >= authenticatedClientDisabledUntilElapsedMs
            ) {
                authenticatedClientDisabledUntilElapsedMs = now + AUTHENTICATED_CLIENT_COOL_DOWN_MILLIS
                Timber.tag("YoutubeiResolver").w(
                    "WEB_CREATOR streams are being rejected; using the logged-out clients for the next %d min",
                    AUTHENTICATED_CLIENT_COOL_DOWN_MILLIS / 60_000L,
                )
            }
        }

        private fun shouldAvoidMusicClient(mediaId: String): Boolean =
            mediaId in musicClientRejectedMediaIds ||
                SystemClock.elapsedRealtime() < musicClientDisabledUntilElapsedMs

        private fun isAuthenticatedClientRejected(mediaId: String): Boolean {
            val until = authenticatedClientRejectedUntil[mediaId] ?: return false
            if (SystemClock.elapsedRealtime() < until) return true
            authenticatedClientRejectedUntil.remove(mediaId, until)
            return false
        }

        private fun shouldAvoidAuthenticatedClient(mediaId: String): Boolean =
            isAuthenticatedClientRejected(mediaId) ||
                SystemClock.elapsedRealtime() < authenticatedClientDisabledUntilElapsedMs

        override suspend fun resolve(request: AudioStreamRequest): ResolvedAudioStream =
            resolve(
                request = request,
                priority =
                    when (request.purpose) {
                        StreamPurpose.PLAYBACK -> StreamResolutionPriority.FOREGROUND
                        StreamPurpose.DOWNLOAD -> StreamResolutionPriority.BACKGROUND
                    },
            )

        internal suspend fun resolve(
            request: AudioStreamRequest,
            priority: StreamResolutionPriority,
        ): ResolvedAudioStream {
            val authState = request.authState
            if (authState.hasLoginCookie && !hasCompleteYouTubeLoginCookies(authState.cookie)) {
                throw YTPlayerUtils.InvalidPlaybackLoginContextException(
                    videoId = request.mediaId,
                    targetUrl = request.mediaUrl,
                    cause = IllegalStateException("YouTube login cookies are incomplete"),
                )
            }

            if (!authState.hasLoginCookie || !shouldAvoidAuthenticatedClient(request.mediaId)) {
                try {
                    return resolveWithAccount(request, authState, priority)
                } catch (failure: YoutubeiException) {
                    if (!authState.hasLoginCookie || !failure.isRejectedStream()) throw failure
                    // googlevideo refused the WEB_CREATOR stream and none of the logged-out
                    // clients was served either: their URLs carry no PO token, so googlevideo
                    // stops them after the first megabyte. The refused URL carried the PO token
                    // cached for this track, so the account is retried once with a fresh one.
                    // The client is not marked rejected here: a stale token is not a refusal
                    // of the client, and the logged-out clients could not have served it.
                    Timber.tag("YoutubeiResolver").w(
                        "WEB_CREATOR stream of %s was rejected and no fallback client was served; retrying with a fresh PO token",
                        request.mediaId,
                    )
                    // Only the token-carrying clients are retried: the fallback clients were just
                    // tried without a PO token, and repeating them would double the resolution
                    // time on the playback-start path.
                    return resolveWithAccount(
                        request = request,
                        authState =
                            YTPlayerUtils.ensureYoutubeiPoTokensForPlayback(
                                videoId = request.mediaId,
                                authState = authState,
                                forceRefresh = true,
                            ),
                        priority = priority,
                        skipFallbackClients = true,
                    )
                }
            }

            // googlevideo refused the WEB_CREATOR stream: the logged-out clients (VISIONOS, then
            // ANDROID_VR / TV / WEB_EMBEDDED) are tried first. They carry no PO token, so
            // googlevideo may serve only the first megabyte of their streams; the bundle probes
            // each one past that window and only returns a stream that is served in full.
            try {
                return resolveLoggedOut(request, priority)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Timber.tag("YoutubeiResolver").w(
                    "Logged-out stream fallback failed for %s (%s); using the account stream",
                    request.mediaId,
                    failure.message,
                )
            }
            // The refused URL carried the PO token cached for this track, so the account retry
            // must mint a new one instead of repeating the refused stream.
            val accountAuthState =
                if (isAuthenticatedClientRejected(request.mediaId)) {
                    YTPlayerUtils.ensureYoutubeiPoTokensForPlayback(
                        videoId = request.mediaId,
                        authState = authState,
                        forceRefresh = true,
                    )
                } else {
                    authState
                }
            return resolveWithAccount(request, accountAuthState, priority)
        }

        private suspend fun resolveLoggedOut(
            request: AudioStreamRequest,
            priority: StreamResolutionPriority,
        ): ResolvedAudioStream {
            val locale = YouTube.locale
            val resolved =
                resolver.resolve(
                    request =
                        YoutubeiStreamRequest(
                            mediaId = request.mediaId,
                            quality = request.quality.toYoutubeiQuality(),
                            networkMetered = request.networkMetered,
                            authFingerprint = LOGGED_OUT_FALLBACK_FINGERPRINT,
                            pinnedItag = request.pinnedFormatId,
                            requiresSongMetadata = request.requiresSongMetadata,
                            visitorData = request.authState.visitorData,
                            language = locale.hl,
                            location = locale.gl,
                            timezone = TimeZone.getDefault().id,
                            // This path only runs after a refused stream, so the logged-out primary
                            // (VISIONOS) is probed as well instead of being trusted blindly.
                            probePrimaryStream = true,
                        ),
                    priority = priority.toYoutubeiPriority(),
                )
            Timber.tag("YoutubeiResolver").i(
                "Resolved %s through the logged-out clients after a WEB_CREATOR rejection",
                request.mediaId,
            )
            // Cached under the account fingerprint so the playback cache key does not change. The
            // tracking URL of a logged-out player response is not bound to the account, so it is
            // dropped and the account history fetches its own one.
            return resolved.toResolvedAudioStream(
                authFingerprint = request.authState.streamCacheFingerprint,
                playbackTrackingUrl = null,
            )
        }

        private suspend fun resolveWithAccount(
            request: AudioStreamRequest,
            authState: PlaybackAuthState,
            priority: StreamResolutionPriority,
            skipFallbackClients: Boolean = false,
        ): ResolvedAudioStream {
            val locale = YouTube.locale
            val avoidMusicClient = shouldAvoidMusicClient(request.mediaId)
            val resolved =
                try {
                    resolver.resolve(
                        request =
                            YoutubeiStreamRequest(
                                mediaId = request.mediaId,
                                quality = request.quality.toYoutubeiQuality(),
                                networkMetered = request.networkMetered,
                                authFingerprint = authState.streamCacheFingerprint,
                                pinnedItag = request.pinnedFormatId,
                                requiresSongMetadata = request.requiresSongMetadata,
                                cookie = authState.cookie,
                                visitorData = authState.visitorData,
                                dataSyncId = authState.dataSyncId,
                                sessionPoToken = authState.poTokenGvsSession,
                                videoPoToken =
                                    authState.poTokenGvs?.takeIf {
                                        authState.poTokenGvsVideoId == request.mediaId
                                    },
                                language = locale.hl,
                                location = locale.gl,
                                timezone = TimeZone.getDefault().id,
                                avoidMusicClient = avoidMusicClient,
                                skipFallbackClients = skipFallbackClients,
                            ),
                        priority = priority.toYoutubeiPriority(),
                        videoPoTokenProvider = { replacementMediaId ->
                            val replacementAuthState =
                                YTPlayerUtils.ensureYoutubeiPoTokensForPlayback(
                                    videoId = replacementMediaId,
                                    authState = authState,
                                )
                            replacementAuthState.poTokenGvs?.takeIf {
                                replacementAuthState.poTokenGvsVideoId == replacementMediaId
                            }
                        },
                    )
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: YoutubeiException) {
                    if (failure.kind == YoutubeiFailureKind.PO_TOKEN ||
                        failure.kind == YoutubeiFailureKind.LOGIN_REQUIRED &&
                        YTPlayerUtils.isBotDetectionError(failure.message.orEmpty())
                    ) {
                        throw YTPlayerUtils.BotDetectionPlaybackException(
                            videoId = request.mediaId,
                            clients = setOf(if (authState.hasLoginCookie) "WEB_CREATOR" else "VISIONOS"),
                            cause = failure,
                        )
                    }
                    if (failure.kind == YoutubeiFailureKind.LOGIN_REQUIRED ||
                        failure.kind == YoutubeiFailureKind.HTTP && failure.httpStatus == 401
                    ) {
                        throw YTPlayerUtils.LoginRequiredForPlaybackException(
                            videoId = request.mediaId,
                            targetUrl = request.mediaUrl,
                            reason = failure.message,
                            cause = failure,
                        )
                    }
                    throw failure
                }

            // The bundle probed the WEB_CREATOR stream, found it refused and served a fallback
            // client's stream instead. Recording it skips the refused client (and its probe) for
            // this track, and for every track once the refusals repeat.
            if (resolved.primaryStreamRejected && authState.hasLoginCookie) {
                reportAuthenticatedClientRejected(request.mediaId)
            }

            // The bundle already resolves Max quality through WEB_REMIX when a premium itag (141/774)
            // exists and falls back to WEB_CREATOR otherwise, so its stream is final. A second,
            // NewPipe-deciphered WEB_REMIX lookup used to replace it here: NewPipe cannot transform
            // the `n` parameter of the current player, so those URLs were refused with HTTP 403, and
            // it also "upgraded" to the same itag 251 by comparing peak against average bitrate.
            return resolved.toResolvedAudioStream(
                authFingerprint = authState.streamCacheFingerprint,
                playbackTrackingUrl = resolved.playbackTrackingUrl,
            )
        }

        private fun YoutubeiResolvedStream.toResolvedAudioStream(
            authFingerprint: String,
            playbackTrackingUrl: String?,
        ): ResolvedAudioStream =
            ResolvedAudioStream(
                url = url,
                requestHeaders = requestHeaders,
                formatId = formatId,
                mimeType = mimeType,
                codecs = codecs,
                bitrate = bitrate,
                sampleRate = sampleRate,
                contentLength = contentLength,
                expiresAtMs = expiresAtMs,
                authFingerprint = authFingerprint,
                source = StreamSource.YOUTUBEI,
                runtimeVersion = runtimeVersion,
                title = title,
                durationSeconds = durationSeconds,
                thumbnailUrl = thumbnailUrl,
                loudnessDb = loudnessDb,
                perceptualLoudnessDb = perceptualLoudnessDb,
                playbackTrackingUrl = playbackTrackingUrl,
            )

        suspend fun preWarm() {
            resolver.preWarm()
        }

        suspend fun invalidateSessions() {
            resolver.invalidateSessions()
        }

        fun trimMemory(level: Int) {
            resolver.trimMemory(level)
        }

        private fun AudioQuality.toYoutubeiQuality(): YoutubeiAudioQuality =
            when (this) {
                AudioQuality.LOW -> YoutubeiAudioQuality.LOW
                AudioQuality.HIGH -> YoutubeiAudioQuality.HIGH
                AudioQuality.HIGHEST -> YoutubeiAudioQuality.HIGHEST
                AudioQuality.AUTO -> YoutubeiAudioQuality.AUTO
            }

        private fun StreamResolutionPriority.toYoutubeiPriority(): YoutubeiResolutionPriority =
            when (this) {
                StreamResolutionPriority.FOREGROUND -> YoutubeiResolutionPriority.FOREGROUND
                StreamResolutionPriority.BACKGROUND -> YoutubeiResolutionPriority.BACKGROUND
            }

        private val AudioStreamRequest.mediaUrl: String
            get() = "https://music.youtube.com/watch?v=$mediaId"
    }

internal enum class StreamResolutionPriority {
    FOREGROUND,
    BACKGROUND,
}

private const val HTTP_FORBIDDEN = 403

/**
 * The bundle reports a primary stream that googlevideo refused, with no fallback client served
 * either, as an HTTP 403 failure (its `recoverFromRejectedStream`).
 */
private fun YoutubeiException.isRejectedStream(): Boolean =
    kind == YoutubeiFailureKind.HTTP && httpStatus == HTTP_FORBIDDEN

/** Value of the `c` query parameter on googlevideo URLs issued to the WEB_REMIX client. */
private const val MUSIC_CLIENT_URL_NAME = "WEB_REMIX"

/** Rejected WEB_REMIX streams (any tracks) after which that client is paused for all tracks. */
private const val MUSIC_CLIENT_REJECTION_LIMIT = 2

private const val MUSIC_CLIENT_COOL_DOWN_MILLIS = 30L * 60L * 1000L

/** Value of the `c` query parameter on googlevideo URLs issued to the logged-in WEB_CREATOR client. */
private const val AUTHENTICATED_CLIENT_URL_NAME = "WEB_CREATOR"

/** Distinct tracks with a rejected WEB_CREATOR stream after which that client is paused for all tracks. */
private const val AUTHENTICATED_CLIENT_REJECTION_LIMIT = 2

/** How long a rejected WEB_CREATOR stream keeps a track, or every track, on the logged-out clients. */
private const val AUTHENTICATED_CLIENT_COOL_DOWN_MILLIS = 30L * 60L * 1000L

/** Session identity of the logged-out fallback in the bundle; it carries no account state. */
private const val LOGGED_OUT_FALLBACK_FINGERPRINT = "logged-out-fallback"

private const val MAX_TRACKED_REJECTED_MEDIA_IDS = 512
