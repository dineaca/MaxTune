/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package moe.rukamori.archivetune.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.GridThumbnailHeight
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.LibraryShortcut
import moe.rukamori.archivetune.constants.LibraryShortcutHiddenKey
import moe.rukamori.archivetune.constants.LibraryShortcutOrderKey
import moe.rukamori.archivetune.constants.LikedMorePlaylistBrowseIdKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.PermanentShuffleKey
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.constants.TopSize
import moe.rukamori.archivetune.constants.isLikedMoreSongsOffered
import moe.rukamori.archivetune.constants.visibleLibraryShortcuts
import moe.rukamori.archivetune.home.isFromYourLibraryShelf
import moe.rukamori.archivetune.ui.screens.library.libraryShortcutIconRes
import moe.rukamori.archivetune.ui.screens.library.libraryShortcutTitleRes
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.db.entities.PlaylistEntity
import moe.rukamori.archivetune.db.entities.PlaylistSongMap
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.extensions.togglePlayPause
import moe.rukamori.archivetune.home.HomeScreenState
import moe.rukamori.archivetune.home.homeSectionEntries
import moe.rukamori.archivetune.home.homeSectionTitleRes
import moe.rukamori.archivetune.home.reservedHomeSectionTitles
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.EpisodeItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.PodcastItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.models.SimilarRecommendation
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.EmptyPlaceholder
import moe.rukamori.archivetune.ui.component.CollectionDownloadActions
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.MediaDetailHero
import moe.rukamori.archivetune.ui.component.NavigationTitle
import moe.rukamori.archivetune.ui.component.SongListItem
import moe.rukamori.archivetune.ui.component.YouTubeGridItem
import moe.rukamori.archivetune.ui.component.YouTubeListItem
import moe.rukamori.archivetune.ui.menu.SongMenu
import moe.rukamori.archivetune.ui.menu.YouTubeAlbumMenu
import moe.rukamori.archivetune.ui.menu.YouTubeArtistMenu
import moe.rukamori.archivetune.ui.menu.YouTubePlaylistMenu
import moe.rukamori.archivetune.ui.menu.YouTubeSongMenu
import moe.rukamori.archivetune.ui.utils.HeaderDownloadItem
import moe.rukamori.archivetune.utils.collectYtSongsRecursively
import moe.rukamori.archivetune.utils.collectYtSongsInBatches
import moe.rukamori.archivetune.viewmodels.HomeViewModel
import java.time.LocalDateTime

/** Key of a "Similar to …" shelf's own page, reached from the shelf header's arrow. */
fun similarRecommendationSectionKey(recommendation: SimilarRecommendation): String =
    "$SIMILAR_SECTION_KEY_PREFIX${recommendation.title.id}"

private const val SIMILAR_SECTION_KEY_PREFIX = "${HomeSectionKeys.SIMILAR_RECOMMENDATIONS}:"

/**
 * Dedicated page for a Home shelf, reached from the shelf header's arrow.
 *
 * Reuses the shared [HomeViewModel] so the items match what Home already loaded, with no extra
 * fetch (the same pattern as [KeepListeningScreen]). Every shelf page has the same look: a hero with
 * Download all, Play and View downloads, then the shelf's content split into groups (Library items,
 * Songs, Playlists, Albums, …).
 *
 * - Play queues every song of every group, sub-playlists and albums included, in order or shuffled
 *   according to the Permanent shuffle setting.
 * - Tapping a song queues only the songs of its own group, starting with it; Permanent shuffle then
 *   shuffles the rest as for any new queue.
 */
@Composable
fun HomeSectionScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: HomeViewModel,
    sectionKey: String,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val database = LocalDatabase.current
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val (permanentShuffle) = rememberPreference(PermanentShuffleKey, false)

    val uiState = (screenState as? HomeScreenState.Success)?.uiState
    val quickPicksLabel = stringResource(R.string.quick_picks)
    val similarToLabel = stringResource(R.string.similar_to)

    val isQuickPicks = sectionKey == HomeSectionKeys.QUICK_PICKS
    val isForgottenFavorites = sectionKey == HomeSectionKeys.FORGOTTEN_FAVORITES
    val similarRecommendation: SimilarRecommendation? =
        remember(uiState, sectionKey) {
            if (sectionKey.startsWith(SIMILAR_SECTION_KEY_PREFIX)) {
                uiState?.similarRecommendations?.firstOrNull { recommendation ->
                    similarRecommendationSectionKey(recommendation) == sectionKey
                }
            } else {
                null
            }
        }
    val localSongs: List<Song> =
        remember(uiState, isQuickPicks, isForgottenFavorites) {
            when {
                uiState == null -> emptyList()
                isQuickPicks && uiState.quickPicksMode == QuickPicks.LAST_LISTEN -> uiState.quickPicks.distinctBy { it.id }
                isForgottenFavorites -> uiState.forgottenFavorites.distinctBy { it.id }
                else -> emptyList()
            }
        }
    val entry =
        if (uiState != null && !isQuickPicks && similarRecommendation == null) {
            homeSectionEntries(
                uiState,
                quickPicksLabel,
                reservedHomeSectionTitles(context::getString),
            ).firstOrNull { it.key == sectionKey }
        } else {
            null
        }
    val ytItems: List<YTItem> =
        remember(uiState, entry, isQuickPicks, similarRecommendation) {
            when {
                isQuickPicks && uiState != null && uiState.quickPicksMode == QuickPicks.QUICK_PICKS ->
                    uiState.remoteQuickPicks?.items.orEmpty().distinctBy { it.id }

                // "Your YouTube playlists" is a built-in shelf with no remote section, so its
                // playlists come straight from the account state; without this the expanded page
                // rendered nothing and had no play button.
                sectionKey == HomeSectionKeys.ACCOUNT_PLAYLISTS && uiState != null ->
                    uiState.accountPlaylists.distinctBy { it.id }

                similarRecommendation != null -> similarRecommendation.items.distinctBy { it.id }

                else -> entry?.remoteSection?.items.orEmpty().distinctBy { it.id }
            }
        }
    // "From your library" lists the app's own library items first, exactly as the Library tab's
    // shortcuts are configured (Settings > Library items): same order, same enabled set.
    val isLibraryShelf = entry?.remoteSection?.isFromYourLibraryShelf() == true
    val (shortcutOrderPreference) = rememberPreference(LibraryShortcutOrderKey, "")
    val (hiddenShortcuts) = rememberPreference(LibraryShortcutHiddenKey, emptySet<String>())
    val (likedMoreSongsEnabled) = rememberPreference(LikedMoreSongsKey, false)
    val (likedMorePlaylistBrowseId) = rememberPreference(LikedMorePlaylistBrowseIdKey, "")
    val (topSize) = rememberPreference(TopSize, "50")
    val likedMoreSongsTitle = stringResource(R.string.liked_more_songs)
    val likedMoreSongsDatabase = LocalDatabase.current
    val likedMoreSongsCount by remember(likedMoreSongsDatabase) {
        likedMoreSongsDatabase.likedMoreSongsCount()
    }.collectAsState(initial = 0)
    val likedMoreSongsOffered = isLikedMoreSongsOffered(likedMoreSongsEnabled, likedMoreSongsCount)
    val libraryShortcuts =
        remember(isLibraryShelf, shortcutOrderPreference, hiddenShortcuts, likedMoreSongsOffered) {
            if (isLibraryShelf) {
                visibleLibraryShortcuts(shortcutOrderPreference, hiddenShortcuts, likedMoreSongsOffered)
            } else {
                emptyList()
            }
        }
    val ytSongs = remember(ytItems) { ytItems.filterIsInstance<SongItem>() }
    val otherItems =
        remember(ytItems, isLibraryShelf, likedMorePlaylistBrowseId, likedMoreSongsTitle) {
            ytItems.filterNot { item ->
                item is SongItem ||
                    // The account's "Liked more songs" playlist is the online copy of the Library
                    // item of the same name, which the Library items group already lists.
                    (isLibraryShelf && item is PlaylistItem && item.isLikedMorePlaylist(likedMorePlaylistBrowseId, likedMoreSongsTitle))
            }
        }
    val playlistItems = remember(otherItems) { otherItems.filterIsInstance<PlaylistItem>() }
    val albumItems = remember(otherItems) { otherItems.filterIsInstance<AlbumItem>() }
    val artistItems = remember(otherItems) { otherItems.filterIsInstance<ArtistItem>() }
    val miscItems =
        remember(otherItems) {
            otherItems.filterNot { it is PlaylistItem || it is AlbumItem || it is ArtistItem }
        }

    val title =
        when {
            isQuickPicks -> quickPicksLabel
            similarRecommendation != null -> "$similarToLabel ${similarRecommendation.title.title}"
            else ->
                entry?.remoteTitle
                    ?: (entry?.titleRes ?: homeSectionTitleRes(sectionKey))?.let { stringResource(it) }.orEmpty()
        }

    // The "Songs" group: tapping one of them queues exactly this list.
    val queueItems =
        remember(localSongs, ytSongs) {
            if (localSongs.isNotEmpty()) {
                localSongs.map { it.toMediaItem() }
            } else {
                ytSongs.map { it.toMediaMetadata().toMediaItem() }
            }
        }

    val systemBarsTopPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()

    val hasSubContainers = otherItems.isNotEmpty()
    val loadingQueueMessage = stringResource(R.string.loading_songs_into_queue)
    val noResultsMessage = stringResource(R.string.no_results_found)
    val topSizeValue = topSize.toIntOrNull() ?: 50
    // Play: every song of every group, recursively (the Library items' songs, the shelf's own songs,
    // then the songs inside its playlists and albums). Sub-playlists are fetched one at a time and
    // appended as they arrive, so playback starts with the first batch.
    val playAll: () -> Unit = {
        val shuffle = permanentShuffle
        scope.launch {
            val needsLoading = hasSubContainers || libraryShortcuts.isNotEmpty()
            if (needsLoading) {
                AppToast.show(context, loadingQueueMessage, Toast.LENGTH_SHORT)
            }
            val seen = HashSet<String>()
            var started = false
            suspend fun emit(candidates: List<MediaItem>) {
                val batch = candidates.filter { seen.add(it.mediaId) }
                if (batch.isEmpty()) return
                val ordered = if (shuffle) batch.shuffled() else batch
                if (!started) {
                    playerConnection.playQueue(ListQueue(title = title, items = ordered))
                } else {
                    playerConnection.addToQueue(ordered)
                }
                started = true
            }

            val librarySongs =
                if (libraryShortcuts.isNotEmpty()) {
                    viewModel.libraryShortcutSongs(libraryShortcuts, topSizeValue)
                } else {
                    emptyList()
                }
            emit(librarySongs + queueItems)
            if (hasSubContainers) {
                collectYtSongsInBatches(otherItems, shuffle) { batch, _ -> emit(batch) }
            }
            if (!started) {
                AppToast.show(context, noResultsMessage, Toast.LENGTH_SHORT)
            }
        }
    }

    // "Similar to …" shelves can be saved to the library as an app playlist of the same name.
    val savedSimilarPlaylist by remember(similarRecommendation, title) {
        if (similarRecommendation != null) database.localPlaylistEntityByName(title) else flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val toggleSimilarInLibrary: (() -> Unit)? =
        if (similarRecommendation != null) {
            {
                val saved = savedSimilarPlaylist
                if (saved != null) {
                    database.query { delete(saved) }
                } else {
                    scope.launch {
                        AppToast.show(context, loadingQueueMessage, Toast.LENGTH_SHORT)
                        val songs = withContext(Dispatchers.IO) { collectYtSongsRecursively(ytItems) }
                        val songMetadata = songs.mapNotNull { it.metadata }
                        if (songMetadata.isEmpty()) {
                            AppToast.show(context, noResultsMessage, Toast.LENGTH_SHORT)
                            return@launch
                        }
                        val playlist = PlaylistEntity(name = title, bookmarkedAt = LocalDateTime.now())
                        database.transaction {
                            insert(playlist)
                            songMetadata.forEachIndexed { index, metadata ->
                                insert(metadata)
                                insert(
                                    PlaylistSongMap(
                                        playlistId = playlist.id,
                                        songId = metadata.id,
                                        position = index,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            null
        }

    // Group headers are shown whenever more than one group is listed; Library items always has one.
    val nonEmptyGroupCount =
        listOf(
            libraryShortcuts.isNotEmpty(),
            queueItems.isNotEmpty(),
            playlistItems.isNotEmpty(),
            albumItems.isNotEmpty(),
            artistItems.isNotEmpty(),
            miscItems.isNotEmpty(),
        ).count { it }
    val showGroupTitles = nonEmptyGroupCount > 1
    val hasContent = queueItems.isNotEmpty() || otherItems.isNotEmpty() || libraryShortcuts.isNotEmpty()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = GridThumbnailHeight + 24.dp),
        contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
    ) {
        if (hasContent) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                MediaDetailHero(
                    title = title,
                    thumbnailUrl =
                        localSongs.firstOrNull()?.song?.thumbnailUrl
                            ?: similarRecommendation?.title?.thumbnailUrl
                            ?: ytSongs.firstOrNull()?.thumbnail
                            ?: otherItems.firstOrNull()?.thumbnail,
                    fallbackIcon = R.drawable.music_note,
                    systemBarsTopPadding = systemBarsTopPadding,
                    metadata =
                        if (queueItems.isNotEmpty() && !hasSubContainers && libraryShortcuts.isEmpty()) {
                            pluralStringResource(R.plurals.n_song, queueItems.size, queueItems.size)
                        } else {
                            null
                        },
                    isAdded = savedSimilarPlaylist != null,
                    addContentDescription = R.string.add_to_library,
                    removeContentDescription = R.string.remove_from_library,
                    onShuffle = null,
                    onPlay = playAll,
                    onToggleAdd = toggleSimilarInLibrary,
                    additionalPrimaryActions = { contentColor ->
                        CollectionDownloadActions(navController, contentColor) {
                            (localSongs.map { it.toMediaItem() } + collectYtSongsRecursively(ytSongs + otherItems))
                                .distinctBy { it.mediaId }
                                .map { HeaderDownloadItem(it.mediaId, it.mediaMetadata.title?.toString().orEmpty()) }
                        }
                    },
                )
            }
        }

        if (libraryShortcuts.isNotEmpty()) {
            item(key = "library_items_title", span = { GridItemSpan(maxLineSpan) }) {
                NavigationTitle(stringResource(R.string.home_library_items))
            }
            items(
                items = libraryShortcuts,
                key = { "library_shortcut_${it.name}" },
                span = { GridItemSpan(maxLineSpan) },
                contentType = { "library_shortcut" },
            ) { shortcut ->
                val shortcutTitle =
                    if (shortcut == LibraryShortcut.MY_TOP) {
                        stringResource(R.string.top_songs_n, topSizeValue)
                    } else {
                        stringResource(libraryShortcutTitleRes(shortcut))
                    }
                androidx.compose.material3.ListItem(
                    headlineContent = { Text(shortcutTitle) },
                    leadingContent = {
                        Icon(
                            painter = painterResource(libraryShortcutIconRes(shortcut)),
                            contentDescription = null,
                        )
                    },
                    trailingContent = {
                        Icon(
                            painter = painterResource(R.drawable.arrow_forward),
                            contentDescription = null,
                        )
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { navController.navigate(libraryShortcutRoute(shortcut, topSize)) }
                            .animateItem(),
                )
            }
        }

        if (showGroupTitles && queueItems.isNotEmpty()) {
            item(key = "songs_title", span = { GridItemSpan(maxLineSpan) }) {
                NavigationTitle(stringResource(R.string.songs))
            }
        }

        itemsIndexed(
            items = localSongs,
            key = { _, song -> "local_song_${song.id}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) },
            contentType = { _, _ -> "local_song" },
        ) { index, song ->
            SongListItem(
                song = song,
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
                                            items = queueItems,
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

        itemsIndexed(
            items = ytSongs,
            key = { _, song -> "yt_song_${song.id}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) },
            contentType = { _, _ -> "yt_song" },
        ) { index, song ->
            YouTubeListItem(
                item = song,
                isActive = song.id == mediaMetadata?.id,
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
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = title,
                                        items = queueItems,
                                        startIndex = index,
                                    ),
                                )
                            }
                        }.animateItem(),
            )
        }

        // Non-song items grouped by kind ("Playlists", "Albums", …), mirroring how other mixed
        // content pages split their results. Titles are skipped when there is a single group.
        fun ytItemGroup(
            titleRes: Int,
            groupItems: List<YTItem>,
        ) {
            if (groupItems.isEmpty()) return
            if (showGroupTitles) {
                item(key = "group_title_$titleRes", span = { GridItemSpan(maxLineSpan) }) {
                    NavigationTitle(stringResource(titleRes))
                }
            }
            items(
                items = groupItems,
                key = { "yt_item_${it.id}" },
                contentType = { it::class },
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
                    coroutineScope = scope,
                    modifier =
                        Modifier
                            .combinedClickable(
                                onClick = {
                                    when (item) {
                                        is AlbumItem -> navController.navigate("album/${item.id}")
                                        is ArtistItem -> navController.navigate("artist/${item.id}")
                                        is PlaylistItem -> navController.navigate("online_playlist/${item.id}")
                                        is PodcastItem -> navController.navigate("podcast/${android.net.Uri.encode(item.browseId)}")
                                        else -> Unit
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
                                                    is AlbumItem ->
                                                        YouTubeAlbumMenu(
                                                            albumItem = item,
                                                            navController = navController,
                                                            onDismiss = menuState::dismiss,
                                                        )

                                                    is ArtistItem ->
                                                        YouTubeArtistMenu(
                                                            artist = item,
                                                            onDismiss = menuState::dismiss,
                                                        )

                                                    is PlaylistItem ->
                                                        YouTubePlaylistMenu(
                                                            playlist = item,
                                                            coroutineScope = scope,
                                                            onDismiss = menuState::dismiss,
                                                        )

                                                    else -> Unit
                                                }
                                            }
                                        }
                                    },
                            ).animateItem(),
                )
            }
        }

        ytItemGroup(R.string.playlists, playlistItems)
        ytItemGroup(R.string.albums, albumItems)
        ytItemGroup(R.string.artists, artistItems)
        ytItemGroup(R.string.podcast, miscItems)

        if (!hasContent) {
            item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                EmptyPlaceholder(
                    icon = R.drawable.music_note,
                    text = stringResource(R.string.no_results_found),
                )
            }
        }
    }

    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = navController::navigateUp) {
                Icon(
                    painterResource(R.drawable.arrow_back),
                    contentDescription = null,
                )
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

/** Whether this playlist is the account's online copy of "Liked more songs". */
private fun PlaylistItem.isLikedMorePlaylist(
    likedMoreBrowseId: String,
    likedMoreTitle: String,
): Boolean {
    val normalizedId = id.removePrefix("VL")
    val normalizedLikedMoreId = likedMoreBrowseId.removePrefix("VL")
    return (normalizedLikedMoreId.isNotBlank() && normalizedId == normalizedLikedMoreId) ||
        title.equals(likedMoreTitle, ignoreCase = true)
}

/** Destination of a Library shortcut, the same one its card on the Library tab opens. */
private fun libraryShortcutRoute(
    shortcut: LibraryShortcut,
    topSize: String,
): String =
    when (shortcut) {
        LibraryShortcut.LIKED -> "auto_playlist/liked"
        LibraryShortcut.LIKED_MORE -> "auto_playlist/liked_more"
        LibraryShortcut.DOWNLOADED -> "auto_playlist/downloaded"
        LibraryShortcut.CACHED -> "cache_playlist/cached"
        LibraryShortcut.LOCAL -> "auto_playlist/local"
        LibraryShortcut.MY_TOP -> "top_playlist/$topSize"
    }
