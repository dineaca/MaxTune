/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the player reads and what it hands to Android's audio output. Unknown values are null. */
data class AudioPathState(
    val sourceMimeType: String? = null,
    val sourceSampleRateHz: Int? = null,
    val sourceChannelCount: Int? = null,
    val sourceEncoding: Int? = null,
    val sourceBitrate: Int? = null,
    val decoderName: String? = null,
    val outputSampleRateHz: Int? = null,
    val outputEncoding: Int? = null,
    val offloaded: Boolean = false,
)

/** Follows the audio path of the player it is attached to, from the opened stream to the audio output. */
@OptIn(UnstableApi::class)
internal class AudioPathMonitor : AnalyticsListener {
    private val _state = MutableStateFlow(AudioPathState())
    val state: StateFlow<AudioPathState> = _state.asStateFlow()

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        _state.update {
            it.copy(
                sourceMimeType = format.sampleMimeType,
                sourceSampleRateHz = format.sampleRate.known(),
                sourceChannelCount = format.channelCount.known(),
                sourceEncoding = format.pcmEncoding.known(),
                sourceBitrate = format.bitrate.known(),
            )
        }
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        _state.update { it.copy(decoderName = decoderName) }
    }

    override fun onAudioDecoderReleased(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
    ) {
        _state.update { if (it.decoderName == decoderName) it.copy(decoderName = null) else it }
    }

    override fun onAudioTrackInitialized(
        eventTime: AnalyticsListener.EventTime,
        audioTrackConfig: AudioSink.AudioTrackConfig,
    ) {
        _state.update {
            it.copy(
                outputSampleRateHz = audioTrackConfig.sampleRate.known(),
                outputEncoding = audioTrackConfig.encoding.known(),
                offloaded = audioTrackConfig.offload,
            )
        }
    }

    override fun onAudioDisabled(
        eventTime: AnalyticsListener.EventTime,
        decoderCounters: DecoderCounters,
    ) {
        _state.update { AudioPathState(decoderName = it.decoderName) }
    }

    private fun Int.known(): Int? = takeIf { it > 0 }
}
