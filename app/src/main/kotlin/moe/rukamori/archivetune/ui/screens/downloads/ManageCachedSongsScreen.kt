/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.component.EmptyPlaceholder
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.SongListItem
import moe.rukamori.archivetune.ui.component.SongSortValueChips
import moe.rukamori.archivetune.ui.component.SongSortValueChipsStartPadding
import moe.rukamori.archivetune.ui.component.SortChainHeader
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.viewmodels.CachePlaylistViewModel

/**
 * Management-only view of the cached songs: entries can be sorted and removed from the
 * player cache one at a time or in bulk (long-press to select), and rows are intentionally
 * not playable.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ManageCachedSongsScreen(
    navController: NavController,
    viewModel: CachePlaylistViewModel = hiltViewModel(),
) {
    // Sorted in the view model, as on the Downloaded tab; the chain lasts while this screen is open.
    val sortedSongs by viewModel.sortedSongs.collectAsStateWithLifecycle()
    val sortChain by viewModel.sortChain.collectAsStateWithLifecycle()
    val playCounts by viewModel.playCounts.collectAsStateWithLifecycle()
    val playedShares by viewModel.playedShares.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current

    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    // Songs that left the cache (evicted here or elsewhere) drop out of the selection.
    val visibleSelectedIds =
        remember(selectedIds, sortedSongs) {
            selectedIds.intersect(sortedSongs.mapTo(mutableSetOf()) { it.id })
        }
    val selectionMode = visibleSelectedIds.isNotEmpty()
    val allSelected = selectionMode && visibleSelectedIds.size == sortedSongs.size
    var confirmBulkRemoval by remember { mutableStateOf(false) }

    BackHandler(enabled = selectionMode) { selectedIds = emptySet() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectionMode) {
                            pluralStringResource(R.plurals.n_selected, visibleSelectedIds.size, visibleSelectedIds.size)
                        } else {
                            stringResource(R.string.manage_cached_songs)
                        },
                    )
                },
                navigationIcon = {
                    if (selectionMode) {
                        androidx.compose.material3.IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(
                                painter = painterResource(R.drawable.close),
                                contentDescription = stringResource(R.string.clear_selection),
                            )
                        }
                    } else {
                        IconButton(
                            onClick = navController::navigateUp,
                            onLongClick = navController::backToMain,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.arrow_back),
                                contentDescription = null,
                            )
                        }
                    }
                },
                actions = {
                    if (selectionMode) {
                        androidx.compose.material3.IconButton(
                            onClick = {
                                selectedIds =
                                    if (allSelected) emptySet() else sortedSongs.mapTo(mutableSetOf()) { it.id }
                            },
                        ) {
                            Icon(
                                painter = painterResource(if (allSelected) R.drawable.deselect else R.drawable.select_all),
                                contentDescription =
                                    stringResource(if (allSelected) R.string.clear_selection else R.string.select_all),
                            )
                        }
                        androidx.compose.material3.IconButton(onClick = { confirmBulkRemoval = true }) {
                            Icon(
                                painter = painterResource(R.drawable.delete),
                                contentDescription = stringResource(R.string.remove_from_cache),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (sortedSongs.isEmpty()) {
            EmptyPlaceholder(
                icon = R.drawable.cached,
                text = stringResource(R.string.playlist_is_empty),
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
            )
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding()),
                contentPadding =
                    PaddingValues(
                        bottom =
                            LocalPlayerAwareWindowInsets.current
                                .only(WindowInsetsSides.Bottom)
                                .asPaddingValues()
                                .calculateBottomPadding(),
                    ),
            ) {
                item(key = "sortHeader") {
                    SortChainHeader(
                        chain = sortChain,
                        onChainChange = viewModel::setSortChain,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                items(
                    items = sortedSongs,
                    key = { it.id },
                ) { song ->
                    val isSelected = song.id in visibleSelectedIds
                    val toggle = {
                        selectedIds =
                            if (isSelected) visibleSelectedIds - song.id else visibleSelectedIds + song.id
                    }
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { if (selectionMode) toggle() },
                                    onLongClick = {
                                        if (!selectionMode) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedIds = setOf(song.id)
                                        }
                                    },
                                ).animateItem(),
                    ) {
                        SongListItem(
                            song = song,
                            showDownloadIcon = false,
                            isSwipeable = false,
                            isSelected = isSelected,
                            trailingContent = {
                                if (selectionMode) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { toggle() },
                                    )
                                } else {
                                    androidx.compose.material3.IconButton(
                                        onClick = { viewModel.removeSongFromCache(song.id) },
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.delete),
                                            contentDescription = stringResource(R.string.remove_from_cache),
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        // Below the row, as on the Downloaded tab, so each song shows the values
                        // it was ordered by; aligned with the title, across to the row's end.
                        SongSortValueChips(
                            song = song,
                            sortChain = sortChain,
                            playCounts = playCounts,
                            playedShares = playedShares,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = SongSortValueChipsStartPadding, end = 16.dp, bottom = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (confirmBulkRemoval) {
        val count = visibleSelectedIds.size
        AlertDialog(
            onDismissRequest = { confirmBulkRemoval = false },
            title = { Text(stringResource(R.string.remove_from_cache)) },
            text = { Text(pluralStringResource(R.plurals.remove_selected_from_cache_confirm, count, count)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeSongsFromCache(visibleSelectedIds)
                        selectedIds = emptySet()
                        confirmBulkRemoval = false
                    },
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBulkRemoval = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}
