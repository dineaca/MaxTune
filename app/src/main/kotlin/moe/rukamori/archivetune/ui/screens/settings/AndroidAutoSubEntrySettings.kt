/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoPlaylistsFolderHiddenKey
import moe.rukamori.archivetune.constants.AutoPlaylistsFolderOrderKey
import moe.rukamori.archivetune.constants.AutoTopLevelEntry
import moe.rukamori.archivetune.constants.LikedMorePlaylistBrowseIdKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.PlaylistSortType
import moe.rukamori.archivetune.constants.isLikedMoreAccountPlaylist
import moe.rukamori.archivetune.constants.isLikedMoreSongsOffered
import moe.rukamori.archivetune.db.entities.PlaylistEntity
import moe.rukamori.archivetune.home.normalizedShelfTitle
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberPreference

@Composable
fun AndroidAutoSubEntrySettings(
    navController: NavController,
    folder: String,
) {
    val titleRes =
        when (folder) {
            AutoTopLevelEntry.HOME.mediaId -> R.string.home
            AutoTopLevelEntry.PLAYLIST.mediaId -> R.string.playlists
            else -> R.string.android_auto_customize_layout
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(titleRes)) },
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
        },
    ) { innerPadding ->
        val modifier =
            Modifier
                .padding(top = innerPadding.calculateTopPadding())
                .windowInsetsPadding(
                    LocalPlayerAwareWindowInsets.current.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                )

        when (folder) {
            // Home is a folder in the browse tree now and is edited through the folder editor.
            AutoTopLevelEntry.PLAYLIST.mediaId -> {
                val database = LocalDatabase.current
                val libraryPlaylists by database
                    .playlists(PlaylistSortType.CUSTOM, descending = false)
                    .collectAsState(initial = emptyList())

                val (likedMoreSongsEnabled) = rememberPreference(LikedMoreSongsKey, false)
                val likedMoreSongsCount by remember(database) { database.likedMoreSongsCount() }.collectAsState(initial = 0)
                val likedMoreOffered = isLikedMoreSongsOffered(likedMoreSongsEnabled, likedMoreSongsCount)
                val (likedMoreAccountPlaylistId) = rememberPreference(LikedMorePlaylistBrowseIdKey, "")

                val likedTitle = stringResource(R.string.liked_songs)
                val likedMoreTitle = stringResource(R.string.liked_more_songs)
                val downloadedTitle = stringResource(R.string.downloaded_songs)
                val items =
                    buildList {
                        add(
                            AutoBrowseStringItem(
                                key = PlaylistEntity.LIKED_PLAYLIST_ID,
                                title = likedTitle,
                                iconRes = R.drawable.favorite,
                            ),
                        )
                        // Same entries, in the same order, as the car's Playlists folder.
                        if (likedMoreOffered) {
                            add(
                                AutoBrowseStringItem(
                                    key = PlaylistEntity.LIKED_MORE_PLAYLIST_ID,
                                    title = likedMoreTitle,
                                    iconRes = R.drawable.favorite_add,
                                ),
                            )
                        }
                        add(
                            AutoBrowseStringItem(
                                key = PlaylistEntity.DOWNLOADED_PLAYLIST_ID,
                                title = downloadedTitle,
                                iconRes = R.drawable.download,
                            ),
                        )
                        libraryPlaylists
                            .filter { playlist ->
                                // The account copy of "Liked more songs" goes with the entry above.
                                likedMoreOffered ||
                                    !isLikedMoreAccountPlaylist(playlist.playlist.browseId, likedMoreAccountPlaylistId)
                            }.forEach { playlist ->
                            add(
                                AutoBrowseStringItem(
                                    key = playlist.id,
                                    title = playlist.playlist.name,
                                    thumbnailUrl = playlist.thumbnails.firstOrNull(),
                                ),
                            )
                        }
                        // A library playlist literally named "Liked songs" would otherwise sit next
                        // to the built-in entry of that name, and the two switches would be
                        // indistinguishable.
                    }.distinctBy { it.title.normalizedShelfTitle() }

                AutoBrowseStringReorderList(
                    modifier = modifier,
                    orderKey = AutoPlaylistsFolderOrderKey,
                    hiddenKey = AutoPlaylistsFolderHiddenKey,
                    items = items,
                )
            }
        }
    }
}
