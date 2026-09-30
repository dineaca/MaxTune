/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.GridThumbnailHeight
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.CollectionDownloadActions
import moe.rukamori.archivetune.ui.component.MediaDetailHero
import moe.rukamori.archivetune.ui.screens.HomeTopMixGridItem
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.utils.HeaderDownloadItem
import moe.rukamori.archivetune.viewmodels.LibraryMixViewModel
import moe.rukamori.archivetune.viewmodels.LibraryTopMixEmptyReason
import moe.rukamori.archivetune.viewmodels.LibraryTopMixesUiState
import moe.rukamori.archivetune.viewmodels.TopMixRefreshStatusUi

/**
 * Full-screen list of all AI-generated top mixes, shown as tiles with a
 * refresh action in the top bar. Tapping a tile opens the mix as a playlist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopMixesScreen(
    navController: NavController,
    viewModel: LibraryMixViewModel = hiltViewModel(),
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val state by viewModel.topMixesUiState.collectAsStateWithLifecycle()
    val refreshStatus by viewModel.topMixRefreshStatus.collectAsStateWithLifecycle()

    val isRefreshing =
        when (val current = state) {
            is LibraryTopMixesUiState.Success -> current.isRefreshing
            is LibraryTopMixesUiState.Empty -> current.isRefreshing
            else -> false
        }
    val snackbarHostState = remember { SnackbarHostState() }

    // Refresh failures while mixes are already on screen are reported as one-off events rather
    // than replacing the grid, so surface them here as they are on the Library tab.
    LaunchedEffect(viewModel) {
        viewModel.topMixEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val title = stringResource(R.string.top_mixes)
    val systemBarsTopPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()

    Box(modifier = Modifier.fillMaxSize()) {
        when (val current = state) {
            is LibraryTopMixesUiState.Success -> {
                if (current.mixes.isEmpty()) {
                    TopMixesScreenMessage(
                        message = stringResource(R.string.library_top_mixes_no_recent_history),
                        isRefreshing = current.isRefreshing,
                        onRefresh = viewModel::refreshTopMixes,
                    )
                } else {
                    // Every mix's tracks, flattened, so the hero play button behaves like the other
                    // "group of sub-playlists" screens: one tap plays them all, shuffled.
                    val allTracks =
                        remember(current.mixes) {
                            current.mixes.flatMap { it.tracks }.map { it.toMediaItem() }
                        }
                    // Same tile grid as the other shelf pages: square artwork (a cover collage of the
                    // mix) with title and description underneath.
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = GridThumbnailHeight + 24.dp),
                        contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                            MediaDetailHero(
                                title = title,
                                thumbnailUrl =
                                    current.mixes.firstNotNullOfOrNull { mix ->
                                        mix.tracks.firstNotNullOfOrNull { it.thumbnailUrl }
                                    },
                                fallbackIcon = R.drawable.mix,
                                systemBarsTopPadding = systemBarsTopPadding,
                                isAdded = false,
                                addContentDescription = R.string.add_to_queue,
                                removeContentDescription = R.string.remove_from_queue,
                                onShuffle = null,
                                onPlay = {
                                    if (allTracks.isNotEmpty()) {
                                        playerConnection.playQueue(
                                            ListQueue(title = title, items = allTracks.shuffled()),
                                        )
                                    }
                                },
                                onToggleAdd = null,
                                additionalPrimaryActions = { contentColor ->
                                    CollectionDownloadActions(navController, contentColor) {
                                        current.mixes.flatMap { it.tracks }.distinctBy { it.id }.map {
                                            HeaderDownloadItem(it.id, it.title)
                                        }
                                    }
                                },
                            )
                        }
                        items(
                            items = current.mixes,
                            key = { mix -> mix.id },
                            contentType = { "library_top_mix" },
                        ) { mix ->
                            HomeTopMixGridItem(
                                title = mix.title,
                                subtitle = mix.description,
                                thumbnails = mix.tracks.mapNotNull { it.thumbnailUrl },
                                onClick = { navController.navigate("top_mix/${mix.id}") },
                                onPlay = {
                                    playerConnection.playQueue(
                                        ListQueue(
                                            title = mix.title,
                                            items = mix.tracks.map { it.toMediaItem() },
                                        ),
                                    )
                                },
                                fillMaxWidth = true,
                            )
                        }
                    }
                }
            }

            LibraryTopMixesUiState.Loading -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    CircularProgressIndicator()
                }
            }

            is LibraryTopMixesUiState.Empty -> {
                TopMixesScreenMessage(
                    message =
                        stringResource(
                            when (current.reason) {
                                LibraryTopMixEmptyReason.AI_NOT_CONFIGURED ->
                                    R.string.library_top_mixes_ai_not_configured_desc
                                LibraryTopMixEmptyReason.NO_RECENT_HISTORY ->
                                    R.string.library_top_mixes_no_recent_history
                            },
                        ),
                    isRefreshing = current.isRefreshing,
                    onRefresh = viewModel::refreshTopMixes,
                )
            }

            is LibraryTopMixesUiState.Error -> {
                TopMixesScreenMessage(
                    message = current.message,
                    isRefreshing = false,
                    onRefresh = viewModel::refreshTopMixes,
                )
            }
        }

        TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                IconButton(
                    onClick = navController::navigateUp,
                    onLongClick = navController::backToMain,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_back),
                        contentDescription = null,
                    )
                }
            },
            actions = {
                // Regenerates the mixes through the configured AI provider(s), same as the
                // refresh button shown in the empty/error states.
                IconButton(
                    onClick = viewModel::refreshTopMixes,
                    onLongClick = {},
                    enabled = !isRefreshing && state != LibraryTopMixesUiState.Loading,
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.sync),
                            contentDescription = stringResource(R.string.library_top_mixes_refresh),
                        )
                    }
                }
            },
        )

        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                        ),
                    ),
        ) {
            // Tells the user what the refresh is doing: it can take a minute (one YouTube Music
            // lookup per song plus the AI request), and a bare spinner looked like it had hung.
            AnimatedVisibility(visible = refreshStatus != null) {
                refreshStatus?.let { status -> TopMixRefreshStatusCard(status) }
            }
            SnackbarHost(hostState = snackbarHostState)
        }
    }
}

@Composable
internal fun TopMixRefreshStatusCard(
    status: TopMixRefreshStatusUi,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        tonalElevation = 3.dp,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Text(
                text = status.text,
                style = MaterialTheme.typography.bodyMedium,
            )
            val progress = status.progress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun TopMixesScreenMessage(
    message: String,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(horizontal = 24.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            FilledTonalButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
            ) {
                Text(text = stringResource(R.string.library_top_mixes_refresh))
            }
        }
    }
}
