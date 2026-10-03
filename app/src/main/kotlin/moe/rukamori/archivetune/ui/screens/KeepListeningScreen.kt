/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package moe.rukamori.archivetune.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.IconButton
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import moe.rukamori.archivetune.extensions.togglePlayPause
import moe.rukamori.archivetune.ui.component.SongListItem
import moe.rukamori.archivetune.ui.menu.SongMenu
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.GridThumbnailHeight
import moe.rukamori.archivetune.constants.PermanentShuffleKey
import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.LocalItem
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.home.HomeScreenState
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.CollectionDownloadActions
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.MediaDetailHero
import moe.rukamori.archivetune.ui.component.NavigationTitle
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.utils.HeaderDownloadItem
import moe.rukamori.archivetune.utils.collectLocalSongsRecursively
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.HomeViewModel

/**
 * Full "Keep listening" view reached from the Home shelf's header arrow. The Home shelf itself is a
 * single scrollable row; here the same items are laid out as a two-tiles-per-row grid, mirroring the
 * "Your YouTube Playlists" destination ([AccountScreen]). The shared [HomeViewModel] instance is
 * reused so the items match what Home already loaded, with no extra fetch.
 *
 * Mixed content gets a play button bar on top (the same hero bar as the Liked songs page) that
 * plays the listed songs plus everything inside the listed albums/artists/playlists, and the items
 * are grouped by kind ("Songs", "Albums", …). A songs-only list plays directly, like a playlist.
 */
@Composable
fun KeepListeningScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: HomeViewModel,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val database = LocalDatabase.current
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val (permanentShuffle) = rememberPreference(PermanentShuffleKey, false)

    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    val keepListening = (screenState as? HomeScreenState.Success)?.uiState?.keepListening ?: emptyList()

    val songs = remember(keepListening) { keepListening.filterIsInstance<Song>() }
    val albums = remember(keepListening) { keepListening.filterIsInstance<Album>() }
    val artists = remember(keepListening) { keepListening.filterIsInstance<Artist>() }

    val title = stringResource(R.string.keep_listening)
    val hasSubContainers = keepListening.any { it !is Song }
    val playAll: (shuffle: Boolean) -> Unit = { shuffle ->
        if (!hasSubContainers) {
            val queueItems = songs.map { it.toMediaItem() }
            playerConnection.playQueue(
                ListQueue(
                    title = title,
                    items = if (shuffle) queueItems.shuffled() else queueItems,
                ),
            )
        } else {
            // Mixed shelf: play its songs plus everything inside its albums/artists/playlists.
            scope.launch {
                val queueItems = collectLocalSongsRecursively(database, keepListening)
                if (queueItems.isNotEmpty()) {
                    playerConnection.playQueue(
                        ListQueue(
                            title = title,
                            items = if (shuffle) queueItems.shuffled() else queueItems,
                        ),
                    )
                }
            }
        }
    }

    val nonEmptyGroupCount =
        listOf(songs.isNotEmpty(), albums.isNotEmpty(), artists.isNotEmpty()).count { it }
    val showGroupTitles = nonEmptyGroupCount > 1

    val systemBarsTopPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = GridThumbnailHeight + 24.dp),
        contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
    ) {
        if (keepListening.isNotEmpty()) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                MediaDetailHero(
                    title = title,
                    thumbnailUrl = keepListening.firstNotNullOfOrNull { it.thumbnailUrl },
                    fallbackIcon = R.drawable.music_note,
                    systemBarsTopPadding = systemBarsTopPadding,
                    metadata =
                        if (!hasSubContainers && songs.isNotEmpty()) {
                            pluralStringResource(R.plurals.n_song, songs.size, songs.size)
                        } else {
                            null
                        },
                    isAdded = false,
                    addContentDescription = R.string.add_to_queue,
                    removeContentDescription = R.string.remove_from_queue,
                    // No Shuffle button: Play follows the Permanent shuffle setting instead.
                    onShuffle = null,
                    onPlay = { playAll(permanentShuffle) },
                    onToggleAdd = null,
                    additionalPrimaryActions = { contentColor ->
                        CollectionDownloadActions(navController, contentColor) {
                            collectLocalSongsRecursively(database, keepListening).map {
                                HeaderDownloadItem(it.mediaId, it.mediaMetadata.title?.toString().orEmpty())
                            }
                        }
                    },
                )
            }
        }

        // Items grouped by kind, mirroring how other mixed content pages split their results.
        // Titles are skipped when there is a single group.
        fun localItemGroup(
            titleRes: Int,
            groupItems: List<LocalItem>,
        ) {
            if (groupItems.isEmpty()) return
            if (showGroupTitles) {
                item(key = "group_title_$titleRes", span = { GridItemSpan(maxLineSpan) }) {
                    NavigationTitle(stringResource(titleRes))
                }
            }
            items(
                items = groupItems,
                key = { item ->
                    when (item) {
                        is Song -> "song_${item.id}"
                        is Album -> "album_${item.id}"
                        is Artist -> "artist_${item.id}"
                        is Playlist -> "playlist_${item.id}"
                    }
                },
                contentType = { item -> item::class },
            ) { item ->
                LocalGridItem(
                    item = item,
                    mediaMetadata = mediaMetadata,
                    isPlaying = isPlaying,
                    navController = navController,
                    playerConnection = playerConnection,
                    menuState = menuState,
                    haptic = haptic,
                    scope = scope,
                )
            }
        }

        // Songs are listed as playlist rows (full width); albums and artists stay tiles.
        if (songs.isNotEmpty()) {
            if (showGroupTitles) {
                item(key = "group_title_songs", span = { GridItemSpan(maxLineSpan) }) {
                    NavigationTitle(stringResource(R.string.songs))
                }
            }
            itemsIndexed(
                items = songs,
                key = { _, song -> "song_${song.id}" },
                span = { _, _ -> GridItemSpan(maxLineSpan) },
                contentType = { _, _ -> "keep_listening_song" },
            ) { index, song ->
                SongListItem(
                    song = song,
                    showInLibraryIcon = true,
                    isActive = song.id == mediaMetadata?.id,
                    isPlaying = isPlaying,
                    trailingContent = {
                        IconButton(
                            onClick = {
                                menuState.show {
                                    SongMenu(
                                        originalSong = song,
                                        navController = navController,
                                        onDismiss = menuState::dismiss,
                                    )
                                }
                            },
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.more_vert),
                                contentDescription = null,
                            )
                        }
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (song.id == mediaMetadata?.id) {
                                        playerConnection.player.togglePlayPause()
                                    } else {
                                        playerConnection.playQueue(
                                            ListQueue(
                                                title = title,
                                                items = songs.map { it.toMediaItem() },
                                                startIndex = index,
                                            ),
                                        )
                                    }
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
                            ).animateItem(),
                )
            }
        }
        localItemGroup(R.string.albums, albums)
        localItemGroup(R.string.artists, artists)
    }

    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(
                onClick = navController::navigateUp,
                onLongClick = navController::backToMain,
            ) {
                Icon(
                    painterResource(R.drawable.arrow_back),
                    contentDescription = null,
                )
            }
        },
        scrollBehavior = scrollBehavior,
    )
}
