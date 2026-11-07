/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:Suppress("UNUSED_EXPRESSION")

package moe.rukamori.archivetune.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.GridThumbnailHeight
import moe.rukamori.archivetune.constants.PermanentShuffleKey
import moe.rukamori.archivetune.extensions.togglePlayPause
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.EpisodeItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.PodcastItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.CollectionDownloadActions
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.MediaDetailHero
import moe.rukamori.archivetune.ui.component.NavigationTitle
import moe.rukamori.archivetune.ui.component.YouTubeGridItem
import moe.rukamori.archivetune.ui.component.YouTubeListItem
import moe.rukamori.archivetune.ui.component.shimmer.GridItemPlaceHolder
import moe.rukamori.archivetune.ui.component.shimmer.ShimmerHost
import moe.rukamori.archivetune.ui.component.shimmer.TextPlaceholder
import moe.rukamori.archivetune.ui.menu.YouTubeAlbumMenu
import moe.rukamori.archivetune.ui.menu.YouTubeArtistMenu
import moe.rukamori.archivetune.ui.menu.YouTubePlaylistMenu
import moe.rukamori.archivetune.ui.menu.YouTubeSongMenu
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.utils.HeaderDownloadItem
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.utils.collectYtSongsInBatches
import moe.rukamori.archivetune.utils.collectYtSongsRecursively
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.YouTubeBrowseViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun YouTubeBrowseScreen(
    navController: NavController,
    fallbackTitle: String? = null,
    viewModel: YouTubeBrowseViewModel = hiltViewModel(),
) {
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

    val browseResult by viewModel.result.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val hasError by viewModel.hasError.collectAsState()

    val coroutineScope = rememberCoroutineScope()
    val (permanentShuffle) = rememberPreference(PermanentShuffleKey, false)

    val browseTitle = browseResult?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle.orEmpty()
    val allItems =
        remember(browseResult) {
            browseResult
                ?.items
                .orEmpty()
                .flatMap { it.items }
                .distinctBy { it.id }
        }
    val songsOnly = remember(allItems) { allItems.isNotEmpty() && allItems.all { it is SongItem } }
    val context = LocalContext.current
    val loadingQueueMessage = stringResource(R.string.loading_songs_into_queue)
    val noResultsMessage = stringResource(R.string.no_results_found)
    // A browse page acts as a folder: playing it plays its own songs plus, recursively, the songs
    // of the sub-playlists/albums it lists. A songs-only page plays directly, like a playlist.
    val playAll: (shuffle: Boolean) -> Unit = { shuffle ->
        if (songsOnly) {
            val queueItems = allItems.filterIsInstance<SongItem>().map { it.toMediaMetadata().toMediaItem() }
            playerConnection.playQueue(
                ListQueue(
                    title = browseTitle,
                    items = if (shuffle) queueItems.shuffled() else queueItems,
                ),
            )
        } else {
            // Pages of sub-playlists such as "Mixed for you" hold dynamic mixes without a fixed
            // track list. Collecting every one of them before starting left the play button
            // silent for a long time (or for good when the page was left first), so the queue is
            // started with the first container that resolves and the rest is appended as it loads.
            coroutineScope.launch {
                AppToast.show(context, loadingQueueMessage, Toast.LENGTH_SHORT)
                var started = false
                collectYtSongsInBatches(allItems, shuffle) { batch, isFirst ->
                    if (isFirst) {
                        playerConnection.playQueue(ListQueue(title = browseTitle, items = batch))
                    } else {
                        playerConnection.addToQueue(batch)
                    }
                    started = true
                }
                if (!started) {
                    AppToast.show(context, noResultsMessage, Toast.LENGTH_SHORT)
                }
            }
        }
    }
    val systemBarsTopPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()

    val lazyGridState = rememberLazyGridState()
    // A single vertical grid: shelf titles and song rows span the full width, while album/playlist/
    // artist tiles flow two-or-more per row so the whole page scrolls vertically instead of each
    // shelf scrolling sideways on its own.
    LazyVerticalGrid(
        state = lazyGridState,
        columns = GridCells.Adaptive(minSize = GridThumbnailHeight + 24.dp),
        contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (isLoading && browseResult == null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ShimmerHost(
                    modifier = Modifier.animateItem(),
                ) {
                    TextPlaceholder(
                        height = 36.dp,
                        modifier =
                            Modifier
                                .padding(12.dp)
                                .width(250.dp),
                    )
                    LazyRow {
                        items(4) {
                            GridItemPlaceHolder()
                        }
                    }
                }
            }
        }

        if (!isLoading && (hasError || browseResult?.items.isNullOrEmpty())) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(24.dp)) {
                    Text(stringResource(if (hasError) R.string.error_unknown else R.string.no_results_found))
                    if (hasError) {
                        TextButton(onClick = viewModel::load) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
        }

        if (allItems.isNotEmpty()) {
            // Play button bar like the Liked songs page: horizontally centered on top, playing the
            // whole page (recursively through its sub-playlists when the content is mixed).
            item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                MediaDetailHero(
                    title = browseTitle,
                    thumbnailUrl = allItems.firstOrNull()?.thumbnail,
                    fallbackIcon = R.drawable.music_note,
                    systemBarsTopPadding = systemBarsTopPadding,
                    metadata =
                        if (songsOnly) {
                            pluralStringResource(R.plurals.n_song, allItems.size, allItems.size)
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
                            collectYtSongsRecursively(allItems).map {
                                HeaderDownloadItem(it.mediaId, it.mediaMetadata.title?.toString().orEmpty())
                            }
                        }
                    },
                )
            }
        }

        browseResult?.items?.fastForEach { section ->
            if (section.items.isNotEmpty()) {
                section.title?.let { title ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NavigationTitle(title)
                    }
                }
                if (section.items.all { item -> item is SongItem }) {
                    val sectionSongs = section.items.filterIsInstance<SongItem>()
                    itemsIndexed(
                        items = sectionSongs,
                        span = { _, _ -> GridItemSpan(maxLineSpan) },
                    ) { index, song ->
                        YouTubeListItem(
                            item = song,
                            isActive = mediaMetadata?.id == song.id,
                            isPlaying = isPlaying,
                            isSwipeable = false,
                            trailingContent = {
                                IconButton(
                                    onClick = {
                                        menuState.show {
                                            YouTubeSongMenu(
                                                song = song,
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }
                                    },
                                    onLongClick = {},
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.more_vert),
                                        contentDescription = null,
                                    )
                                }
                            },
                            modifier =
                                Modifier
                                    .clickable {
                                        if (song.id == mediaMetadata?.id) {
                                            playerConnection.player.togglePlayPause()
                                        } else {
                                            // Queue the whole listed shelf so the remaining songs
                                            // follow the tapped one instead of a lone radio seed.
                                            playerConnection.playQueue(
                                                ListQueue(
                                                    title =
                                                        section.title
                                                            ?: browseResult?.title
                                                            ?: fallbackTitle,
                                                    items = sectionSongs.map { it.toMediaMetadata().toMediaItem() },
                                                    startIndex = index,
                                                ),
                                            )
                                        }
                                    }.animateItem(),
                        )
                    }
                } else {
                    items(
                        items = section.items,
                    ) { item ->
                        YouTubeGridItem(
                            item = item,
                            isActive =
                                when (item) {
                                    is AlbumItem -> mediaMetadata?.album?.id == item.id
                                    else -> false
                                },
                            isPlaying = isPlaying,
                            fillMaxWidth = true,
                            coroutineScope = coroutineScope,
                            modifier =
                                Modifier
                                    .combinedClickable(
                                        onClick = {
                                            when (item) {
                                                is AlbumItem -> navController.navigate("album/${item.id}")
                                                is ArtistItem -> navController.navigate("artist/${item.id}")
                                                is PlaylistItem -> navController.navigate("online_playlist/${item.id}")
                                                is PodcastItem -> navController.navigate("podcast/${android.net.Uri.encode(item.browseId)}")
                                                is EpisodeItem -> {
                                                    playerConnection.playQueue(
                                                        ListQueue(
                                                            title = item.podcast?.name ?: item.title,
                                                            items = listOf(item.toMediaItem()),
                                                        ),
                                                    )
                                                }
                                                else -> item
                                            }
                                        },
                                        onLongClick =
                                            if (item is PodcastItem || item is EpisodeItem) {
                                                null
                                            } else {
                                                {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    menuState.show {
                                                        when (item) {
                                                            is SongItem -> {
                                                                YouTubeSongMenu(
                                                                    song = item,
                                                                    navController = navController,
                                                                    onDismiss = menuState::dismiss,
                                                                )
                                                            }

                                                            is AlbumItem -> {
                                                                YouTubeAlbumMenu(
                                                                    albumItem = item,
                                                                    navController = navController,
                                                                    onDismiss = menuState::dismiss,
                                                                )
                                                            }

                                                            is ArtistItem -> {
                                                                YouTubeArtistMenu(
                                                                    artist = item,
                                                                    onDismiss = menuState::dismiss,
                                                                )
                                                            }

                                                            is PlaylistItem -> {
                                                                YouTubePlaylistMenu(
                                                                    playlist = item,
                                                                    coroutineScope = coroutineScope,
                                                                    onDismiss = menuState::dismiss,
                                                                )
                                                            }

                                                            is PodcastItem, is EpisodeItem -> Unit
                                                        }
                                                    }
                                                }
                                            },
                                    ).animateItem(),
                        )
                    }
                }
            }
        }
    }

    TopAppBar(
        // Some browse responses (e.g. "From your library") carry no header title, so fall back to
        // the shelf title the user tapped on Home.
        title = { Text(browseResult?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle.orEmpty()) },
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
    )
}
