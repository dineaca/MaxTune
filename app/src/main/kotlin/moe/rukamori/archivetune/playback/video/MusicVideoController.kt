/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.video

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.response.PlayerResponse
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.stream.withPlaybackAddressFamilyFallback
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.utils.StreamClientUtils
import moe.rukamori.archivetune.utils.YTPlayerUtils
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** What the controller needs from the service that plays the music. */
interface MusicVideoHost {
    val player: Player

    /** Replaces the current song with its music video, keeping the position. */
    fun playMusicVideo(video: SongItem): Boolean

    /** Undoes [playMusicVideo]. Returns false when the current item did not replace a song. */
    fun playReplacedSong(): Boolean
}

@Immutable
data class MusicVideoState(
    /** The queue item that has a music video to offer; null when the current one has none. */
    val mediaId: String? = null,
    /** Whether the listener chose the video over the artwork. */
    val isShowing: Boolean = false,
    /** Plays the silent picture while it is on screen. */
    val picture: Player? = null,
    val hasPicture: Boolean = false,
    val resolutions: List<Int> = emptyList(),
)

/**
 * Shows the music video of the current song.
 *
 * The sound always comes from the main player, so the equalizer, crossfade and output settings keep
 * working. The picture is a second, silent player that follows the position of the main one. It exists
 * only while the video is chosen and a screen shows it, and is released shortly after that ends.
 */
@Singleton
@OptIn(UnstableApi::class)
class MusicVideoController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val finder: MusicVideoFinder,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        private val mutableState = MutableStateFlow(MusicVideoState())
        val state = mutableState.asStateFlow()

        private var host: MusicVideoHost? = null

        /** Plays the sound of the video; null while the service is not running. */
        val songPlayer: Player? get() = host?.player

        private var isAllowed = false
        private var maxResolution = DEFAULT_MAX_RESOLUTION
        private val viewers = mutableSetOf<Any>()

        private var offeredVideo: SongItem? = null
        private var playedVideo: SongItem? = null
        private var replacedSongId: String? = null
        private var isReplacing = false

        private var picturePlayer: ExoPlayer? = null
        private var pictureMediaId: String? = null
        private var pictureClientKey: String? = null
        private val refusedClientKeys = mutableSetOf<String>()
        private var streams: YTPlayerUtils.VideoStreams? = null
        private var streamsMediaId: String? = null
        private var lastSeekAtMs = 0L
        private var loadJob: Job? = null
        private var followJob: Job? = null
        private var releaseJob: Job? = null

        private val httpClient by lazy {
            OkHttpClient
                .Builder()
                .proxy(YouTube.streamOkHttpProxy)
                .withPlaybackAddressFamilyFallback(context)
                .addInterceptor { chain ->
                    val request = chain.request()
                    chain.proceed(
                        StreamClientUtils
                            .applyRequestProfile(
                                request.newBuilder(),
                                StreamClientUtils.resolveRequestProfile(request.url),
                            ).build(),
                    )
                }.build()
        }

        private val songListener =
            object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) {
                    if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED)) {
                        onQueueItemChanged()
                    }
                    if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) follow()
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    if (reason == Player.DISCONTINUITY_REASON_SEEK) follow(hasJumped = true)
                }
            }

        private val pictureListener =
            object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    mutableState.update { it.copy(hasPicture = true) }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Timber.tag(TAG).w(error, "The picture of %s stopped", pictureMediaId)
                    val mediaId = pictureMediaId ?: return
                    pictureClientKey?.let(refusedClientKeys::add)
                    streams = null
                    load(mediaId)
                }
            }

        fun attach(host: MusicVideoHost) {
            this.host = host
            host.player.addListener(songListener)
        }

        fun detach() {
            host?.player?.removeListener(songListener)
            host = null
            reset()
        }

        /** Applies the settings. While videos are not allowed, nothing is looked up, loaded or offered. */
        fun configure(
            isAllowed: Boolean,
            maxResolution: Int,
        ) {
            this.isAllowed = isAllowed
            if (!isAllowed) reset()
            limitResolution(maxResolution)
        }

        fun limitResolution(maxResolution: Int) {
            if (this.maxResolution == maxResolution) return
            this.maxResolution = maxResolution
            pictureMediaId?.let(::load)
        }

        /** Offers the music video of [song], the current one, if it has any. */
        suspend fun offerFor(song: MediaMetadata) {
            if (!isAllowed || mutableState.value.mediaId == song.id) return
            val video = if (song.isMusicVideo) null else finder.find(song) ?: return
            if (!isAllowed || mutableState.value.mediaId == song.id || currentMediaId() != song.id) return
            offeredVideo = video
            mutableState.value = MusicVideoState(mediaId = song.id)
        }

        fun showVideo() {
            val current = mutableState.value
            val mediaId = current.mediaId ?: return
            if (current.isShowing) return
            val video = offeredVideo
            if (video == null) {
                mutableState.value = current.copy(isShowing = true)
            } else {
                if (!replaceItem { it.playMusicVideo(video) }) return
                offeredVideo = null
                playedVideo = video
                replacedSongId = mediaId
                mutableState.value = MusicVideoState(mediaId = video.id, isShowing = true)
            }
            refusedClientKeys.clear()
            updatePicture()
        }

        fun showSong() {
            if (mutableState.value.mediaId == null) return
            mutableState.update { it.copy(isShowing = false) }
            releasePicture()
            if (!replaceItem { it.playReplacedSong() }) return
            offeredVideo = playedVideo
            playedVideo = null
            replacedSongId = null
            mutableState.value = MusicVideoState(mediaId = currentMediaId().takeIf { offeredVideo != null })
        }

        /** Whether the listener is on the video of [mediaId], which must then not be replaced by the song. */
        fun keepsVideo(mediaId: String): Boolean =
            mutableState.value.let { it.mediaId == mediaId && (it.isShowing || replacedSongId != null) }

        /** The picture plays while at least one viewer, such as the open player, is attached. */
        fun addViewer(viewer: Any) {
            viewers += viewer
            updatePicture()
        }

        fun removeViewer(viewer: Any) {
            viewers -= viewer
            updatePicture()
        }

        private fun currentMediaId(): String? = host?.player?.currentMediaItem?.mediaId

        private inline fun replaceItem(replace: (MusicVideoHost) -> Boolean): Boolean {
            val host = host ?: return false
            isReplacing = true
            return try {
                replace(host)
            } finally {
                isReplacing = false
            }
        }

        private fun onQueueItemChanged() {
            if (isReplacing) return
            val offeredId = mutableState.value.mediaId ?: return
            val currentId = currentMediaId()
            if (currentId == offeredId) return
            if (currentId != null && currentId == replacedSongId) {
                // The video could not be played, so the service went back to the song.
                finder.markUnavailable(currentId)
                AppToast.show(context, R.string.music_video_failed)
            }
            reset()
        }

        private fun reset() {
            offeredVideo = null
            playedVideo = null
            replacedSongId = null
            mutableState.value = MusicVideoState()
            releasePicture()
            streams = null
            streamsMediaId = null
        }

        private fun updatePicture() {
            val current = mutableState.value
            val mediaId = current.mediaId
            if (isAllowed && current.isShowing && mediaId != null && viewers.isNotEmpty()) {
                releaseJob?.cancel()
                releaseJob = null
                if (pictureMediaId != mediaId) load(mediaId)
                startFollowing()
                return
            }
            followJob?.cancel()
            followJob = null
            picturePlayer?.pause()
            if (pictureMediaId == null || releaseJob?.isActive == true) return
            releaseJob =
                scope.launch {
                    delay(RELEASE_DELAY_MS)
                    releasePicture()
                }
        }

        private fun load(mediaId: String) {
            loadJob?.cancel()
            releasePlayer()
            pictureMediaId = mediaId
            loadJob =
                scope.launch {
                    val available =
                        try {
                            streamsOf(mediaId)
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (failure: Exception) {
                            Timber.tag(TAG).w(failure, "Video streams of %s are unavailable", mediaId)
                            null
                        }
                    val formats = available?.formats?.bestPerResolution().orEmpty()
                    val format =
                        formats.lastOrNull { it.resolution() <= maxResolution }
                            ?: formats.firstOrNull()
                            ?: return@launch giveUp()
                    pictureClientKey = available?.clientKey
                    val player = createPlayer(checkNotNull(format.url))
                    picturePlayer = player
                    mutableState.update { state ->
                        state.copy(picture = player, resolutions = formats.map { it.resolution() })
                    }
                    follow(hasJumped = true)
                }
        }

        private suspend fun streamsOf(mediaId: String): YTPlayerUtils.VideoStreams? {
            streams
                ?.takeIf { streamsMediaId == mediaId && it.expiresAtMs > System.currentTimeMillis() }
                ?.let { return it }
            val excluded = refusedClientKeys.toSet()
            return withContext(Dispatchers.IO) {
                YTPlayerUtils.videoStreams(mediaId, excluded)
            }.also {
                streams = it
                streamsMediaId = mediaId
            }
        }

        private fun createPlayer(url: String): ExoPlayer =
            ExoPlayer
                .Builder(context)
                .setMediaSourceFactory(
                    DefaultMediaSourceFactory(ChunkedDataSource.Factory(OkHttpDataSource.Factory(httpClient))),
                ).setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
                .setLoadControl(
                    DefaultLoadControl
                        .Builder()
                        .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, START_BUFFER_MS, REBUFFER_MS)
                        .build(),
                ).build()
                .apply {
                    trackSelectionParameters =
                        trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                            .build()
                    volume = 0f
                    addListener(pictureListener)
                    setMediaItem(MediaItem.fromUri(url), host?.player?.currentPosition?.coerceAtLeast(0L) ?: 0L)
                    prepare()
                }

        private fun giveUp() {
            releasePicture()
            mutableState.update { it.copy(isShowing = false) }
            AppToast.show(context, R.string.music_video_failed)
        }

        private fun releasePicture() {
            releaseJob?.cancel()
            releaseJob = null
            followJob?.cancel()
            followJob = null
            loadJob?.cancel()
            loadJob = null
            pictureMediaId = null
            pictureClientKey = null
            releasePlayer()
        }

        private fun releasePlayer() {
            val player = picturePlayer ?: return
            picturePlayer = null
            mutableState.update { it.copy(picture = null, hasPicture = false) }
            player.removeListener(pictureListener)
            player.release()
        }

        private fun startFollowing() {
            if (followJob?.isActive == true) return
            followJob =
                scope.launch {
                    while (isActive) {
                        follow()
                        delay(FOLLOW_INTERVAL_MS)
                    }
                }
        }

        /** Keeps the picture at the position of the song: small gaps by speed, large ones by seeking. */
        private fun follow(hasJumped: Boolean = false) {
            val picture = picturePlayer ?: return
            val song = host?.player ?: return
            if (viewers.isEmpty() || song.currentMediaItem?.mediaId != pictureMediaId) {
                picture.pause()
                return
            }
            picture.playWhenReady = song.isPlaying

            val gapMs = song.currentPosition - picture.currentPosition
            val now = SystemClock.elapsedRealtime()
            val isWaiting = picture.playbackState == Player.STATE_BUFFERING
            val mayCatchUp = now - lastSeekAtMs > (if (isWaiting) SLOW_SEEK_INTERVAL_MS else SEEK_INTERVAL_MS)
            val mustSeek =
                when {
                    hasJumped || !song.isPlaying -> abs(gapMs) > EXACT_GAP_MS && (hasJumped || mayCatchUp)
                    else -> abs(gapMs) > SEEK_GAP_MS && mayCatchUp
                }
            if (mustSeek) {
                lastSeekAtMs = now
                val target = song.currentPosition + if (song.isPlaying) SEEK_LEAD_MS else 0L
                val end = picture.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
                picture.seekTo(target.coerceIn(0L, end))
            }
            val songSpeed = song.playbackParameters.speed
            val correction =
                if (mustSeek || abs(gapMs) <= IN_STEP_GAP_MS) {
                    0f
                } else {
                    (gapMs / CORRECTION_TIME_MS).coerceIn(-MAX_CORRECTION, MAX_CORRECTION)
                }
            val speed = songSpeed * (1f + correction)
            if (abs(picture.playbackParameters.speed - speed) > MIN_SPEED_STEP) picture.setPlaybackSpeed(speed)
        }

        private fun List<PlayerResponse.StreamingData.Format>.bestPerResolution(): List<PlayerResponse.StreamingData.Format> =
            filter { it.codecRank() > 0 && it.resolution() > 0 }
                .groupBy { it.resolution() }
                .toSortedMap()
                .values
                .map { formats -> formats.maxBy { it.codecRank() } }

        /** The "720" of "720p60", which also names wide and upright videos the usual way. */
        private fun PlayerResponse.StreamingData.Format.resolution(): Int =
            qualityLabel?.takeWhile(Char::isDigit)?.toIntOrNull() ?: height ?: 0

        private fun PlayerResponse.StreamingData.Format.codecRank(): Int =
            when {
                "avc1" in mimeType -> 3
                "vp9" in mimeType || "vp09" in mimeType -> 2
                "av01" in mimeType -> 1
                else -> 0
            }

        private companion object {
            const val TAG = "MusicVideo"
            const val DEFAULT_MAX_RESOLUTION = 720
            const val RELEASE_DELAY_MS = 4_000L
            const val FOLLOW_INTERVAL_MS = 250L
            const val MIN_BUFFER_MS = 10_000
            const val MAX_BUFFER_MS = 25_000
            const val START_BUFFER_MS = 500
            const val REBUFFER_MS = 1_000
            const val IN_STEP_GAP_MS = 40L
            const val EXACT_GAP_MS = 250L
            const val SEEK_GAP_MS = 1_500L
            const val SEEK_LEAD_MS = 300L
            const val SEEK_INTERVAL_MS = 2_500L
            const val SLOW_SEEK_INTERVAL_MS = 8_000L
            const val CORRECTION_TIME_MS = 2_000f
            const val MAX_CORRECTION = 0.15f
            const val MIN_SPEED_STEP = 0.005f
        }
    }
