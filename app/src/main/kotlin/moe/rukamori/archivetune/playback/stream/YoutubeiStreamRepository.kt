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
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.utils.hasCompleteYouTubeLoginCookies
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiAudioQuality
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiException
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiFailureKind
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiNetworkConfiguration
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiResolutionPriority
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
                    dns = YouTube.dns,
                    interceptors = listOf(NetworkGatekeeper),
                )
            }

        // Media ids whose WEB_REMIX stream googlevideo rejected. The bundle then resolves them
        // through WEB_CREATOR, whose streams are served, instead of repeating the rejected client.
        private val musicClientRejectedMediaIds = ConcurrentHashMap.newKeySet<String>()
        private val musicClientRejections = AtomicInteger(0)

        @Volatile
        private var musicClientDisabledUntilElapsedMs = 0L

        /**
         * Records that googlevideo refused a resolved stream URL. Only a 403 on a WEB_REMIX URL is
         * acted on: that client is skipped for [mediaId] from now on, and for every track for a
         * cool-down period once rejections repeat, so playback and downloads fall back to the
         * standard client instead of retrying a stream that is refused every time.
         */
        fun reportStreamRejected(
            mediaId: String,
            url: String,
            httpStatus: Int,
        ) {
            if (httpStatus != HTTP_FORBIDDEN) return
            val client = url.toHttpUrlOrNull()?.queryParameter("c") ?: return
            if (!client.equals(MUSIC_CLIENT_URL_NAME, ignoreCase = true)) return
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

        private fun shouldAvoidMusicClient(mediaId: String): Boolean =
            mediaId in musicClientRejectedMediaIds ||
                SystemClock.elapsedRealtime() < musicClientDisabledUntilElapsedMs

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

            // The bundle already resolves Max quality through WEB_REMIX when a premium itag (141/774)
            // exists and falls back to WEB_CREATOR otherwise, so its stream is final. A second,
            // NewPipe-deciphered WEB_REMIX lookup used to replace it here: NewPipe cannot transform
            // the `n` parameter of the current player, so those URLs were refused with HTTP 403, and
            // it also "upgraded" to the same itag 251 by comparing peak against average bitrate.
            return ResolvedAudioStream(
                url = resolved.url,
                requestHeaders = resolved.requestHeaders,
                formatId = resolved.formatId,
                mimeType = resolved.mimeType,
                codecs = resolved.codecs,
                bitrate = resolved.bitrate,
                sampleRate = resolved.sampleRate,
                contentLength = resolved.contentLength,
                expiresAtMs = resolved.expiresAtMs,
                authFingerprint = authState.streamCacheFingerprint,
                source = StreamSource.YOUTUBEI,
                runtimeVersion = resolved.runtimeVersion,
                title = resolved.title,
                durationSeconds = resolved.durationSeconds,
                thumbnailUrl = resolved.thumbnailUrl,
                loudnessDb = resolved.loudnessDb,
                perceptualLoudnessDb = resolved.perceptualLoudnessDb,
                playbackTrackingUrl = resolved.playbackTrackingUrl,
            )
        }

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

/** Value of the `c` query parameter on googlevideo URLs issued to the WEB_REMIX client. */
private const val MUSIC_CLIENT_URL_NAME = "WEB_REMIX"

/** Rejected WEB_REMIX streams (any tracks) after which that client is paused for all tracks. */
private const val MUSIC_CLIENT_REJECTION_LIMIT = 2

private const val MUSIC_CLIENT_COOL_DOWN_MILLIS = 30L * 60L * 1000L

private const val MAX_TRACKED_REJECTED_MEDIA_IDS = 512
