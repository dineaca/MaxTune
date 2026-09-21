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
import androidx.media3.exoplayer.offline.Download
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.AutoPlaylistSongSortDescendingKey
import moe.rukamori.archivetune.constants.AutoPlaylistSongSortType
import moe.rukamori.archivetune.constants.AutoPlaylistSongSortTypeKey
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.constants.SongSortType
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.filterExplicit
import moe.rukamori.archivetune.extensions.filterVideo
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.utils.SyncUtils
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.reportException
import java.time.LocalDateTime
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AutoPlaylistViewModel
    @Inject
    constructor(
        @ApplicationContext context: Context,
        database: MusicDatabase,
        savedStateHandle: SavedStateHandle,
        private val syncUtils: SyncUtils,
        downloadUtil: DownloadUtil,
    ) : ViewModel() {
        val playlist = savedStateHandle.get<String>("playlist")!!
        val tab = savedStateHandle.get<String>("tab")

        private val _isRefreshing = MutableStateFlow(false)
        val isRefreshing = _isRefreshing.asStateFlow()

        private fun AutoPlaylistSongSortType.toSongSortType(): SongSortType =
            when (this) {
                AutoPlaylistSongSortType.CREATE_DATE -> SongSortType.CREATE_DATE
                AutoPlaylistSongSortType.NAME -> SongSortType.NAME
                AutoPlaylistSongSortType.ARTIST -> SongSortType.ARTIST
                AutoPlaylistSongSortType.PLAY_TIME -> SongSortType.PLAY_TIME
            }

        @OptIn(ExperimentalCoroutinesApi::class)
        val likedSongs =
            context.dataStore.data
                .map {
                    Triple(
                        it[AutoPlaylistSongSortTypeKey].toEnum(AutoPlaylistSongSortType.CREATE_DATE) to (
                            it[AutoPlaylistSongSortDescendingKey]
                                ?: true
                        ),
                        it[HideExplicitKey] ?: false,
                        it[HideVideoKey] ?: false,
                    )
                }.distinctUntilChanged()
                .flatMapLatest { (sortDesc, hideExplicit, hideVideo) ->
                    val (sortType, descending) = sortDesc
                    val songSortType = sortType.toSongSortType()
                    when (playlist) {
                        "liked" -> {
                            database.likedSongs(songSortType, descending, hideVideo).map { it.filterExplicit(hideExplicit) }
                        }

                        "liked_more" -> {
                            database.likedMoreSongs(songSortType, descending, hideVideo).map { it.filterExplicit(hideExplicit) }
                        }

                        "downloaded" -> {
                            downloadUtil.downloads.flatMapLatest { downloads ->
                                database
                                    .allSongs()
                                    .map { songs ->
                                        songs
                                            .filter { downloads[it.id]?.state == Download.STATE_COMPLETED }
                                            .sortedForAutoPlaylist(sortType, descending)
                                            .filterExplicit(hideExplicit)
                                            .filterVideo(hideVideo)
                                    }
                            }
                        }

                        "local" -> {
                            database.localSongs().map { songs ->
                                songs
                                    .sortedForAutoPlaylist(sortType, descending)
                                    .filterExplicit(hideExplicit)
                                    .filterVideo(hideVideo)
                            }
                        }

                        "recent" -> {
                            database.recentSongs(RecentSongsLimit).map { songs ->
                                // recentSongs() already emits most-recent-first, which matches the
                                // default (descending) create-date order of this screen.
                                val sorted =
                                    if (sortType == AutoPlaylistSongSortType.CREATE_DATE) {
                                        if (descending) songs else songs.reversed()
                                    } else {
                                        songs.sortedForAutoPlaylist(sortType, descending)
                                    }
                                sorted
                                    .filterExplicit(hideExplicit)
                                    .filterVideo(hideVideo)
                            }
                        }

                        else -> {
                            MutableStateFlow(emptyList())
                        }
                    }
                }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

        fun refresh() {
            if (_isRefreshing.value) return
            viewModelScope.launch(Dispatchers.IO) {
                _isRefreshing.value = true
                try {
                    when (playlist) {
                        "liked" -> syncUtils.syncLikedSongs()
                        "liked_more" -> syncUtils.uploadLikedMoreSongsToYouTube()
                        else -> Unit
                    }
                } catch (e: Exception) {
                    reportException(e)
                } finally {
                    _isRefreshing.value = false
                }
            }
        }

        fun syncLikedSongs() {
            refresh()
        }

        private fun List<Song>.sortedForAutoPlaylist(
            sortType: AutoPlaylistSongSortType,
            descending: Boolean,
        ): List<Song> {
            val sorted =
                when (sortType) {
                    AutoPlaylistSongSortType.CREATE_DATE -> {
                        sortedBy { it.song.dateDownload ?: it.song.inLibrary ?: LocalDateTime.MIN }
                    }

                    AutoPlaylistSongSortType.NAME -> {
                        sortedBy { it.song.title.lowercase() }
                    }

                    AutoPlaylistSongSortType.ARTIST -> {
                        sortedBy { song -> song.artists.joinToString(separator = "") { it.name }.lowercase() }
                    }

                    AutoPlaylistSongSortType.PLAY_TIME -> {
                        sortedBy { it.song.totalPlayTime }
                    }
                }
            return if (descending) sorted.reversed() else sorted
        }

        private companion object {
            const val RecentSongsLimit = 100
        }
    }
