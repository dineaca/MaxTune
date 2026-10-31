/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.menu

import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.PlaylistSongMap
import moe.rukamori.archivetune.innertube.YouTube

/**
 * Removes [entries] from their playlists, which may span several playlists. Each entry is removed
 * from its linked YouTube playlist first; only entries YouTube accepted, or whose playlist has no
 * YouTube copy, are then deleted locally so the two never drift apart.
 *
 * @return the entries that YouTube refused to remove and that were therefore kept.
 */
suspend fun removeSongsFromPlaylists(
    database: MusicDatabase,
    entries: List<PlaylistSongMap>,
): List<PlaylistSongMap> {
    if (entries.isEmpty()) return emptyList()

    val browseIdByPlaylistId = HashMap<String, String?>()
    for (playlistId in entries.asSequence().map { it.playlistId }.distinct()) {
        browseIdByPlaylistId[playlistId] = database.getPlaylistById(playlistId)?.playlist?.browseId
    }

    val failed = ArrayList<PlaylistSongMap>()
    val succeeded = ArrayList<PlaylistSongMap>(entries.size)
    for (entry in entries) {
        val browseId = browseIdByPlaylistId[entry.playlistId]
        if (browseId != null && removeSongFromRemotePlaylist(browseId, entry).isFailure) {
            failed += entry
        } else {
            succeeded += entry
        }
    }

    if (succeeded.isNotEmpty()) {
        database.withTransaction {
            val offsetByPlaylistId = HashMap<String, Int>()
            succeeded
                .sortedWith(compareBy<PlaylistSongMap> { it.playlistId }.thenBy { it.position })
                .forEach { entry ->
                    // Every earlier removal in the same playlist shifted this entry up by one.
                    val offset = offsetByPlaylistId.getOrPut(entry.playlistId) { 0 }
                    move(entry.playlistId, entry.position - offset, Int.MAX_VALUE)
                    delete(entry.copy(position = Int.MAX_VALUE))
                    offsetByPlaylistId[entry.playlistId] = offset + 1
                }
        }
    }
    return failed
}

suspend fun removeSongFromRemotePlaylist(
    playlistBrowseId: String,
    playlistSongMap: PlaylistSongMap,
): Result<Unit> =
    runCatching {
        val setVideoIds =
            playlistSongMap.setVideoId?.let(::listOf)
                ?: YouTube.playlistEntrySetVideoIds(playlistBrowseId, playlistSongMap.songId).getOrThrow()

        setVideoIds
            .distinct()
            .forEach { setVideoId ->
                YouTube.removeFromPlaylist(playlistBrowseId, playlistSongMap.songId, setVideoId).getOrThrow()
            }
    }
