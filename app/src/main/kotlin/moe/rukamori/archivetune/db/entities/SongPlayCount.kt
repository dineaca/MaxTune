/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

/** Lifetime play count of one song, summed over every month recorded in `playCount`. */
data class SongPlayCount(
    val songId: String,
    val playCount: Long,
)
