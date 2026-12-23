/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.bestpart

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** How often one stretch of a song is replayed, compared with the rest of it (0 to 1). */
data class ReplaySample(
    val startMs: Long,
    val durationMs: Long,
    val intensity: Float,
)

data class TimedLine(
    val startMs: Long,
    val text: String,
)

/**
 * Finds the part of a song people like best: where listeners jump back to most often, or else the
 * chorus, which is the first of the lines the lyrics repeat most.
 */
internal object BestPartFinder {
    private class Peak(
        val startMs: Long,
        val isClear: Boolean,
    )

    /** Returns the position to play from, or null when nothing stands out. */
    fun find(
        samples: List<ReplaySample>,
        lines: List<TimedLine>,
        durationMs: Long,
    ): Long? {
        val latestStartMs = durationMs - MIN_REMAINING_MS
        if (latestStartMs <= 0L) return null
        // A curve of another length belongs to another version of the song, e.g. the music video
        // while a module plays the album version.
        val curveMs = samples.lastOrNull()?.let { it.startMs + it.durationMs } ?: 0L
        val peak = if (abs(curveMs - durationMs) <= MAX_DURATION_DIFFERENCE_MS) replayPeak(samples, curveMs) else null
        val sungLines = lines.filter { it.text.isNotBlank() }.sortedBy { it.startMs }

        val position =
            peak?.takeIf { it.isClear }?.let { snapToLine(it.startMs, sungLines) }
                ?: chorusStart(sungLines)
                ?: peak?.let { snapToLine(it.startMs, sungLines) }
        return position?.takeIf { it in 0L..latestStartMs }
    }

    /**
     * The intensity falls over the length of nearly every song, since most listeners start at the
     * beginning. The best part is therefore not the highest value but the one furthest above that
     * trend. The start and the end are left out: every curve has a spike at the very first sample.
     */
    private fun replayPeak(
        samples: List<ReplaySample>,
        curveMs: Long,
    ): Peak? {
        val introEndMs = max(MIN_INTRO_MS, (curveMs * INTRO_FRACTION).toLong())
        val outroStartMs = (curveMs * OUTRO_FRACTION).toLong()
        val part = samples.filter { it.startMs in introEndMs..outroStartMs }
        if (part.size < MIN_SAMPLES) return null

        val smoothed =
            part.indices.map { index ->
                part
                    .subList((index - 1).coerceAtLeast(0), (index + 2).coerceAtMost(part.size))
                    .map { it.intensity.toDouble() }
                    .average()
            }
        val meanIndex = (part.size - 1) / 2.0
        val meanIntensity = part.map { it.intensity.toDouble() }.average()
        val slope =
            part.indices.sumOf { (it - meanIndex) * (part[it].intensity - meanIntensity) } /
                part.indices.sumOf { (it - meanIndex) * (it - meanIndex) }
        val aboveTrend = smoothed.mapIndexed { index, value -> value - (meanIntensity + slope * (index - meanIndex)) }

        val peakIndex = aboveTrend.indices.maxBy { aboveTrend[it] }
        val height = aboveTrend[peakIndex]
        val range = part.maxOf { it.intensity } - part.minOf { it.intensity }
        if (height < MIN_PEAK_HEIGHT) return null

        // The part starts where the curve begins to climb towards the peak.
        var startIndex = peakIndex
        while (
            startIndex > 0 &&
            aboveTrend[startIndex - 1] > height / 2 &&
            part[peakIndex].startMs - part[startIndex - 1].startMs <= MAX_LEAD_IN_MS
        ) {
            startIndex--
        }
        return Peak(startMs = part[startIndex].startMs, isClear = height >= range * CLEAR_PEAK_FRACTION)
    }

    /** Where the block of repeated lines around the most repeated line is sung for the first time. */
    private fun chorusStart(lines: List<TimedLine>): Long? {
        val texts = lines.map { it.text.normalized() }
        val counts = texts.filter { it.length >= MIN_LINE_LENGTH }.groupingBy { it }.eachCount()
        val maxCount = counts.values.maxOrNull() ?: return null
        if (maxCount < 2) return null
        var index = texts.indexOfFirst { counts[it] == maxCount }
        while (
            index > 0 &&
            (counts[texts[index - 1]] ?: 0) >= 2 &&
            lines[index].startMs - lines[index - 1].startMs <= MAX_LINE_GAP_MS
        ) {
            index--
        }
        return lines[index].startMs
    }

    /** Starts at the beginning of a line instead of in the middle of one. */
    private fun snapToLine(
        positionMs: Long,
        lines: List<TimedLine>,
    ): Long =
        lines
            .minByOrNull { abs(it.startMs - positionMs) }
            ?.startMs
            ?.takeIf { abs(it - positionMs) <= MAX_SNAP_MS }
            ?: positionMs

    private fun String.normalized(): String = lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it == ' ' }.trim()

    private const val MIN_REMAINING_MS = 5_000L
    private const val MAX_DURATION_DIFFERENCE_MS = 5_000L
    private const val MIN_INTRO_MS = 8_000L
    private const val INTRO_FRACTION = 0.05
    private const val OUTRO_FRACTION = 0.9
    private const val MIN_SAMPLES = 10
    private const val MIN_PEAK_HEIGHT = 0.03
    private const val CLEAR_PEAK_FRACTION = 0.15
    private const val MAX_LEAD_IN_MS = 15_000L
    private const val MAX_SNAP_MS = 5_000L
    private const val MAX_LINE_GAP_MS = 12_000L
    private const val MIN_LINE_LENGTH = 4
}
