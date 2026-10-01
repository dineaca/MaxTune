/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.HomeSectionOrderKey
import moe.rukamori.archivetune.constants.HomeSectionHiddenKey
import moe.rukamori.archivetune.constants.visibleHomeSections
import moe.rukamori.archivetune.home.HomeSectionEntry
import moe.rukamori.archivetune.home.homeSectionEntries
import moe.rukamori.archivetune.home.isFromYourLibraryShelf
import moe.rukamori.archivetune.home.reservedHomeSectionTitles
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import androidx.datastore.preferences.core.Preferences
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

import moe.rukamori.archivetune.home.HomeAction
import moe.rukamori.archivetune.home.HomeEvent
import moe.rukamori.archivetune.home.HomeScreenState
import moe.rukamori.archivetune.home.HomeUiState
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.ExpressivePullToRefreshBox
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.MenuState
import moe.rukamori.archivetune.ui.utils.SnapLayoutInfoProvider
import moe.rukamori.archivetune.viewmodels.HomeViewModel
import moe.rukamori.archivetune.viewmodels.LibraryMixViewModel
import moe.rukamori.archivetune.viewmodels.LibraryTopMixesUiState

private val HomeFeedMaxWidth = 1_200.dp
private val HomeSectionSpacing = 18.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel,
    headerScrollConnection: NestedScrollConnection? = null,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current

    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, playerConnection, navController) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.OpenPodcast -> navController.navigate("podcast/${Uri.encode(event.browseId)}")
                is HomeEvent.PlayPodcastEpisode -> {
                    playerConnection.playQueue(
                        ListQueue(
                            title = event.request.title,
                            items = event.request.items.map { metadata -> metadata.toMediaItem() },
                            startIndex = event.request.startIndex,
                        ),
                    )
                }
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val forgottenFavoritesGridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    // Preserve the feed scroll position across navigation. The saveable mechanism alone loses it
    // when the restored index is applied against a list that has not been populated yet (it clamps
    // to the top), so the position is also kept in the shared view model and re-applied once the
    // feed content is back.
    DisposableEffect(Unit) {
        onDispose {
            viewModel.homeScrollIndex = lazyListState.firstVisibleItemIndex
            viewModel.homeScrollOffset = lazyListState.firstVisibleItemScrollOffset
            viewModel.homeScrollKey =
                lazyListState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == lazyListState.firstVisibleItemIndex }
                    ?.key
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val scrollToTop =
        backStackEntry
            ?.savedStateHandle
            ?.getStateFlow("scrollToTop", false)
            ?.collectAsStateWithLifecycle()

    LaunchedEffect(scrollToTop?.value) {
        if (scrollToTop?.value == true) {
            lazyListState.animateScrollToItem(0)
            backStackEntry?.savedStateHandle?.set("scrollToTop", false)
        }
    }

    val successState = screenState as? HomeScreenState.Success
    val uiState = successState?.uiState
    val selectedChip = uiState?.selectedChip

    LaunchedEffect(successState != null) {
        if (successState == null) return@LaunchedEffect
        if (viewModel.homeScrollIndex == 0 && viewModel.homeScrollOffset == 0) return@LaunchedEffect
        // Wait for the feed items to be laid out; only then can a saved position be re-applied
        // without being clamped to the top.
        snapshotFlow { lazyListState.layoutInfo.totalItemsCount }.first { it > 0 }
        if (lazyListState.firstVisibleItemIndex == 0 && lazyListState.firstVisibleItemScrollOffset == 0) {
            lazyListState.scrollToItem(viewModel.homeScrollIndex, viewModel.homeScrollOffset)
        }
        // The restored index can land on a different shelf when shelves before it were added or
        // removed while away (e.g. top mixes arriving). Re-anchor on the item that was actually on
        // screen when leaving, as long as it is still laid out nearby.
        val savedKey = viewModel.homeScrollKey ?: return@LaunchedEffect
        val firstVisibleKey =
            lazyListState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == lazyListState.firstVisibleItemIndex }
                ?.key
        if (firstVisibleKey != savedKey) {
            lazyListState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == savedKey }
                ?.let { lazyListState.scrollToItem(it.index, viewModel.homeScrollOffset) }
        }
    }

    LaunchedEffect(uiState?.homePage?.continuation) {
        val continuation = uiState?.homePage?.continuation ?: return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = lazyListState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
            layoutInfo.totalItemsCount == 0 ||
                (lastVisibleIndex != null && lastVisibleIndex >= layoutInfo.totalItemsCount - 3)
        }.collect { shouldLoadMore ->
            if (shouldLoadMore) {
                viewModel.onAction(HomeAction.LoadMore(continuation))
            }
        }
    }

    LaunchedEffect(uiState?.forgottenFavorites) {
        if (uiState != null) {
            forgottenFavoritesGridState.scrollToItem(0)
        }
    }

    if (selectedChip != null) {
        BackHandler {
            viewModel.onAction(HomeAction.SelectChip(selectedChip))
        }
    }

    LaunchedEffect(uiState?.showCategoryChips, selectedChip) {
        if (uiState?.showCategoryChips == false && selectedChip != null) {
            viewModel.onAction(HomeAction.SelectChip(selectedChip))
        }
    }

    // Attach the shell's floating-header connection inside this screen (Step 2b) so
    // Home's scroll/fling writes Home's own header state and can't leak into another
    // route's header. Bubbling reaches this ancestor Box before any shell connection.
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .then(
                    if (headerScrollConnection != null) {
                        Modifier.nestedScroll(headerScrollConnection)
                    } else {
                        Modifier
                    },
                ),
    ) {
        when (val state = screenState) {
            HomeScreenState.Loading -> {
                HomeStatePane(
                    iconResId = null,
                    messageResId = null,
                    showLoadingIndicator = true,
                )
            }

            HomeScreenState.Empty -> {
                HomeStatePane(
                    iconResId = R.drawable.music_note,
                    messageResId = R.string.no_results_found,
                    actionResId = R.string.retry,
                    onAction = { viewModel.onAction(HomeAction.Refresh) },
                )
            }

            is HomeScreenState.Error -> {
                HomeStatePane(
                    iconResId = R.drawable.info,
                    messageResId = state.messageResId,
                    actionResId = R.string.retry,
                    onAction = { viewModel.onAction(HomeAction.Refresh) },
                )
            }

            is HomeScreenState.Success -> {
                HomeContent(
                    uiState = state.uiState,
                    mediaMetadata = mediaMetadata,
                    isPlaying = isPlaying,
                    navController = navController,
                    playerConnection = playerConnection,
                    menuState = menuState,
                    haptic = haptic,
                    scope = scope,
                    lazyListState = lazyListState,
                    forgottenFavoritesGridState = forgottenFavoritesGridState,
                    onAction = viewModel::onAction,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeStatePane(
    @DrawableRes iconResId: Int?,
    @StringRes messageResId: Int?,
    modifier: Modifier = Modifier,
    @StringRes actionResId: Int? = null,
    showLoadingIndicator: Boolean = false,
    onAction: (() -> Unit)? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .fillMaxSize()
                .padding(LocalPlayerAwareWindowInsets.current.asPaddingValues()),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            if (showLoadingIndicator) {
                LoadingIndicator()
            } else {
                iconResId?.let {
                    Icon(
                        painter = painterResource(it),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                }
                messageResId?.let {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(it),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (actionResId != null && onAction != null) {
                    Spacer(Modifier.height(20.dp))
                    FilledTonalButton(onClick = onAction) {
                        Text(stringResource(actionResId))
                    }
                }
            }
        }
    }
}

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun HomeContent(
    uiState: HomeUiState,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    lazyListState: androidx.compose.foundation.lazy.LazyListState,
    forgottenFavoritesGridState: LazyGridState,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val remoteQuickPicks =
        uiState
            .takeIf { it.quickPicksMode == QuickPicks.QUICK_PICKS }
            ?.remoteQuickPicks
    val context = LocalContext.current
    // "Top mixes for you" now lives on Home as the default first shelf (moved off the Library tab).
    // It reuses LibraryMixViewModel, whose init generates the mixes when an AI provider is set up.
    val libraryMixViewModel: LibraryMixViewModel = hiltViewModel()
    val topMixesState by libraryMixViewModel.topMixesUiState.collectAsStateWithLifecycle()
    val topMixes = (topMixesState as? LibraryTopMixesUiState.Success)?.mixes.orEmpty()
    // Seeded from the in-memory preference cache: starting from the defaults for one frame would lay
    // the feed out in a different order and make a restored scroll position land on another shelf.
    val sectionOrder by rememberSeededPreference(HomeSectionOrderKey, "")
    val hiddenSections by rememberSeededPreference(HomeSectionHiddenKey, emptySet<String>())
    val baseEntries = homeSectionEntries(
        uiState,
        stringResource(R.string.quick_picks),
        reservedHomeSectionTitles(context::getString),
    )
    // Top mixes is a phone-side shelf backed by LibraryMixViewModel rather than HomeUiState, so it is
    // injected into the section list here (when mixes exist) to make it orderable and hideable through
    // the same Home layout editor and preferences as every other shelf. It defaults to first.
    val entries =
        if (topMixes.isNotEmpty()) {
            listOf(
                HomeSectionEntry(
                    key = HomeSectionKeys.LIBRARY_TOP_MIXES,
                    titleRes = R.string.home_section_library_top_mixes,
                    remoteTitle = null,
                    remoteSection = null,
                ),
            ) + baseEntries
        } else {
            baseEntries
        }
    val entriesByKey = entries.associateBy { it.key }
    val visibleKeys = visibleHomeSections(sectionOrder, hiddenSections, entries.map { it.key })
    val tonalStart = MaterialTheme.colorScheme.primaryContainer
    val tonalMiddle = MaterialTheme.colorScheme.secondaryContainer
    Box(modifier = modifier.fillMaxSize()) {
        if (uiState.showTonalBackdrop) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(430.dp)
                        .align(Alignment.TopCenter)
                        .drawWithCache {
                            val brush =
                                Brush.verticalGradient(
                                    0f to tonalStart.copy(alpha = 0.30f),
                                    0.42f to tonalMiddle.copy(alpha = 0.14f),
                                    1f to Color.Transparent,
                                )
                            onDrawBehind { drawRect(brush) }
                        },
            )
        }

        ExpressivePullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { onAction(HomeAction.Refresh) },
            modifier = Modifier.fillMaxSize(),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val forgottenItemWidthFactor = if (maxWidth * 0.475f >= 320.dp) 0.475f else 0.9f
                val forgottenItemWidth = maxWidth.coerceAtMost(HomeFeedMaxWidth) * forgottenItemWidthFactor
                val forgottenSnapLayoutInfoProvider =
                    remember(forgottenFavoritesGridState, forgottenItemWidthFactor) {
                        SnapLayoutInfoProvider(
                            lazyGridState = forgottenFavoritesGridState,
                            positionInLayout = { layoutSize, itemSize ->
                                layoutSize * forgottenItemWidthFactor / 2f - itemSize / 2f
                            },
                        )
                    }

                LazyColumn(
                    state = lazyListState,
                    contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
                    modifier =
                        Modifier
                            .widthIn(max = HomeFeedMaxWidth)
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                ) {
                    if (uiState.showCategoryChips) {
                        item(
                            key = "home_category_chips",
                            contentType = "category_chips",
                        ) {
                            HomeCategoryChips(
                                chips = uiState.homePage?.chips.orEmpty(),
                                selectedChip = uiState.selectedChip,
                                onChipSelected = { onAction(HomeAction.SelectChip(it)) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    visibleKeys.forEach { key ->
                    val entry = entriesByKey.getValue(key)
                    if (key == HomeSectionKeys.LIBRARY_TOP_MIXES) {
                        item(
                            key = "home_top_mixes_header",
                            contentType = "section_header",
                        ) {
                            HomeSectionHeader(
                                title = stringResource(R.string.home_section_library_top_mixes),
                                onClick = { navController.navigate("top_mixes") },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(
                            key = "home_top_mixes",
                            contentType = "top_mixes",
                        ) {
                            // Same tile look as the other shelves: square artwork with title and
                            // subtitle underneath.
                            LazyRow(
                                contentPadding =
                                    WindowInsets.systemBars
                                        .only(WindowInsetsSides.Horizontal)
                                        .asPaddingValues(),
                                modifier = Modifier.fillMaxWidth().animateItem(),
                            ) {
                                item(key = "top_mixes_collection") {
                                    HomeTopMixGridItem(
                                        title = stringResource(R.string.home_section_library_top_mixes),
                                        subtitle =
                                            pluralStringResource(
                                                R.plurals.n_mix_count,
                                                topMixes.size,
                                                topMixes.size,
                                            ),
                                        thumbnails =
                                            topMixes.mapNotNull { mix ->
                                                mix.tracks.firstNotNullOfOrNull { it.thumbnailUrl }
                                            },
                                        onClick = { navController.navigate("top_mixes") },
                                    )
                                }
                                items(
                                    items = topMixes,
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
                                    )
                                }
                            }
                        }
                    } else if (key == HomeSectionKeys.QUICK_PICKS && remoteQuickPicks?.items?.isNotEmpty() == true) {
                        item(
                            key = "home_remote_quick_picks_header",
                            contentType = "section_header",
                        ) {
                            HomeSectionHeader(
                                title = stringResource(R.string.quick_picks),
                                onClick = { navController.navigate("home_section/${HomeSectionKeys.QUICK_PICKS}") },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(
                            key = "home_remote_quick_picks",
                            contentType = "quick_picks",
                        ) {
                            RemoteQuickPicksSection(
                                section = remoteQuickPicks,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                displayMode = uiState.quickPicksDisplayMode,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    } else if (
                        key == HomeSectionKeys.QUICK_PICKS && uiState.quickPicksMode == QuickPicks.LAST_LISTEN &&
                            uiState.quickPicks.isNotEmpty()
                    ) {
                        item(
                            key = "home_quick_picks_header",
                            contentType = "section_header",
                        ) {
                            HomeSectionHeader(
                                title = stringResource(R.string.quick_picks),
                                onClick = { navController.navigate("home_section/${HomeSectionKeys.QUICK_PICKS}") },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(
                            key = "home_quick_picks",
                            contentType = "quick_picks",
                        ) {
                            QuickPicksSection(
                                quickPicks = uiState.quickPicks,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                displayMode = uiState.quickPicksDisplayMode,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    if (key == HomeSectionKeys.SPEED_DIAL) {
                        sectionSpacer("speed_dial")
                        item(
                            key = "home_speed_dial_header",
                            contentType = "section_header",
                        ) {
                            HomeSectionHeader(
                                title = stringResource(R.string.speed_dial),
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(
                            key = "home_speed_dial",
                            contentType = "speed_dial",
                        ) {
                            SpeedDialSection(
                                speedDialItems = uiState.speedDialItems,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                scope = scope,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    if (key == HomeSectionKeys.KEEP_LISTENING) {
                        sectionSpacer("keep_listening")
                        item(
                            key = "home_keep_listening_header",
                            contentType = "section_header",
                        ) {
                            HomeSectionHeader(
                                title = stringResource(R.string.keep_listening),
                                onClick = { navController.navigate("keep_listening") },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(
                            key = "home_keep_listening",
                            contentType = "media_shelf",
                        ) {
                            KeepListeningSection(
                                keepListening = uiState.keepListening,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                scope = scope,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    if (key == HomeSectionKeys.ACCOUNT_PLAYLISTS) {
                        sectionSpacer("account_playlists")
                        item(
                            key = "home_account_playlists",
                            contentType = "media_shelf",
                        ) {
                            Column(modifier = Modifier.animateItem()) {
                                AccountPlaylistsTitle(
                                    accountName = uiState.accountName,
                                    accountImageUrl = uiState.accountImageUrl,
                                    onClick = { navController.navigate("home_section/${HomeSectionKeys.ACCOUNT_PLAYLISTS}") },
                                )
                                AccountPlaylistsSection(
                                    accountPlaylists = uiState.accountPlaylists,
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
                    }

                    if (key == HomeSectionKeys.FORGOTTEN_FAVORITES) {
                        sectionSpacer("forgotten_favorites")
                        item(
                            key = "home_forgotten_favorites_header",
                            contentType = "section_header",
                        ) {
                            HomeSectionHeader(
                                title = stringResource(R.string.forgotten_favorites),
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(
                            key = "home_forgotten_favorites",
                            contentType = "song_shelf",
                        ) {
                            ForgottenFavoritesSection(
                                forgottenFavorites = uiState.forgottenFavorites,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                horizontalLazyGridItemWidth = forgottenItemWidth,
                                lazyGridState = forgottenFavoritesGridState,
                                snapLayoutInfoProvider = forgottenSnapLayoutInfoProvider,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    if (key == HomeSectionKeys.SIMILAR_RECOMMENDATIONS) uiState.similarRecommendations.forEach { recommendation ->
                        sectionSpacer("similar_${recommendation.title.id}")
                        item(
                            key = "home_similar_header_${recommendation.title.id}",
                            contentType = "section_header",
                        ) {
                            SimilarRecommendationsTitle(
                                recommendation = recommendation,
                                navController = navController,
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(
                            key = "home_similar_${recommendation.title.id}",
                            contentType = "media_shelf",
                        ) {
                            SimilarRecommendationsSection(
                                recommendation = recommendation,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                scope = scope,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    entry.remoteSection?.let { section ->
                        val sectionKey = entry.key
                        sectionSpacer("remote_$sectionKey")
                        item(
                            key = "home_remote_header_$sectionKey",
                            contentType = "section_header",
                        ) {
                            HomePageSectionTitle(
                                section = section,
                                navController = navController,
                                modifier = Modifier.animateItem(),
                                sectionKey = sectionKey,
                                playerConnection = playerConnection,
                            )
                        }
                        // YouTube Music's "From your library" only knows the account's online
                        // library; the app's own collections (downloads, cache, device files…)
                        // are listed first so the shelf covers the whole library.
                        if (section.isFromYourLibraryShelf()) {
                            item(
                                key = "home_remote_library_collections_$sectionKey",
                                contentType = "library_collections",
                            ) {
                                HomeLibraryCollectionsRow(
                                    navController = navController,
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                        item(
                            key = "home_remote_$sectionKey",
                            contentType = "media_shelf",
                        ) {
                            HomePageSectionContent(
                                section = section,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                scope = scope,
                                onOpenRemoteItem = { itemId -> onAction(HomeAction.OpenRemoteItem(itemId)) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    }

                    if (uiState.isLoadingMore) {
                        item(
                            key = "home_loading_more",
                            contentType = "loading",
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(32.dp)
                                        .animateItem(),
                            ) {
                                LoadingIndicator()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Shortcuts to the app's library collections, shown in the "From your library" shelf. */
@Composable
private fun HomeLibraryCollectionsRow(
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    val likedMoreEnabled by rememberSeededPreference(moe.rukamori.archivetune.constants.LikedMoreSongsKey, false)
    val collections =
        remember(likedMoreEnabled) {
            buildList {
                add(moe.rukamori.archivetune.constants.LibraryShortcut.LIKED to "auto_playlist/liked")
                if (likedMoreEnabled) {
                    add(moe.rukamori.archivetune.constants.LibraryShortcut.LIKED_MORE to "auto_playlist/liked_more")
                }
                add(moe.rukamori.archivetune.constants.LibraryShortcut.DOWNLOADED to "auto_playlist/downloaded")
                add(moe.rukamori.archivetune.constants.LibraryShortcut.CACHED to "cache_playlist/cached")
                add(moe.rukamori.archivetune.constants.LibraryShortcut.LOCAL to "auto_playlist/local")
            }
        }
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        items(collections.size, key = { index -> collections[index].first.name }) { index ->
            val (shortcut, route) = collections[index]
            androidx.compose.material3.FilterChip(
                selected = false,
                onClick = { navController.navigate(route) },
                label = {
                    androidx.compose.material3.Text(
                        stringResource(moe.rukamori.archivetune.ui.screens.library.libraryShortcutTitleRes(shortcut)),
                    )
                },
                leadingIcon = {
                    androidx.compose.material3.Icon(
                        painter =
                            androidx.compose.ui.res.painterResource(
                                moe.rukamori.archivetune.ui.screens.library.libraryShortcutIconRes(shortcut),
                            ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun <T> rememberSeededPreference(
    key: Preferences.Key<T>,
    defaultValue: T,
): State<T> {
    val context = LocalContext.current
    val initial = remember(key) { context.dataStore.get(key, defaultValue) }
    return remember(key) {
        context.dataStore.data
            .map { it[key] ?: defaultValue }
            .distinctUntilChanged()
    }.collectAsState(initial)
}

private fun androidx.compose.foundation.lazy.LazyListScope.sectionSpacer(key: String) {
    item(
        key = "home_section_spacer_$key",
        contentType = "section_spacer",
    ) {
        Spacer(Modifier.height(HomeSectionSpacing))
    }
}
