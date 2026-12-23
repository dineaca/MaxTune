/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.LocalAnimationsDisabled
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.db.entities.needsRemoteFetch
import moe.rukamori.archivetune.di.LyricsHelperEntryPoint
import moe.rukamori.archivetune.lyrics.LyricsEntry
import moe.rukamori.archivetune.lyrics.LyricsUtils
import moe.rukamori.archivetune.models.MediaMetadata
import timber.log.Timber

internal val PlayerLyricLineHeight = 40.dp

private const val LINE_LEAD_MS = 300L
private const val FETCH_DELAY_MS = 1_500L
private const val LINE_FADE_MS = 220
private const val NO_WORDS = "♪"

@Immutable
private class TimedLyrics(
    val lines: List<LyricsEntry>,
    val leadMs: Long,
) {
    fun textAt(positionMs: Long): String {
        if (positionMs + leadMs < lines.first().time) return NO_WORDS
        val line = lines[LyricsUtils.findCurrentLineIndex(lines, positionMs, leadMs)]
        if (line.isInstrumental) return NO_WORDS
        return line.text.replace(Whitespace, " ").trim().ifEmpty { NO_WORDS }
    }

    private companion object {
        val Whitespace = "\\s+".toRegex()
    }
}

/**
 * What the lyric line shows. The player fills it in once, and each player design reads it where it
 * draws its progress bar.
 */
@Stable
class PlayerLyricLineState {
    private var lyrics by mutableStateOf<TimedLyrics?>(null)
    private var syncOffsetMs by mutableLongStateOf(0L)

    var onClick: () -> Unit by mutableStateOf({})
        private set

    /** Whether the song has timed lyrics to show. */
    val isVisible: Boolean get() = lyrics != null

    fun textAt(positionMs: Long): String = lyrics?.textAt(positionMs + syncOffsetMs).orEmpty()

    internal fun clear() {
        lyrics = null
    }

    @Composable
    internal fun Fill(
        enabled: Boolean,
        fetchMissing: Boolean,
        mediaMetadata: MediaMetadata?,
        lyricsEntity: LyricsEntity?,
        syncOffset: Int,
        onClick: () -> Unit,
    ) {
        val source = lyricsEntity?.takeIf { enabled && it.id == mediaMetadata?.id }?.lyrics
        val parsed by produceState<TimedLyrics?>(initialValue = null, source) {
            value = source?.let { withContext(Dispatchers.Default) { parseTimedLyrics(it) } }
        }
        val visibleLyrics = parsed.takeIf { source != null }
        SideEffect {
            lyrics = visibleLyrics
            syncOffsetMs = syncOffset.toLong()
            this@PlayerLyricLineState.onClick = onClick
        }
        DisposableEffect(this) {
            onDispose { clear() }
        }
        FetchMissingLyrics(
            active = enabled && fetchMissing,
            mediaMetadata = mediaMetadata,
            lyricsEntity = lyricsEntity,
        )
    }
}

val LocalPlayerLyricLineState = staticCompositionLocalOf { PlayerLyricLineState() }

private fun parseTimedLyrics(source: String): TimedLyrics? {
    val lyrics = LyricsUtils.normalizeLyricsText(source)
    if (lyrics.isBlank() || lyrics == LyricsEntity.LYRICS_NOT_FOUND) return null
    val isTtml = LyricsUtils.isTtml(lyrics)
    if (!isTtml && !LyricsUtils.isLineSyncedLrc(lyrics)) return null
    val lines =
        try {
            if (isTtml) LyricsUtils.parseTtml(lyrics) else LyricsUtils.parseLyrics(lyrics)
        } catch (error: Exception) {
            Timber.w(error, "Lyrics could not be read for the player's lyric line")
            return null
        }
    if (lines.none { it.time > 0L && it.text.isNotBlank() }) return null
    return TimedLyrics(lines = lines.sortedBy { it.time }, leadMs = if (isTtml) 0L else LINE_LEAD_MS)
}

/** Looks up lyrics for the open player, as the lyrics screen does, so the line needs no visit there first. */
@Composable
private fun FetchMissingLyrics(
    active: Boolean,
    mediaMetadata: MediaMetadata?,
    lyricsEntity: LyricsEntity?,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val metadata by rememberUpdatedState(mediaMetadata)
    LaunchedEffect(active, mediaMetadata?.id, lyricsEntity?.lyrics) {
        val song = metadata ?: return@LaunchedEffect
        if (!active || song.isPodcast || !lyricsEntity.needsRemoteFetch()) return@LaunchedEffect
        delay(FETCH_DELAY_MS)
        try {
            withContext(Dispatchers.IO) {
                if (!database.lyrics(song.id).first().needsRemoteFetch()) return@withContext
                val fetched =
                    EntryPointAccessors
                        .fromApplication(context.applicationContext, LyricsHelperEntryPoint::class.java)
                        .lyricsHelper()
                        .getLyrics(song)
                if (!fetched.isConclusive) return@withContext
                database.query {
                    saveFetchedLyrics(
                        id = song.id,
                        lyrics = fetched.lyrics,
                        provider = fetched.providerName,
                        providerUrl = fetched.providerUrl,
                        providerAuthor = fetched.author,
                        providerAuthorUrl = fetched.authorUrl,
                    )
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "Lyrics could not be fetched for the player's lyric line")
        }
    }
}

/** The line being sung, in one row directly above the progress bar. Takes no space without timed lyrics. */
@Composable
internal fun PlayerLyricLine(
    positionMs: Long,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val state = LocalPlayerLyricLineState.current
    val animationsDisabled = LocalAnimationsDisabled.current
    AnimatedVisibility(
        visible = state.isVisible,
        enter = if (animationsDisabled) EnterTransition.None else expandVertically() + fadeIn(),
        exit = if (animationsDisabled) ExitTransition.None else shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(PlayerLyricLineHeight)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        onClickLabel = stringResource(R.string.lyrics),
                        role = Role.Button,
                        onClick = state.onClick,
                    ),
        ) {
            Crossfade(
                targetState = state.textAt(positionMs),
                animationSpec = if (animationsDisabled) snap() else tween(LINE_FADE_MS),
                label = "playerLyricLine",
            ) { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                    maxLines = 1,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .basicMarquee(iterations = 1, initialDelayMillis = 800),
                )
            }
        }
    }
}
