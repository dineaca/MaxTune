/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.canvas.models

/** Looping, silent HLS clips of an artist. Both are set; one stands in for the other when it is missing. */
data class ArtistMotion(
    val squareUrl: String,
    val wideUrl: String,
)
