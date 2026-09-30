/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import moe.rukamori.archivetune.innertube.models.PlaylistItem

// YouTube Music names the account's liked-songs playlist "Liked Music" and tags it "Auto playlist".
// The app calls it "Liked songs" everywhere, and the tag is dropped: the list is not generated, it
// holds exactly the songs the user liked.

/** Whether [id] is YouTube Music's liked-songs playlist ("LM", or "VLLM" as a browse id). */
fun isYouTubeLikedMusicPlaylist(id: String?): Boolean = id?.removePrefix("VL") == "LM"

/** [title], or [likedSongsTitle] when [id] is the liked-songs playlist. */
fun likedMusicAwareTitle(
    id: String?,
    title: String,
    likedSongsTitle: String,
): String = if (isYouTubeLikedMusicPlaylist(id)) likedSongsTitle else title

/**
 * [subtitle], or for the liked-songs playlist only its song count: the "Auto playlist" tag (in
 * whatever language YouTube sends it) is removed, leaving `null` when nothing else remains.
 */
fun likedMusicAwareSubtitle(
    id: String?,
    subtitle: String?,
): String? {
    if (!isYouTubeLikedMusicPlaylist(id) || subtitle == null) return subtitle
    return subtitle
        .split("•")
        .map(String::trim)
        .filter { part -> part.any(Char::isDigit) }
        .joinToString(" • ")
        .ifBlank { null }
}

/**
 * The account's playlists with every playlist listed once.
 *
 * Entries are matched by id with or without the "VL" browse prefix, so the same playlist listed
 * under both id forms yields one tile. Distinct playlists that merely share a name (for example
 * several "Liked more songs" copies) are all kept, matching what the Library's Playlists tab shows.
 */
fun List<PlaylistItem>.distinctAccountPlaylists(): List<PlaylistItem> = distinctBy { it.id.removePrefix("VL") }

/**
 * The playlist as the app presents it: for the liked-songs playlist the title becomes
 * [likedSongsTitle] and the "Auto playlist" tag, which YouTube sends as the author or as the count
 * text, is removed. Every other playlist is returned unchanged.
 */
fun PlaylistItem.withLikedSongsLabel(likedSongsTitle: String): PlaylistItem =
    if (!isYouTubeLikedMusicPlaylist(id)) {
        this
    } else {
        copy(
            title = likedSongsTitle,
            author = null,
            songCountText = likedMusicAwareSubtitle(id, songCountText),
        )
    }
