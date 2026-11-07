/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

/**
 * How much of one song its recorded plays covered: [plays] listen-history entries (`event` rows)
 * and the sum, over those plays, of the share of the song each one played (play time ÷ song
 * length, capped at 1). Plays shorter than the listen-history threshold are never recorded, so
 * they are not part of it.
 */
data class SongPlayedShare(
    val songId: String,
    val plays: Long,
    val playedFractionSum: Double,
)

/**
 * The average share of the song played per recorded play, from 0 to 1: every play weighs the
 * same, so each new play moves the average by its own share. Null without a recorded play.
 */
fun SongPlayedShare?.averagePlayedFraction(): Double? =
    this?.takeIf { it.plays > 0L }?.let { it.playedFractionSum / it.plays }
