/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import androidx.media3.common.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.LocalItem
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.EpisodeItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.innertube.utils.completed
import moe.rukamori.archivetune.models.toMediaMetadata

/**
 * Collects every playable song reachable from [items], in item order: songs and episodes
 * directly, plus the songs inside sub-playlists and albums, fetched remotely and recursively
 * flattened. Artists and podcasts are skipped because they are not finite song containers.
 * Sub-item fetches run in parallel; a failed fetch contributes nothing instead of failing the
 * whole collection. The result is deduplicated by media ID.
 */
suspend fun collectYtSongsRecursively(items: List<YTItem>): List<MediaItem> =
    coroutineScope {
        items
            .map { item ->
                async(Dispatchers.IO) {
                    when (item) {
                        is SongItem -> listOf(item.toMediaMetadata().toMediaItem())

                        is EpisodeItem -> listOf(item.toMediaItem())

                        is PlaylistItem -> fetchPlaylistSongs(item)

                        is AlbumItem ->
                            runCatching {
                                YouTube
                                    .album(item.id)
                                    .getOrNull()
                                    ?.songs
                                    .orEmpty()
                                    .map { it.toMediaMetadata().toMediaItem() }
                            }.getOrDefault(emptyList())

                        else -> emptyList()
                    }
                }
            }.awaitAll()
            .flatten()
            .distinctBy { it.mediaId }
    }

/**
 * Songs of a remote playlist. Dynamic playlists such as the "Mixed for you" mixes (radio playlists
 * with an `RD…` id) have no browsable track list, so when the playlist page yields nothing the
 * songs are taken from the playlist's watch queue instead, the same way playing it would.
 */
private suspend fun fetchPlaylistSongs(item: PlaylistItem): List<MediaItem> =
    withContext(Dispatchers.IO) {
        // A radio mix ("RD…") has no finite track list: browsing it either fails or pages through
        // continuations until the timeout, which kept "Mixed for you" from playing anything for a
        // long time. Its watch queue is what playing it uses, so go there directly.
        val isRadioMix = item.id.removePrefix("VL").startsWith("RD")
        val browsed =
            if (isRadioMix) {
                emptyList<SongItem>()
            } else {
                runCatching {
                    withTimeoutOrNull(PLAYLIST_BROWSE_TIMEOUT_MS) {
                        YouTube
                            .playlist(item.id.removePrefix("VL"))
                            .completed()
                            .getOrNull()
                            ?.songs
                    }.orEmpty()
                }.getOrDefault(emptyList())
            }
        val songs =
            browsed.ifEmpty {
                runCatching {
                    YouTube
                        .next(item.playEndpoint ?: WatchEndpoint(playlistId = item.id.removePrefix("VL")))
                        .getOrNull()
                        ?.items
                        .orEmpty()
                }.getOrDefault(emptyList())
            }
        songs.map { it.toMediaMetadata().toMediaItem() }
    }

private const val PLAYLIST_BROWSE_TIMEOUT_MS = 20_000L

/**
 * Streams every playable song reachable from [items] as it is fetched, so playback can begin
 * before every sub-playlist/album has loaded. Direct songs and episodes are emitted first as one
 * batch; each sub-playlist/album is then fetched and emitted as its own batch the moment it is
 * ready. [onBatch] is told whether the batch is the first non-empty one so the caller can start a
 * fresh queue for it and append the rest.
 *
 * This is the container-aware counterpart to [collectYtSongsRecursively]: those "Mixed for you" and
 * "Your YouTube playlists" shelves hold dynamic playlists with no fixed track list, so eagerly
 * collecting them all before starting made the play button appear to do nothing on large shelves.
 * Feeding the queue in batches starts playback quickly and keeps filling it in the background.
 *
 * When [shuffle] is set the container order and each fetched batch are shuffled; songs already seen
 * (by media ID) are skipped so a track shared across playlists is not queued twice. A failed fetch
 * contributes nothing instead of aborting the whole run.
 */
suspend fun collectYtSongsInBatches(
    items: List<YTItem>,
    shuffle: Boolean,
    onBatch: suspend (batch: List<MediaItem>, isFirst: Boolean) -> Unit,
) {
    val seen = HashSet<String>()
    var isFirst = true
    suspend fun emit(candidate: List<MediaItem>) {
        val batch = candidate.filter { seen.add(it.mediaId) }
        if (batch.isEmpty()) return
        onBatch(if (shuffle) batch.shuffled() else batch, isFirst)
        isFirst = false
    }

    val direct =
        items.mapNotNull { item ->
            when (item) {
                is SongItem -> item.toMediaMetadata().toMediaItem()
                is EpisodeItem -> item.toMediaItem()
                else -> null
            }
        }
    emit(direct)

    val containers =
        items
            .filter { it is PlaylistItem || it is AlbumItem }
            .let { if (shuffle) it.shuffled() else it }
    for (item in containers) {
        val songs =
            withContext(Dispatchers.IO) {
                runCatching {
                    when (item) {
                        is PlaylistItem -> fetchPlaylistSongs(item)

                        is AlbumItem ->
                            YouTube
                                .album(item.id)
                                .getOrNull()
                                ?.songs
                                .orEmpty()
                                .map { it.toMediaMetadata().toMediaItem() }

                        else -> emptyList()
                    }
                }.getOrDefault(emptyList())
            }
        emit(songs)
    }
}

/**
 * Collects every playable song reachable from local library [items], in item order: songs
 * directly, plus the songs of albums, playlists, and artists resolved from [database]. The
 * result is deduplicated by song ID.
 */
suspend fun collectLocalSongsRecursively(
    database: MusicDatabase,
    items: List<LocalItem>,
): List<MediaItem> =
    coroutineScope {
        items
            .map { item ->
                async(Dispatchers.IO) {
                    when (item) {
                        is Song -> listOf(item)
                        is Album -> database.albumSongs(item.id).first()
                        is Artist -> database.artistSongsByCreateDateAsc(item.id).first()
                        is Playlist -> database.getPlaylistSongs(item.id).map { it.song }
                    }
                }
            }.awaitAll()
            .flatten()
            .distinctBy { it.id }
            .map { it.toMediaItem() }
    }
