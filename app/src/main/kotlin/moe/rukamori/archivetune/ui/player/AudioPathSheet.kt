/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import android.media.AudioFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.DeviceInfo
import androidx.media3.common.PlaybackParameters
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.SkipSilenceKey
import moe.rukamori.archivetune.db.entities.codecLabel
import moe.rukamori.archivetune.playback.AudioPathState
import moe.rukamori.archivetune.playback.bitperfect.BitPerfectStatus
import moe.rukamori.archivetune.utils.rememberPreference
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

private const val SEPARATOR = " · "

/** Shows the way the current song takes from its file to the headphones, and what changes it on the way. */
@Composable
fun AudioPathSheet() {
    val playerConnection = LocalPlayerConnection.current ?: return
    val service = playerConnection.service
    val path by service.audioPath.collectAsStateWithLifecycle()
    val bitPerfect by service.bitPerfectStatus.collectAsStateWithLifecycle()
    val outputDevice by service.activeAudioDevice.collectAsStateWithLifecycle()
    val equalizer by service.equalizerSettings.collectAsStateWithLifecycle()
    val normalizationFactor by service.audioNormalizationFactor.collectAsStateWithLifecycle()
    val playbackParameters by playerConnection.playbackParameters.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val storedFormat by playerConnection.currentFormat.collectAsStateWithLifecycle(initialValue = null)
    val skipSilence by rememberPreference(SkipSilenceKey, defaultValue = false)
    val format = storedFormat?.takeIf { it.id == mediaMetadata?.id }
    val playsRemotely = playerConnection.player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
    val unknown = stringResource(R.string.unknown)

    LaunchedEffect(service) {
        service.refreshActiveDevice()
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
    ) {
        Text(
            text = stringResource(R.string.audio_path),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )

        if (playsRemotely) {
            Text(
                text = stringResource(R.string.audio_path_remote),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        val effects =
            if (bitPerfect.active) {
                emptyList()
            } else {
                buildList {
                    if (equalizer.enabled) add(stringResource(R.string.equalizer))
                    if (normalizationFactor != 1f) {
                        add("${stringResource(R.string.audio_normalization)} (${normalizationFactor.toGainLabel()})")
                    }
                    if (playbackParameters != PlaybackParameters.DEFAULT) add(stringResource(R.string.tempo_and_pitch))
                    if (skipSilence) add(stringResource(R.string.skip_silence))
                }
            }

        AudioPathVerdict(
            bitPerfect = bitPerfect,
            changedBy = effects + stringResource(R.string.audio_path_mixer),
        )

        Column {
            AudioPathStep(
                iconRes = R.drawable.music_note,
                title = stringResource(R.string.audio_path_song),
                value =
                    path.sourceLabel(
                        fallbackCodec = format?.codecLabel(),
                        fallbackBitrate = format?.bitrate?.takeIf { it > 0 },
                        fallbackSampleRateHz = format?.sampleRate?.takeIf { it > 0 },
                    ) ?: unknown,
            )
            AudioPathStep(
                iconRes = R.drawable.input,
                title = stringResource(R.string.audio_path_decoder),
                value =
                    if (path.offloaded && !bitPerfect.active) {
                        stringResource(R.string.audio_path_offload)
                    } else {
                        path.decoderName ?: unknown
                    },
            )
            AudioPathStep(
                iconRes = R.drawable.equalizer,
                title = stringResource(R.string.audio_path_processing),
                value =
                    effects
                        .ifEmpty { listOf(stringResource(R.string.audio_path_no_effects)) }
                        .joinToString("\n"),
            )
            AudioPathStep(
                iconRes = R.drawable.volume_up,
                title = stringResource(R.string.audio_path_output),
                value =
                    if (bitPerfect.active) {
                        listOfNotNull(
                            bitPerfect.dacName,
                            bitPerfect.sampleRateHz.toRateLabel(),
                            "${bitPerfect.outputBits}-bit",
                        )
                    } else {
                        listOfNotNull(
                            outputDevice.name,
                            path.outputSampleRateHz?.toRateLabel(),
                            path.outputEncoding?.toBitDepth()?.let { "$it-bit" },
                        )
                    }.joinToString(SEPARATOR),
                isLast = true,
            )
        }
    }
}

@Composable
private fun AudioPathVerdict(
    bitPerfect: BitPerfectStatus,
    changedBy: List<String>,
) {
    val unchanged = bitPerfect.active && bitPerfect.exact
    val text =
        if (bitPerfect.active) {
            stringResource(
                if (bitPerfect.exact) R.string.usb_bit_perfect_status_active else R.string.usb_bit_perfect_status_inexact,
                bitPerfect.dacName.orEmpty(),
                bitPerfect.sampleRateHz.toKilohertz(),
                bitPerfect.outputBits,
            )
        } else {
            stringResource(R.string.audio_path_changed, changedBy.joinToString())
        }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (unchanged) colors.primaryContainer else colors.surfaceContainerHighest,
        contentColor = if (unchanged) colors.onPrimaryContainer else colors.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Icon(
                painter = painterResource(if (unchanged) R.drawable.check_circle else R.drawable.info),
                contentDescription = null,
            )
            Text(text = text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun AudioPathStep(
    @DrawableRes iconRes: Int,
    title: String,
    value: String,
    isLast: Boolean = false,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .semantics(mergeDescendants = true) {},
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxHeight(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (!isLast) {
                Spacer(
                    Modifier
                        .width(2.dp)
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
        Column(modifier = Modifier.weight(1f).padding(bottom = if (isLast) 0.dp else 20.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun AudioPathState.sourceLabel(
    fallbackCodec: String?,
    fallbackBitrate: Int?,
    fallbackSampleRateHz: Int?,
): String? =
    listOfNotNull(
        sourceMimeType?.toCodecLabel() ?: fallbackCodec,
        (sourceSampleRateHz ?: fallbackSampleRateHz)?.toRateLabel(),
        sourceEncoding?.toBitDepth()?.let { "$it-bit" },
        sourceChannelCount?.let { "$it ch" },
        (sourceBitrate ?: fallbackBitrate)?.let { "${it / 1000} kbps" },
    ).joinToString(SEPARATOR).takeIf { it.isNotEmpty() }

private fun String.toCodecLabel(): String =
    when (val subtype = substringAfter('/').lowercase(Locale.ROOT)) {
        "mp4a-latm" -> "AAC"
        "opus" -> "Opus"
        "vorbis" -> "Vorbis"
        "mpeg" -> "MP3"
        "raw" -> "PCM"
        "eac3" -> "E-AC-3"
        "eac3-joc" -> "Dolby Atmos"
        "ac3" -> "AC-3"
        else -> subtype.removePrefix("x-").uppercase(Locale.ROOT)
    }

private fun Int.toBitDepth(): Int? =
    when (this) {
        AudioFormat.ENCODING_PCM_8BIT -> 8
        AudioFormat.ENCODING_PCM_16BIT -> 16
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
        AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
        else -> null
    }

private fun Int.toKilohertz(): String =
    if (this % 1000 == 0) (this / 1000).toString() else String.format(Locale.getDefault(), "%.1f", this / 1000f)

private fun Int.toRateLabel(): String = "${toKilohertz()} kHz"

private fun Float.toGainLabel(): String {
    val gainDb = 20f * log10(coerceAtLeast(0.001f))
    val sign = if (gainDb < 0f) "−" else "+"
    return sign + String.format(Locale.getDefault(), "%.1f dB", abs(gainDb))
}
