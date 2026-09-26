/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.library

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.LocalDownloadUtil
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AlbumSortType
import moe.rukamori.archivetune.constants.GridThumbnailCornerRadius
import moe.rukamori.archivetune.constants.LibraryFilter
import moe.rukamori.archivetune.constants.LibraryChipHiddenKey
import moe.rukamori.archivetune.constants.LibraryMixSection
import moe.rukamori.archivetune.constants.LibraryMixSectionHiddenKey
import moe.rukamori.archivetune.constants.LibraryMixSectionOrderKey
import moe.rukamori.archivetune.constants.LibraryShortcut
import moe.rukamori.archivetune.constants.LibraryShortcutHiddenKey
import moe.rukamori.archivetune.constants.LibraryShortcutOrderKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.ShowSpotifyPlaylistsKey
import moe.rukamori.archivetune.constants.SongSortType
import moe.rukamori.archivetune.constants.toLibraryMixSectionOrder
import moe.rukamori.archivetune.constants.toLibraryShortcutOrder
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.spotify.SpotifyLibraryViewModel
import moe.rukamori.archivetune.spotify.SpotifyMapper
import moe.rukamori.archivetune.spotify.models.SpotifyPlaylist
import moe.rukamori.archivetune.ui.component.AlbumGridItem
import moe.rukamori.archivetune.ui.component.ArtistGridItem
import moe.rukamori.archivetune.ui.component.ExpressivePullToRefreshBox
import moe.rukamori.archivetune.ui.component.GridItem
import moe.rukamori.archivetune.ui.component.ItemThumbnail
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.PlaylistGridItem
import moe.rukamori.archivetune.ui.component.SongGridItem
import moe.rukamori.archivetune.ui.menu.SongMenu
import moe.rukamori.archivetune.ui.screens.HomeSectionHeader
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.CachePlaylistViewModel
import moe.rukamori.archivetune.viewmodels.LibraryMixViewModel
import moe.rukamori.archivetune.viewmodels.LibraryTopMixEmptyReason
import moe.rukamori.archivetune.viewmodels.LibraryTopMixUiModel
import moe.rukamori.archivetune.viewmodels.LibraryTopMixesUiState
import moe.rukamori.archivetune.viewmodels.MostPlayedAlbumUiModel
import moe.rukamori.archivetune.viewmodels.MostPlayedAlbumUiState

/**
 * Title of a Library page section. Shared with the "Customize tab content" editor so the settings
 * list names each section the way the page does.
 */
@StringRes
fun libraryMixSectionTitleRes(section: LibraryMixSection): Int =
    when (section) {
        LibraryMixSection.MOST_PLAYED -> R.string.most_played_sort
        LibraryMixSection.SHORTCUTS -> R.string.library_section_shortcuts
        LibraryMixSection.RECENTLY_PLAYED -> R.string.recently_played
        LibraryMixSection.YOUR_PLAYLISTS -> R.string.your_playlists
        LibraryMixSection.SONGS -> R.string.songs
        LibraryMixSection.ARTISTS -> R.string.artists
        LibraryMixSection.ALBUMS -> R.string.albums
    }

@DrawableRes
fun libraryMixSectionIconRes(section: LibraryMixSection): Int =
    when (section) {
        LibraryMixSection.MOST_PLAYED -> R.drawable.star
        LibraryMixSection.SHORTCUTS -> R.drawable.grid_view
        LibraryMixSection.RECENTLY_PLAYED -> R.drawable.history
        LibraryMixSection.YOUR_PLAYLISTS -> R.drawable.queue_music
        LibraryMixSection.SONGS -> R.drawable.music_note
        LibraryMixSection.ARTISTS -> R.drawable.person
        LibraryMixSection.ALBUMS -> R.drawable.album
    }

/**
 * Title of a shortcut card. [LibraryShortcut.MY_TOP] resolves to the bare "My Top" label; callers
 * append the configured size, as the card does ("My Top 50").
 */
@StringRes
fun libraryShortcutTitleRes(shortcut: LibraryShortcut): Int =
    when (shortcut) {
        LibraryShortcut.LIKED -> R.string.liked_songs
        LibraryShortcut.DOWNLOADED -> R.string.downloaded_songs
        LibraryShortcut.CACHED -> R.string.cached_songs
        LibraryShortcut.LOCAL -> R.string.local_songs
        LibraryShortcut.MY_TOP -> R.string.my_top
        LibraryShortcut.LIKED_MORE -> R.string.liked_more_songs
    }

@DrawableRes
fun libraryShortcutIconRes(shortcut: LibraryShortcut): Int =
    when (shortcut) {
        LibraryShortcut.LIKED -> R.drawable.favorite
        LibraryShortcut.DOWNLOADED -> R.drawable.offline
        LibraryShortcut.CACHED -> R.drawable.cached
        LibraryShortcut.LOCAL -> R.drawable.snippet_folder
        LibraryShortcut.MY_TOP -> R.drawable.trending_up
        LibraryShortcut.LIKED_MORE -> R.drawable.favorite_add
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryMixScreen(
    navController: NavController,
    filterContent: (@Composable () -> Unit)?,
    selectedTagIds: Set<String>,
    onTabSelected: (LibraryFilter) -> Unit,
    viewModel: LibraryMixViewModel = hiltViewModel(),
    spotifyLibraryViewModel: SpotifyLibraryViewModel = hiltViewModel(),
    cachePlaylistViewModel: CachePlaylistViewModel = hiltViewModel(),
) {
    val haptic = LocalHapticFeedback.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val showMessage: (String) -> Unit =
        remember(coroutineScope, snackbarHostState) {
            { message ->
                coroutineScope.launch { snackbarHostState.showSnackbar(message) }
                Unit
            }
        }
    val database = LocalDatabase.current

    val likedSongsCount by database.likedSongsCount().collectAsState(initial = 0)
    val likedMoreSongsCount by database.likedMoreSongsCount().collectAsState(initial = 0)
    val localSongsCount by database.localSongsCount().collectAsState(initial = 0)
    val downloadUtil = LocalDownloadUtil.current
    val downloads by downloadUtil.downloads.collectAsState()
    val downloadedSongsCount =
        remember(downloads) {
            downloads.values.count { it.state == Download.STATE_COMPLETED }
        }
    val cachedSongs by cachePlaylistViewModel.cachedSongs.collectAsState()
    val (likedMoreSongsEnabled) = rememberPreference(LikedMoreSongsKey, false)
    val recentSongs by database.recentSongs(15).collectAsState(initial = emptyList())
    val librarySongs by database
        .songs(SongSortType.CREATE_DATE, descending = true)
        .collectAsState(initial = emptyList())
    val libraryAlbums by database
        .albums(AlbumSortType.CREATE_DATE, descending = true)
        .collectAsState(initial = emptyList())
    val topSize by viewModel.topValue.collectAsStateWithLifecycle(initialValue = "50")
    val myTopTitle = stringResource(R.string.my_top)
    val topPlaylistTitle = remember(myTopTitle, topSize) { "$myTopTitle $topSize" }
    val topPlaylistSongs by remember(topSize) {
        database.mostPlayedSongs(0, topSize.toIntOrNull() ?: 50)
    }.collectAsState(initial = emptyList())

    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val mostPlayedAlbumUiState by viewModel.mostPlayedAlbumUiState.collectAsStateWithLifecycle()
    val topMixesUiState by viewModel.topMixesUiState.collectAsStateWithLifecycle()
    val spotifyPlaylists by spotifyLibraryViewModel.playlists.collectAsStateWithLifecycle()
    val (showSpotifyPlaylists) = rememberPreference(ShowSpotifyPlaylistsKey, false)
    val (hiddenLibraryContent) = rememberPreference(LibraryChipHiddenKey, emptySet<String>())
    // "Your playlists" opens the Playlists tab, or the Spotify one when Playlists is hidden.
    val playlistTarget =
        if (LibraryFilter.PLAYLISTS.name !in hiddenLibraryContent) LibraryFilter.PLAYLISTS else LibraryFilter.SPOTIFY

    // Which sections this page shows, and in what order, is configured under Settings > Appearance >
    // Customize tab content > Library tab > Library.
    val (sectionOrderPreference) = rememberPreference(LibraryMixSectionOrderKey, "")
    val (hiddenSections) = rememberPreference(LibraryMixSectionHiddenKey, emptySet<String>())
    val (shortcutOrderPreference) = rememberPreference(LibraryShortcutOrderKey, "")
    val (hiddenShortcuts) = rememberPreference(LibraryShortcutHiddenKey, emptySet<String>())
    val visibleSections =
        remember(sectionOrderPreference, hiddenSections) {
            sectionOrderPreference
                .toLibraryMixSectionOrder()
                // The shortcuts section has no switch of its own: it is hidden by hiding its cards.
                .filter { section -> section == LibraryMixSection.SHORTCUTS || section.name !in hiddenSections }
        }
    val visibleShortcuts =
        remember(shortcutOrderPreference, hiddenShortcuts, likedMoreSongsEnabled) {
            shortcutOrderPreference
                .toLibraryShortcutOrder()
                .filter { shortcut ->
                    shortcut.name !in hiddenShortcuts &&
                        (shortcut != LibraryShortcut.LIKED_MORE || likedMoreSongsEnabled)
                }
        }

    val filteredPlaylistIds by database
        .playlistIdsByTags(
            if (selectedTagIds.isEmpty()) emptyList() else selectedTagIds.toList(),
        ).collectAsState(initial = emptyList())

    val visiblePlaylists =
        remember(playlists, selectedTagIds, filteredPlaylistIds) {
            playlists.filter { playlist ->
                val name = playlist.playlist.name
                val matchesName = !name.contains("episode", ignoreCase = true)
                val matchesTags = selectedTagIds.isEmpty() || playlist.id in filteredPlaylistIds
                matchesName && matchesTags
            }
        }
    val visibleSpotifyPlaylists =
        remember(showSpotifyPlaylists, spotifyPlaylists, hiddenLibraryContent) {
            if (showSpotifyPlaylists && LibraryFilter.SPOTIFY.name !in hiddenLibraryContent) {
                spotifyPlaylists
            } else {
                emptyList()
            }
        }

    LaunchedEffect(viewModel) {
        viewModel.topMixEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val playerAwareBottomPadding =
        LocalPlayerAwareWindowInsets.current
            .only(WindowInsetsSides.Bottom)
            .asPaddingValues()
            .calculateBottomPadding() + 12.dp

    Box(modifier = Modifier.fillMaxSize()) {
        ExpressivePullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.syncAllLibrary() },
            modifier = Modifier.fillMaxSize(),
            indicatorOffset = LibraryPullToRefreshIndicatorOffset,
        ) {
            LazyColumn(
                state = rememberLazyListState(),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                contentPadding =
                    PaddingValues(
                        top = LibraryHeaderContentPadding,
                        bottom = playerAwareBottomPadding,
                    ),
                modifier = Modifier.fillMaxSize(),
            ) {
                for (section in visibleSections) {
                    when (section) {
                        LibraryMixSection.MOST_PLAYED -> item(key = "most_played_album_spotlight", contentType = "spotlight") {
                            val state = mostPlayedAlbumUiState
                            if (state is MostPlayedAlbumUiState.Success) {
                                val album = state.album
                                val playAlbum =
                                    remember(album.tracks, playerConnection) {
                                        {
                                            playerConnection.playQueue(
                                                ListQueue(items = album.tracks.map { it.toMediaItem() }),
                                            )
                                        }
                                    }
                                val shuffleAlbum =
                                    remember(album.tracks, playerConnection) {
                                        {
                                            playerConnection.playQueue(
                                                ListQueue(items = album.tracks.shuffled().map { it.toMediaItem() }),
                                            )
                                        }
                                    }

                                MostPlayedAlbumSpotlightCard(
                                    album = album,
                                    onOpenAlbum = { navController.navigate("album/${album.id}") },
                                    onPlayAll = playAlbum,
                                    onShuffle = shuffleAlbum,
                                )
                            }
                        }

                        LibraryMixSection.SHORTCUTS -> {
                            if (visibleShortcuts.isNotEmpty()) item(key = "shortcuts_grid", contentType = "shortcuts_grid") {
                                val tracksLabel = stringResource(R.string.tracks_label)
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    // Two cards per row, in the configured order; an odd last card keeps its
                                    // half width.
                                    visibleShortcuts.chunked(2).forEach { rowShortcuts ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            rowShortcuts.forEach { shortcut ->
                                                when (shortcut) {
                                                    LibraryShortcut.LIKED ->
                                                        ShortcutCard(
                                                            title = stringResource(R.string.liked_songs),
                                                            countText = "$likedSongsCount $tracksLabel",
                                                            iconRes = libraryShortcutIconRes(shortcut),
                                                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                                                            iconColor = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = { navController.navigate("auto_playlist/liked") },
                                                        )

                                                    LibraryShortcut.DOWNLOADED ->
                                                        ShortcutCard(
                                                            title = stringResource(R.string.downloaded_songs),
                                                            countText = "$downloadedSongsCount $tracksLabel",
                                                            iconRes = libraryShortcutIconRes(shortcut),
                                                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                                            iconColor = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = { navController.navigate("auto_playlist/downloaded") },
                                                        )

                                                    LibraryShortcut.CACHED ->
                                                        ShortcutCard(
                                                            title = stringResource(R.string.cached_songs),
                                                            countText = "${cachedSongs.size} $tracksLabel",
                                                            iconRes = libraryShortcutIconRes(shortcut),
                                                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                                                            iconColor = MaterialTheme.colorScheme.tertiary,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = { navController.navigate("cache_playlist/cached") },
                                                        )

                                                    LibraryShortcut.LOCAL ->
                                                        ShortcutCard(
                                                            title = stringResource(R.string.local_songs),
                                                            countText = "$localSongsCount $tracksLabel",
                                                            iconRes = libraryShortcutIconRes(shortcut),
                                                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                                            iconColor = MaterialTheme.colorScheme.secondary,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = { navController.navigate("auto_playlist/local") },
                                                        )

                                                    LibraryShortcut.MY_TOP ->
                                                        ShortcutCard(
                                                            title = topPlaylistTitle,
                                                            countText = "${topPlaylistSongs.size} $tracksLabel",
                                                            iconRes = libraryShortcutIconRes(shortcut),
                                                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                                            iconColor = MaterialTheme.colorScheme.secondary,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = { navController.navigate("top_playlist/$topSize") },
                                                        )

                                                    LibraryShortcut.LIKED_MORE ->
                                                        ShortcutCard(
                                                            title = stringResource(R.string.liked_more_songs),
                                                            countText = "$likedMoreSongsCount $tracksLabel",
                                                            iconRes = libraryShortcutIconRes(shortcut),
                                                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                                                            iconColor = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier.weight(1f),
                                                            onClick = { navController.navigate("auto_playlist/liked_more") },
                                                        )
                                                }
                                            }
                                            if (rowShortcuts.size < 2) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            if (supportArchiveTuneAvailable) {
                                item(key = "support_archive_tune", contentType = "support_ad") {
                                    SupportArchiveTuneSection(
                                        onMessage = showMessage,
                                        modifier = Modifier.padding(horizontal = 24.dp),
                                    )
                                }
                            }
                        }

                        LibraryMixSection.RECENTLY_PLAYED -> if (recentSongs.isNotEmpty()) {
                            item(key = "recently_played") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HomeSectionHeader(
                                        title = stringResource(R.string.recently_played),
                                        onClick = { navController.navigate("auto_playlist/recent") },
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        items(
                                            items = recentSongs,
                                            key = { it.id },
                                        ) { song ->
                                            SongGridItem(
                                                song = song,
                                                isActive = song.id == mediaMetadata?.id,
                                                isPlaying = isPlaying,
                                                modifier =
                                                    Modifier
                                                        .combinedClickable(
                                                            onClick = {
                                                                playerConnection.playQueue(ListQueue(items = listOf(song.toMediaItem())))
                                                            },
                                                            onLongClick = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                menuState.show {
                                                                    SongMenu(
                                                                        originalSong = song,
                                                                        navController = navController,
                                                                        onDismiss = menuState::dismiss,
                                                                    )
                                                                }
                                                            },
                                                        ),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // "Top mixes for you" moved to the Home screen as its default first shelf; it is no
                        // longer shown here on the Library tab.

                        LibraryMixSection.YOUR_PLAYLISTS -> {
                            val playlistTagFilterContent = filterContent
                            if (playlistTagFilterContent != null) {
                                item(key = "playlist_tag_filters") {
                                    playlistTagFilterContent()
                                }
                            }

                            // Playlists Row
                            if (visiblePlaylists.isNotEmpty() || visibleSpotifyPlaylists.isNotEmpty()) {
                                item(key = "your_playlists") {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        HomeSectionHeader(
                                            title = stringResource(R.string.your_playlists),
                                            onClick = { onTabSelected(playlistTarget) },
                                            actionText = stringResource(R.string.see_all),
                                        )

                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            items(
                                                items = visiblePlaylists.take(8),
                                                key = { playlist -> "playlist_${playlist.id}" },
                                                contentType = { "library_playlist" },
                                            ) { playlist ->
                                                PlaylistGridItem(
                                                    playlist = playlist,
                                                    modifier =
                                                        Modifier
                                                            .combinedClickable(
                                                                onClick = {
                                                                    if (!playlist.playlist.isEditable && playlist.songCount == 0 &&
                                                                        playlist.playlist.remoteSongCount != 0
                                                                    ) {
                                                                        navController.navigate("online_playlist/${playlist.playlist.browseId}")
                                                                    } else {
                                                                        navController.navigate("local_playlist/${playlist.id}")
                                                                    }
                                                                },
                                                                onLongClick = {
                                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                    coroutineScope.launch {
                                                                        database.playlistSongs(playlist.id).firstOrNull()?.let { songs ->
                                                                            if (songs.isNotEmpty()) {
                                                                                playerConnection.playQueue(
                                                                                    ListQueue(items = songs.map { it.song.toMediaItem() }),
                                                                                )
                                                                            }
                                                                        }
                                                                    }
                                                                },
                                                            ),
                                                )
                                            }

                                            items(
                                                items = visibleSpotifyPlaylists.take(8),
                                                key = { playlist -> "spotify_playlist_${playlist.id}" },
                                                contentType = { "library_spotify_playlist" },
                                            ) { playlist ->
                                                SpotifyPlaylistCompactCard(
                                                    playlist = playlist,
                                                    onClick = {
                                                        navController.navigate("spotify_playlist/${playlist.id}")
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        LibraryMixSection.SONGS -> if (librarySongs.isNotEmpty()) {
                            item(key = "your_songs") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HomeSectionHeader(
                                        title = stringResource(R.string.songs),
                                        onClick = { onTabSelected(LibraryFilter.SONGS) },
                                        actionText = stringResource(R.string.see_all),
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        items(
                                            items = librarySongs.take(10),
                                            key = { it.id },
                                        ) { song ->
                                            SongGridItem(
                                                song = song,
                                                isActive = song.id == mediaMetadata?.id,
                                                isPlaying = isPlaying,
                                                modifier =
                                                    Modifier
                                                        .combinedClickable(
                                                            onClick = {
                                                                playerConnection.playQueue(ListQueue(items = listOf(song.toMediaItem())))
                                                            },
                                                            onLongClick = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                menuState.show {
                                                                    SongMenu(
                                                                        originalSong = song,
                                                                        navController = navController,
                                                                        onDismiss = menuState::dismiss,
                                                                    )
                                                                }
                                                            },
                                                        ),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        LibraryMixSection.ARTISTS -> if (artists.isNotEmpty()) {
                            item(key = "your_artists") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HomeSectionHeader(
                                        title = stringResource(R.string.artists),
                                        onClick = { onTabSelected(LibraryFilter.ARTISTS) },
                                        actionText = stringResource(R.string.see_all),
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        items(
                                            items = artists.take(10),
                                            key = { it.id },
                                        ) { item ->
                                            ArtistGridItem(
                                                artist = item,
                                                modifier =
                                                    Modifier
                                                        .clickable {
                                                            navController.navigate("artist/${item.id}")
                                                        },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        LibraryMixSection.ALBUMS -> if (libraryAlbums.isNotEmpty()) {
                            item(key = "your_albums") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HomeSectionHeader(
                                        title = stringResource(R.string.albums),
                                        onClick = { onTabSelected(LibraryFilter.ALBUMS) },
                                        actionText = stringResource(R.string.see_all),
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        items(
                                            items = libraryAlbums.take(10),
                                            key = { it.id },
                                        ) { album ->
                                            AlbumGridItem(
                                                album = album,
                                                coroutineScope = coroutineScope,
                                                modifier =
                                                    Modifier
                                                        .clickable {
                                                            navController.navigate("album/${album.id}")
                                                        },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = playerAwareBottomPadding),
        )
    }
}

@Composable
private fun SpotifyPlaylistCompactCard(
    playlist: SpotifyPlaylist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbnailUrl = remember(playlist) { SpotifyMapper.getPlaylistThumbnail(playlist) }

    GridItem(
        title = playlist.name,
        subtitle = "${playlist.tracks?.total ?: 0} ${stringResource(R.string.tracks_label)}",
        badges = {
            Icon(
                painter = painterResource(R.drawable.spotify_icon),
                contentDescription = stringResource(R.string.spotify_account),
                tint = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .size(18.dp)
                        .padding(end = 2.dp),
            )
        },
        thumbnailContent = {
            ItemThumbnail(
                thumbnailUrl = thumbnailUrl,
                isActive = false,
                isPlaying = false,
                shape = RoundedCornerShape(GridThumbnailCornerRadius),
                modifier = Modifier.fillMaxSize(),
            )
        },
        modifier = modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun TopMixesForYouSection(
    state: LibraryTopMixesUiState,
    onRefresh: () -> Unit,
    onConfigureAi: () -> Unit,
    onPlayMix: (LibraryTopMixUiModel) -> Unit,
    onOpenMix: (LibraryTopMixUiModel) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state) {
        LibraryTopMixesUiState.Loading -> {
            TopMixesMessageSection(
                message = stringResource(R.string.library_top_mixes_loading),
                isRefreshing = true,
                onRefresh = onRefresh,
                showRefresh = false,
                modifier = modifier,
            )
        }

        is LibraryTopMixesUiState.Empty -> {
            TopMixesEmptySection(
                reason = state.reason,
                isRefreshing = state.isRefreshing,
                onRefresh = onRefresh,
                onConfigureAi = onConfigureAi,
                modifier = modifier,
            )
        }

        is LibraryTopMixesUiState.Error -> {
            TopMixesMessageSection(
                message = state.message,
                isRefreshing = false,
                onRefresh = onRefresh,
                showRefresh = true,
                modifier = modifier,
            )
        }

        is LibraryTopMixesUiState.Success -> {
            if (state.mixes.isEmpty()) {
                TopMixesMessageSection(
                    message = stringResource(R.string.library_top_mixes_no_recent_history),
                    isRefreshing = state.isRefreshing,
                    onRefresh = onRefresh,
                    showRefresh = true,
                    modifier = modifier,
                )
            } else {
                Column(modifier = modifier.fillMaxWidth()) {
                    TopMixesHeader(
                        isRefreshing = state.isRefreshing,
                        onRefresh = onRefresh,
                        showRefresh = true,
                        onOpenAll = onOpenAll,
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(
                            items = state.mixes,
                            key = { mix -> mix.id },
                            contentType = { "library_top_mix" },
                        ) { mix ->
                            LibraryTopMixCard(
                                mix = mix,
                                onPlay = { onPlayMix(mix) },
                                onOpen = { onOpenMix(mix) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopMixesMessageSection(
    message: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    showRefresh: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        TopMixesHeader(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            showRefresh = showRefresh,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 24.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TopMixesEmptySection(
    reason: LibraryTopMixEmptyReason,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onConfigureAi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        TopMixesHeader(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            showRefresh = reason != LibraryTopMixEmptyReason.AI_NOT_CONFIGURED,
        )
        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(32.dp),
            colors =
                CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text =
                        stringResource(
                            when (reason) {
                                LibraryTopMixEmptyReason.AI_NOT_CONFIGURED -> R.string.library_top_mixes_ai_not_configured_title
                                LibraryTopMixEmptyReason.NO_RECENT_HISTORY -> R.string.library_top_mixes_no_recent_history_title
                            },
                        ),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text =
                        stringResource(
                            when (reason) {
                                LibraryTopMixEmptyReason.AI_NOT_CONFIGURED -> R.string.library_top_mixes_ai_not_configured_desc
                                LibraryTopMixEmptyReason.NO_RECENT_HISTORY -> R.string.library_top_mixes_no_recent_history
                            },
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (reason == LibraryTopMixEmptyReason.AI_NOT_CONFIGURED) {
                    Button(onClick = onConfigureAi) {
                        Text(text = stringResource(R.string.library_top_mixes_configure_ai))
                    }
                } else {
                    FilledTonalButton(
                        onClick = onRefresh,
                        enabled = !isRefreshing,
                    ) {
                        Text(text = stringResource(R.string.library_top_mixes_refresh))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopMixesHeader(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    showRefresh: Boolean,
    onOpenAll: (() -> Unit)? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .then(
                    if (onOpenAll != null) {
                        Modifier.clickable(onClick = onOpenAll)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.top_mixes),
            style = MaterialTheme.typography.titleLargeEmphasized,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // The refresh button next to the arrow was removed; the mixes refresh on their own and the
        // expanded screen offers playback instead. isRefreshing/onRefresh/showRefresh are kept on
        // the signature so the existing call sites stay unchanged.
        Icon(
            painter = painterResource(id = R.drawable.arrow_forward),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun LibraryTopMixCard(
    mix: LibraryTopMixUiModel,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "LibraryTopMixCardScale",
    )

    Card(
        modifier =
            modifier
                .width(180.dp)
                .height(130.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onOpen,
                ),
        shape = RoundedCornerShape(32.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = mix.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = mix.description,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                    mix.tracks.take(3).forEach { track ->
                        val artworkUrl = track.thumbnailUrl
                        if (artworkUrl == null) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                            )
                        } else {
                            AsyncImage(
                                model = artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier =
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onPlay,
                    colors =
                        IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.play),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MostPlayedAlbumSpotlightCard(
    album: MostPlayedAlbumUiModel,
    onOpenAlbum: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val isDark =
        MaterialTheme.colorScheme.surface.let {
            ColorUtils.calculateLuminance(it.toArgb()) < 0.5
        }
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val spotlightBg =
        remember(surfaceContainer, primaryColor, isDark) {
            if (isDark) {
                Color(ColorUtils.blendARGB(surfaceContainer.toArgb(), primaryColor.toArgb(), 0.12f))
            } else {
                Color(ColorUtils.blendARGB(surfaceContainer.toArgb(), primaryColor.toArgb(), 0.08f))
            }
        }
    val trackCountText = pluralStringResource(R.plurals.n_song, album.trackCount, album.trackCount)
    val backgroundBrush =
        remember(spotlightBg) {
            Brush.verticalGradient(
                colors =
                    listOf(
                        spotlightBg,
                        spotlightBg.copy(alpha = 0.9f),
                    ),
            )
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(backgroundBrush)
                .clickable(onClick = onOpenAlbum)
                .padding(16.dp),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(primaryColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val thumbnailUrl = album.thumbnailUrl
                    if (thumbnailUrl != null) {
                        AsyncImage(
                            model = thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            painter = painterResource(id = R.drawable.album),
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(primaryColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.star),
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(10.dp),
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = stringResource(R.string.most_played_badge),
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    letterSpacing = 0.5.sp,
                                ),
                            color = primaryColor,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = album.title,
                        style =
                            MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = trackCountText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onPlayAll,
                    shape = CircleShape,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.play),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.play_all),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }

                IconButton(
                    onClick = onShuffle,
                    colors =
                        IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.shuffle),
                        contentDescription = stringResource(R.string.shuffle),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ShortcutCard(
    title: String,
    countText: String,
    iconRes: Int,
    containerColor: Color,
    iconColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "ShortcutCardScale",
    )

    val isDark =
        MaterialTheme.colorScheme.surface.let {
            ColorUtils.calculateLuminance(it.toArgb()) < 0.5
        }

    val surfaceContainerColor = MaterialTheme.colorScheme.surfaceContainer
    val finalBgColor =
        remember(surfaceContainerColor, iconColor, isDark) {
            if (isDark) {
                Color(ColorUtils.blendARGB(surfaceContainerColor.toArgb(), iconColor.toArgb(), 0.08f))
            } else {
                Color(ColorUtils.blendARGB(surfaceContainerColor.toArgb(), iconColor.toArgb(), 0.06f))
            }
        }

    val iconBgColor =
        remember(iconColor, isDark) {
            if (isDark) {
                iconColor.copy(alpha = 0.16f)
            } else {
                iconColor.copy(alpha = 0.10f)
            }
        }

    Box(
        modifier =
            modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.clip(RoundedCornerShape(26.dp))
                .background(finalBgColor)
                .clickable(
                    interactionSource = interactionSource,
                    onClick = onClick,
                ).padding(12.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(iconBgColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = countText,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
