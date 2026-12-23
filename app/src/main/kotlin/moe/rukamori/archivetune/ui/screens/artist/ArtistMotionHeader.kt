/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.artist

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.LocalAnimationsDisabled
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.canvas.AppleMusicProvider
import moe.rukamori.archivetune.canvas.models.ArtistMotion
import moe.rukamori.archivetune.constants.MovingArtistHeaderKey
import moe.rukamori.archivetune.utils.rememberLowDataModeActive
import moe.rukamori.archivetune.utils.rememberPreference
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.File
import java.util.Locale

private const val LOG_TAG = "ArtistMotion"
private const val FADE_IN_MS = 600
private const val MAX_BITRATE = 3_200_000
private const val CACHE_BYTES = 64L * 1024L * 1024L

/**
 * A silent, looping clip of the artist that fades in over the photo of the artist page. Draws nothing
 * while the setting is off, in low data mode, without animations, or when the artist has no clip.
 */
@Composable
internal fun ArtistMotionHeader(
    artistName: String?,
    modifier: Modifier = Modifier,
) {
    val enabled by rememberPreference(MovingArtistHeaderKey, defaultValue = false)
    if (!enabled || artistName.isNullOrBlank() || LocalAnimationsDisabled.current || rememberLowDataModeActive()) return

    val motion by produceState<ArtistMotion?>(initialValue = null, artistName) {
        value = null
        value = loadArtistMotion(artistName)
    }
    val clips = motion ?: return
    BoxWithConstraints(modifier) {
        ArtistMotionClip(
            url = if (maxWidth > maxHeight) clips.wideUrl else clips.squareUrl,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private suspend fun loadArtistMotion(artistName: String): ArtistMotion? {
    val country = Locale.getDefault().country
    return try {
        withContext(Dispatchers.IO) {
            if (country.length == 2) {
                AppleMusicProvider.getArtistMotion(artistName, country.lowercase(Locale.ROOT))
            } else {
                AppleMusicProvider.getArtistMotion(artistName)
            }
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        Timber.tag(LOG_TAG).w(failure, "Artist clip lookup failed")
        null
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ArtistMotionClip(
    url: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isCovered =
        LocalPlayerConnection.current
            ?.isPlayerExpanded
            ?.collectAsStateWithLifecycle()
            ?.value == true
    val dataSourceFactory by produceState<DataSource.Factory?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { ArtistMotionCache.dataSourceFactory(context.applicationContext) }
    }
    val sources = dataSourceFactory ?: return
    var isReady by remember(url) { mutableStateOf(false) }
    val player =
        remember(url, sources) {
            ExoPlayer
                .Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
                .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
                .build()
                .apply {
                    trackSelectionParameters =
                        trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                            .setMaxVideoBitrate(MAX_BITRATE)
                            .build()
                    volume = 0f
                    repeatMode = Player.REPEAT_MODE_ONE
                    setMediaItem(
                        MediaItem
                            .Builder()
                            .setUri(url)
                            .setMimeType(MimeTypes.APPLICATION_M3U8)
                            .build(),
                    )
                }
        }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    isReady = true
                }

                override fun onPlayerError(error: PlaybackException) {
                    Timber.tag(LOG_TAG).w(error, "Artist clip stopped")
                    isReady = false
                }
            }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, isCovered) {
        player.playWhenReady = !isCovered
    }
    LifecycleStartEffect(player) {
        player.prepare()
        onStopOrDispose { player.stop() }
    }

    val alpha by animateFloatAsState(
        targetValue = if (isReady) 1f else 0f,
        animationSpec = tween(FADE_IN_MS),
        label = "artistMotionAlpha",
    )
    ContentFrame(
        player = player,
        surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
        contentScale = ContentScale.Crop,
        keepContentOnReset = true,
        shutter = {},
        modifier = modifier.alpha(alpha),
    )
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ArtistMotionCacheEntryPoint {
    fun databaseProvider(): DatabaseProvider
}

/** Keeps the clips on the device, so a loop is downloaded only once. */
@OptIn(UnstableApi::class)
private object ArtistMotionCache {
    private var factory: DataSource.Factory? = null

    @Synchronized
    fun dataSourceFactory(context: Context): DataSource.Factory =
        factory ?: CacheDataSource
            .Factory()
            .setCache(
                SimpleCache(
                    File(context.cacheDir, "artist_motion"),
                    LeastRecentlyUsedCacheEvictor(CACHE_BYTES),
                    EntryPointAccessors
                        .fromApplication(context, ArtistMotionCacheEntryPoint::class.java)
                        .databaseProvider(),
                ),
            ).setUpstreamDataSourceFactory(OkHttpDataSource.Factory(OkHttpClient()))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .also { factory = it }
}
