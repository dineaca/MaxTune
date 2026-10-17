/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.constants

import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.codecLabel
import moe.rukamori.archivetune.db.entities.containerLabel
import moe.rukamori.archivetune.db.entities.formattedBitrate
import moe.rukamori.archivetune.db.entities.formattedFileSize
import moe.rukamori.archivetune.db.entities.formattedSampleRate
import java.util.Locale

/**
 * Pieces of a song's stored audio format that can be shown on the player (while
 * [ShowCodecOnPlayerKey] is on) and in song lists (while [ShowBitrateInListsKey] is on). Each place
 * has its own order and its own set of hidden details.
 */
enum class AudioDetail : AutoBrowseEntry {
    CODEC,
    BITRATE,
    SAMPLE_RATE,
    FILE_SIZE,
    CONTAINER,
    LOUDNESS,
    ;

    override val entryName: String get() = name
}

val PlayerAudioDetailsOrderKey = stringPreferencesKey("playerAudioDetailsOrder")
val PlayerAudioDetailsHiddenKey = stringSetPreferencesKey("playerAudioDetailsHidden")
val ListAudioDetailsOrderKey = stringPreferencesKey("listAudioDetailsOrder")
val ListAudioDetailsHiddenKey = stringSetPreferencesKey("listAudioDetailsHidden")

/** Hidden on the player until changed: it keeps showing codec, bitrate, sample rate and file size. */
val DefaultHiddenPlayerAudioDetails: Set<String> =
    setOf(AudioDetail.CONTAINER.entryName, AudioDetail.LOUDNESS.entryName)

/** Hidden in song lists until changed: they keep showing only the bitrate. */
val DefaultHiddenListAudioDetails: Set<String> =
    AudioDetail.entries
        .filterNot { it == AudioDetail.BITRATE }
        .map { it.entryName }
        .toSet()

/** Shown details in their saved order. */
fun effectiveAudioDetails(
    orderStr: String?,
    hidden: Set<String>,
): List<AudioDetail> = effectiveAutoBrowseOrder(orderStr, hidden, AudioDetail.entries)

/** Text of one [detail], or null when the format does not know it. */
fun FormatEntity.audioDetailText(detail: AudioDetail): String? =
    when (detail) {
        AudioDetail.CODEC -> codecLabel().takeIf { it.isNotBlank() }
        AudioDetail.BITRATE -> formattedBitrate()
        AudioDetail.SAMPLE_RATE -> formattedSampleRate()
        AudioDetail.FILE_SIZE -> formattedFileSize().takeIf { it.isNotBlank() }
        AudioDetail.CONTAINER -> containerLabel().takeIf { it.isNotBlank() }
        AudioDetail.LOUDNESS -> loudnessDb?.let { String.format(Locale.US, "%.1f dB", it) }
    }

/** The known [details] of this format joined in order, or null when none is known. */
fun FormatEntity.audioDetailsText(details: List<AudioDetail>): String? =
    details
        .mapNotNull(::audioDetailText)
        .takeIf { it.isNotEmpty() }
        ?.joinToString(separator = " • ")
