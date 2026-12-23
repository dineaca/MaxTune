/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DisableScreenshotKey
import moe.rukamori.archivetune.constants.MusicVideoQuality
import moe.rukamori.archivetune.constants.MusicVideoQualityKey
import moe.rukamori.archivetune.playback.video.MusicVideoController
import moe.rukamori.archivetune.utils.AppLanguage
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.makeTimeString
import moe.rukamori.archivetune.utils.rememberEnumPreference
import javax.inject.Inject

private const val CONTROLS_TIMEOUT_MS = 3_500L
private const val POSITION_INTERVAL_MS = 250L

/** The music video of the current song in landscape, filling the screen. */
@AndroidEntryPoint
class MusicVideoActivity : ComponentActivity() {
    @Inject
    lateinit var controller: MusicVideoController

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase, AppLanguage.tag.value))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!controller.state.value.isShowing) {
            finish()
            return
        }
        coverWholeScreen()
        lifecycleScope.launch {
            dataStore.data
                .map { it[DisableScreenshotKey] ?: false }
                .distinctUntilChanged()
                .collect { isSecure ->
                    val flag = WindowManager.LayoutParams.FLAG_SECURE
                    window.setFlags(if (isSecure) flag else 0, flag)
                }
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                MusicVideoScreen(controller = controller, onClose = ::finish)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        controller.addViewer(this)
    }

    override fun onStop() {
        controller.removeViewer(this)
        super.onStop()
    }

    private fun coverWholeScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes =
                window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        fun open(context: Context) {
            context.startActivity(Intent(context, MusicVideoActivity::class.java))
        }
    }
}

@Composable
private fun MusicVideoScreen(
    controller: MusicVideoController,
    onClose: () -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.isShowing) {
        if (!state.isShowing) onClose()
    }
    val songPlayer = controller.songPlayer ?: return

    var isPlaying by remember { mutableStateOf(songPlayer.isPlaying) }
    var positionMs by remember { mutableLongStateOf(songPlayer.currentPosition) }
    var durationMs by remember { mutableLongStateOf(songPlayer.duration) }
    var seekToMs by remember { mutableStateOf<Long?>(null) }
    var showControls by remember { mutableStateOf(true) }
    var showQualities by remember { mutableStateOf(false) }

    val view = LocalView.current
    DisposableEffect(view, isPlaying) {
        view.keepScreenOn = isPlaying
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(songPlayer) {
        while (true) {
            isPlaying = songPlayer.isPlaying
            positionMs = songPlayer.currentPosition
            durationMs = songPlayer.duration
            delay(POSITION_INTERVAL_MS)
        }
    }
    LaunchedEffect(showControls, isPlaying, seekToMs, showQualities) {
        if (!showControls || !isPlaying || seekToMs != null || showQualities) return@LaunchedEffect
        delay(CONTROLS_TIMEOUT_MS)
        showControls = false
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { showControls = !showControls },
    ) {
        ContentFrame(
            player = state.picture,
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            contentScale = ContentScale.Fit,
            keepContentOnReset = false,
            shutter = {},
            modifier = Modifier.fillMaxSize(),
        )
        AnimatedVisibility(visible = showControls, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth(),
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back),
                            contentDescription = stringResource(R.string.back_button_desc),
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = songPlayer.mediaMetadata.title?.toString().orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp),
                    )
                    QualityMenu(
                        resolutions = state.resolutions,
                        expanded = showQualities,
                        onExpandedChange = { showQualities = it },
                        onSelected = controller::limitResolution,
                    )
                }

                IconButton(
                    onClick = { songPlayer.togglePlayback() },
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Icon(
                        painter = painterResource(if (isPlaying) R.drawable.pause else R.drawable.play),
                        contentDescription = stringResource(if (isPlaying) R.string.player_pause else R.string.play),
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }

                val shownPositionMs = seekToMs ?: positionMs
                val hasDuration = durationMs > 0L
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                ) {
                    Text(
                        text = makeTimeString(shownPositionMs),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = if (hasDuration) shownPositionMs.coerceIn(0L, durationMs).toFloat() else 0f,
                        onValueChange = { seekToMs = it.toLong() },
                        onValueChangeFinished = {
                            seekToMs?.let { target ->
                                songPlayer.seekTo(target)
                                positionMs = target
                            }
                            seekToMs = null
                        },
                        valueRange = 0f..(if (hasDuration) durationMs.toFloat() else 1f),
                        enabled = hasDuration,
                        colors =
                            SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color.White,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                            ),
                        modifier =
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                    )
                    Text(
                        text = if (hasDuration) makeTimeString(durationMs) else "",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = painterResource(R.drawable.fullscreen_exit),
                            contentDescription = stringResource(R.string.music_video_exit_full_screen),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityMenu(
    resolutions: List<Int>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelected: (Int) -> Unit,
) {
    val (quality, onQualityChange) =
        rememberEnumPreference(MusicVideoQualityKey, defaultValue = MusicVideoQuality.P720)
    val offered = MusicVideoQuality.entries.filter { it.resolution in resolutions }
    if (offered.size < 2) return

    val label = stringResource(R.string.music_video_quality)
    Box {
        TextButton(onClick = { onExpandedChange(true) }) {
            Text(text = "$label: ${quality.label}", color = Color.White, maxLines = 1)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            offered.asReversed().forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        onExpandedChange(false)
                        onQualityChange(option)
                        onSelected(option.resolution)
                    },
                )
            }
        }
    }
}

private fun Player.togglePlayback() {
    if (isPlaying) {
        pause()
    } else {
        prepare()
        play()
    }
}
