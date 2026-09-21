/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.stream

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.innertube.NetworkGatekeeper
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.WEB_REMIX
import moe.rukamori.archivetune.innertube.utils.hasCompleteYouTubeLoginCookies
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiAudioQuality
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiException
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiFailureKind
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiNetworkConfiguration
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiResolutionPriority
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiResolver
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiStreamRequest
import moe.rukamori.archivetune.utils.YTPlayerUtils
import timber.log.Timber
import java.util.TimeZone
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

            val fallback = ResolvedAudioStream(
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
            val wantsMaximumQuality = request.quality == AudioQuality.HIGHEST ||
                request.quality == AudioQuality.AUTO && !request.networkMetered
            if (!wantsMaximumQuality || !authState.hasLoginCookie || request.pinnedFormatId != null) return fallback
            // The youtubei runtime resolves max-quality requests through WEB_REMIX itself, so a
            // premium (>160 kbps) stream needs no second lookup here. This legacy upgrade only
            // remains as a fallback while the resolver returns a standard <=160 kbps stream.
            if (fallback.formatId in PREMIUM_AUDIO_ITAGS || fallback.bitrate > PREMIUM_BITRATE_FLOOR_BPS) {
                return fallback
            }

            // WEB_CREATOR can succeed with only standard audio; check Music before accepting it for Max.
            val upgrade = try {
                withTimeoutOrNull(PREMIUM_UPGRADE_TIMEOUT_MILLIS) {
                    YTPlayerUtils.findPremiumPlaybackUpgrade(
                        videoId = request.mediaId,
                        playlistId = request.playlistId,
                        authState = authState,
                        minimumBitrate = fallback.bitrate,
                        fallbackDurationSeconds = fallback.durationSeconds,
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Timber.tag("YoutubeiResolver").d(failure, "Premium Music lookup failed; retaining resolved audio")
                null
            } ?: return fallback
            val format = upgrade.format
            Timber.tag("YoutubeiResolver").i(
                "Max audio upgraded via WEB_REMIX: %d -> %d bps (itag %d)",
                fallback.bitrate,
                format.bitrate,
                format.itag,
            )
            return fallback.copy(
                url = upgrade.streamUrl,
                requestHeaders = mapOf(
                    "User-Agent" to WEB_REMIX.userAgent,
                    "Origin" to WEB_REMIX.requestOrigin(),
                    "Referer" to WEB_REMIX.requestReferer(),
                ),
                formatId = format.itag,
                mimeType = format.mimeType.substringBefore(';'),
                codecs = Regex("""codecs="([^"]+)"""").find(format.mimeType)?.groupValues?.get(1).orEmpty(),
                bitrate = format.averageBitrate?.takeIf { it > 0 } ?: format.bitrate,
                sampleRate = format.audioSampleRate,
                contentLength = format.contentLength ?: 0L,
                expiresAtMs = System.currentTimeMillis() + upgrade.streamExpiresInSeconds * 1000L,
                runtimeVersion = null,
                title = upgrade.videoDetails?.title ?: fallback.title,
                durationSeconds = upgrade.videoDetails?.lengthSeconds?.toIntOrNull() ?: fallback.durationSeconds,
                loudnessDb = format.loudnessDb ?: upgrade.audioConfig?.loudnessDb,
                perceptualLoudnessDb = upgrade.audioConfig?.perceptualLoudnessDb,
                playbackTrackingUrl = upgrade.playbackTracking?.videostatsPlaybackUrl?.baseUrl,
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

/**
 * Budget for the WEB_REMIX premium (>160 kbps) upgrade lookup. The first lookup of a session may
 * mint a WEB GVS PoToken through a cold BotGuard WebView bootstrap, which alone can exceed the
 * previous 8 s budget and silently strand playback on the standard ~128-160 kbps stream.
 */
private const val PREMIUM_UPGRADE_TIMEOUT_MILLIS = 15_000L

/** YouTube Music Premium audio itags (256 kbps AAC / ~290 kbps Opus). */
private val PREMIUM_AUDIO_ITAGS = setOf(141, 774)

/** Streams above this bitrate are already premium-grade; no upgrade lookup can beat them. */
private const val PREMIUM_BITRATE_FLOOR_BPS = 200_000
