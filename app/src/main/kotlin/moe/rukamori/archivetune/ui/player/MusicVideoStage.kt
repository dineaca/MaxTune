/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.constants.LowDataModeKey
import moe.rukamori.archivetune.constants.MusicVideoQuality
import moe.rukamori.archivetune.constants.MusicVideoQualityKey
import moe.rukamori.archivetune.constants.MusicVideosWifiOnlyKey
import moe.rukamori.archivetune.constants.ShowMusicVideosKey
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.playback.video.MusicVideoController
import moe.rukamori.archivetune.together.TogetherRole
import moe.rukamori.archivetune.together.TogetherSessionState
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.isLocalMediaId
import moe.rukamori.archivetune.utils.rememberLowDataModeActive

private const val LOOKUP_DELAY_MS = 700L
private const val PICTURE_FADE_MS = 250
private val MinStageWidth = 200.dp

/**
 * Decides when music videos are looked up and played. The player calls this once; it draws nothing.
 *
 * With the setting off nothing happens at all: no lookup, no second player and no switch.
 */
@Composable
internal fun MusicVideoEffects(
    mediaMetadata: MediaMetadata?,
    isPlayerOpen: Boolean,
    isArtworkVisible: Boolean,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val controller = playerConnection.service.musicVideoController
    val settings = rememberMusicVideoSettings() ?: return
    if (settings.isEnabled) {
        ActiveMusicVideoEffects(
            playerConnection = playerConnection,
            controller = controller,
            settings = settings,
            mediaMetadata = mediaMetadata,
            isPlayerOpen = isPlayerOpen,
            isArtworkVisible = isArtworkVisible,
        )
    } else {
        LaunchedEffect(controller) {
            controller.configure(isAllowed = false, maxResolution = MusicVideoQuality.P720.resolution)
        }
    }
}

private data class MusicVideoSettings(
    val isEnabled: Boolean,
    val wifiOnly: Boolean,
    val lowDataMode: Boolean,
    val quality: MusicVideoQuality,
)

/**
 * Null until the saved settings are read. Defaults must not stand in for them: they would switch the
 * video off each time the screen is recreated, for example by a rotation.
 */
@Composable
private fun rememberMusicVideoSettings(): MusicVideoSettings? {
    val context = LocalContext.current
    val settings by remember(context) {
        context.dataStore.data
            .map { preferences ->
                MusicVideoSettings(
                    isEnabled = preferences[ShowMusicVideosKey] == true && preferences[HideVideoKey] != true,
                    wifiOnly = preferences[MusicVideosWifiOnlyKey] ?: true,
                    lowDataMode = preferences[LowDataModeKey] ?: false,
                    quality = preferences[MusicVideoQualityKey].toEnum(MusicVideoQuality.P720),
                )
            }.distinctUntilChanged()
    }.collectAsState(initial = null)
    return settings
}

@Composable
private fun ActiveMusicVideoEffects(
    playerConnection: PlayerConnection,
    controller: MusicVideoController,
    settings: MusicVideoSettings,
    mediaMetadata: MediaMetadata?,
    isPlayerOpen: Boolean,
    isArtworkVisible: Boolean,
) {
    val quality = settings.quality
    val waitsForWifi = rememberLowDataModeActive(settings.wifiOnly)
    val savesData = rememberLowDataModeActive(settings.lowDataMode)
    val togetherState by playerConnection.service.togetherSessionState.collectAsStateWithLifecycle()
    val isGuest = (togetherState as? TogetherSessionState.Joined)?.role is TogetherRole.Guest
    val isAllowed = !waitsForWifi && !isGuest && !rememberPlaysRemotely(playerConnection.player)
    val maxResolution =
        if (savesData) minOf(quality.resolution, MusicVideoQuality.P360.resolution) else quality.resolution

    LaunchedEffect(controller, isAllowed, maxResolution) {
        controller.configure(isAllowed = isAllowed, maxResolution = maxResolution)
    }

    LaunchedEffect(controller, isAllowed, isPlayerOpen, mediaMetadata?.id) {
        val song = mediaMetadata ?: return@LaunchedEffect
        if (!isAllowed || !isPlayerOpen || song.isPodcast || song.id.isLocalMediaId()) return@LaunchedEffect
        delay(LOOKUP_DELAY_MS)
        controller.offerFor(song)
    }

    if (isAllowed && isArtworkVisible) {
        val viewer = remember { Any() }
        LifecycleStartEffect(controller, viewer) {
            controller.addViewer(viewer)
            onStopOrDispose { controller.removeViewer(viewer) }
        }
    }
}

@Composable
private fun rememberPlaysRemotely(player: Player): Boolean {
    var playbackType by remember(player) { mutableIntStateOf(player.deviceInfo.playbackType) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
                    playbackType = deviceInfo.playbackType
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
}

/** The music video and its switch, laid over the artwork of a player design. */
@Composable
internal fun MusicVideoStage(
    modifier: Modifier = Modifier,
    background: Color = Color.Black,
) {
    BoxWithConstraints(modifier) {
        if (maxWidth < MinStageWidth) return@BoxWithConstraints
        MusicVideoPicture(background = background, modifier = Modifier.fillMaxSize())
        MusicVideoSwitch(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
        )
    }
}

/** Changes each time the screen comes back, after another one may have taken the picture over. */
@Composable
private fun rememberReturnCount(): Int {
    var returns by remember { mutableIntStateOf(0) }
    var wasPaused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (wasPaused) returns++
        onPauseOrDispose { wasPaused = true }
    }
    return returns
}

/** The picture of the music video. Draws nothing until the video is chosen; a tap opens it full screen. */
@Composable
internal fun MusicVideoPicture(
    background: Color,
    modifier: Modifier = Modifier,
    showFullScreenIcon: Boolean = true,
) {
    val controller = LocalPlayerConnection.current?.service?.musicVideoController ?: return
    val state by controller.state.collectAsStateWithLifecycle()
    if (!state.isShowing) return

    val context = LocalContext.current
    val alpha by animateFloatAsState(
        targetValue = if (state.hasPicture) 1f else 0f,
        animationSpec = tween(PICTURE_FADE_MS),
        label = "musicVideoAlpha",
    )
    Box(modifier) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .alpha(alpha)
                    .background(background)
                    .clickable(
                        enabled = state.hasPicture,
                        onClickLabel = stringResource(R.string.music_video_full_screen),
                        role = Role.Button,
                    ) { MusicVideoActivity.open(context) },
        ) {
            key(rememberReturnCount()) {
                ContentFrame(
                    player = state.picture,
                    surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                    contentScale = ContentScale.Fit,
                    keepContentOnReset = false,
                    shutter = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (showFullScreenIcon) {
                Icon(
                    painter = painterResource(R.drawable.fullscreen),
                    contentDescription = null,
                    tint = Color.White,
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(6.dp)
                            .size(24.dp),
                )
            }
        }
        if (!state.hasPicture) {
            CircularProgressIndicator(
                color = Color.White,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(12.dp)
                        .size(28.dp),
            )
        }
    }
}

/** *Song | Video*. Draws nothing when the current song has no music video to offer. */
@Composable
internal fun MusicVideoSwitch(
    modifier: Modifier = Modifier,
    onVideoChosen: () -> Unit = {},
) {
    val controller = LocalPlayerConnection.current?.service?.musicVideoController ?: return
    val state by controller.state.collectAsStateWithLifecycle()
    if (state.mediaId == null) return

    Row(
        modifier =
            modifier
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(3.dp)
                .selectableGroup(),
    ) {
        MusicVideoSwitchOption(
            text = stringResource(R.string.search_type_song),
            selected = !state.isShowing,
            onClick = controller::showSong,
        )
        MusicVideoSwitchOption(
            text = stringResource(R.string.search_type_video),
            selected = state.isShowing,
            onClick = {
                controller.showVideo()
                onVideoChosen()
            },
        )
    }
}

@Composable
private fun MusicVideoSwitchOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .clip(CircleShape)
                .background(if (selected) Color.White.copy(alpha = 0.26f) else Color.Transparent)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 36.dp)
                .padding(horizontal = 16.dp),
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = if (selected) 1f else 0.75f),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
