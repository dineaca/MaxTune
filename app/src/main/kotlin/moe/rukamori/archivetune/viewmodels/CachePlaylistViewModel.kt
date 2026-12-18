/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.datasource.cache.Cache
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongPlayedShare
import moe.rukamori.archivetune.di.DownloadCache
import moe.rukamori.archivetune.di.PlayerCache
import moe.rukamori.archivetune.extensions.filterExplicit
import moe.rukamori.archivetune.extensions.filterVideo
import moe.rukamori.archivetune.utils.StoredSongSortKey
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.serializeSortChain
import moe.rukamori.archivetune.utils.sortedForStorage
import moe.rukamori.archivetune.utils.toStoredSongSortChain
import java.time.LocalDateTime
import javax.inject.Inject

@HiltViewModel
class CachePlaylistViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val savedStateHandle: SavedStateHandle,
        private val database: MusicDatabase,
        @PlayerCache private val playerCache: Cache,
        @DownloadCache private val downloadCache: Cache,
    ) : ViewModel() {
        private val _cachedSongs = MutableStateFlow<List<Song>>(emptyList())
        val cachedSongs: StateFlow<List<Song>> = _cachedSongs

        /** Lifetime play count per song id, used to sort cached songs by how often they were played. */
        val playCounts: StateFlow<Map<String, Long>> =
            database
                .songPlayCounts()
                .map { counts -> counts.associate { it.songId to it.playCount } }
                .flowOn(Dispatchers.IO)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

        /** Recorded plays and played share per song id, for sorting by the average share played. */
        val playedShares: StateFlow<Map<String, SongPlayedShare>> =
            database
                .songPlayedShares()
                .map { shares -> shares.associateBy { it.songId } }
                .flowOn(Dispatchers.IO)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

        /**
         * The chained sort of the screen that owns this view model. Like the Downloaded tab's, it
         * only lasts while that screen is open: it lives in the screen's saved state (so it survives
         * rotation and process death) and the next visit starts from the default chain. Kept per
         * screen rather than in a shared preference, so the Cached playlist and Manage cached songs
         * do not change each other's order.
         */
        val sortChain: StateFlow<List<StoredSongSortKey>> =
            savedStateHandle
                .getStateFlow(SortChainStateKey, "")
                .map { serialized -> serialized.toStoredSongSortChain() }
                .stateIn(
                    viewModelScope,
                    SharingStarted.Eagerly,
                    savedStateHandle.get<String>(SortChainStateKey).toStoredSongSortChain(),
                )

        /**
         * [cachedSongs] in [sortChain] order, sorted here (as the Downloaded tab sorts in its view
         * model) so the order, the sort values shown on each row and the play queue all come from
         * the same chain and play counts.
         */
        val sortedSongs: StateFlow<List<Song>> =
            combine(_cachedSongs, playCounts, playedShares, sortChain) { songs, counts, shares, chain ->
                songs.sortedForStorage(chain, counts, shares)
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

        fun setSortChain(chain: List<StoredSongSortKey>) {
            savedStateHandle[SortChainStateKey] = chain.serializeSortChain()
        }

        init {
            viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                    val hideVideo = context.dataStore.get(HideVideoKey, false)
                    val cachedIds = playerCache.keys.toSet()
                    val downloadedIds = downloadCache.keys.toSet()
                    val pureCacheIds = cachedIds.subtract(downloadedIds)

                    // Chunked because the query binds one variable per id and the playback cache
                    // grows with every song ever streamed; passing it whole throws "too many SQL
                    // variables" once it passes SQLite's limit, emptying the list.
                    val songs =
                        pureCacheIds
                            .chunked(SqlBatchSize)
                            .flatMap { chunk -> database.getSongsByIds(chunk) }

                    val completeSongs =
                        songs.filter {
                            val contentLength = it.format?.takeIf { format -> format.sourceId == null }?.contentLength
                            contentLength != null && playerCache.isCached(it.song.id, 0, contentLength)
                        }

                    if (completeSongs.isNotEmpty()) {
                        database.query {
                            completeSongs.forEach {
                                if (it.song.dateDownload == null) {
                                    update(it.song.copy(dateDownload = LocalDateTime.now()))
                                }
                            }
                        }
                    }

                    _cachedSongs.value =
                        completeSongs
                            .filter { it.song.dateDownload != null }
                            .sortedByDescending { it.song.dateDownload }
                            .filterExplicit(hideExplicit)
                            .filterVideo(hideVideo)

                    delay(1000)
                }
            }
        }

        fun removeSongFromCache(songId: String) {
            playerCache.removeResource(songId)
        }

        /** Evicts several songs off the main thread and drops them from the list right away. */
        fun removeSongsFromCache(songIds: Collection<String>) {
            val ids = songIds.toSet()
            if (ids.isEmpty()) return
            _cachedSongs.value = _cachedSongs.value.filterNot { it.id in ids }
            viewModelScope.launch(Dispatchers.IO) {
                ids.forEach(playerCache::removeResource)
            }
        }

        private companion object {
            /** Ids per `IN (…)` lookup, kept under SQLite's 999 bind-variable limit. */
            const val SqlBatchSize = 900

            const val SortChainStateKey = "cachedSongSortChain"
        }
    }
