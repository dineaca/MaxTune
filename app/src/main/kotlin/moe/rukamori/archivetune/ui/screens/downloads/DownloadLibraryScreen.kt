/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DownloadedSongSortChainKey
import moe.rukamori.archivetune.constants.StoredSongSortType
import moe.rukamori.archivetune.downloads.DownloadEntryUiModel
import moe.rukamori.archivetune.downloads.DownloadMediaType
import moe.rukamori.archivetune.downloads.DownloadSectionUiModel
import moe.rukamori.archivetune.downloads.RestoredDownloadQueueUiModel
import moe.rukamori.archivetune.downloads.RestoredQueueMode
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.EmptyPlaceholder
import moe.rukamori.archivetune.ui.component.SortChainHeader
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.utils.formatFileSize
import moe.rukamori.archivetune.utils.StoredSongSortKey
import moe.rukamori.archivetune.utils.labelRes
import moe.rukamori.archivetune.utils.makeTimeString
import moe.rukamori.archivetune.utils.rememberStoredSongSortChain
import moe.rukamori.archivetune.viewmodels.DownloadLibraryEvent
import moe.rukamori.archivetune.viewmodels.DownloadRemovalConfirmation
import moe.rukamori.archivetune.viewmodels.DownloadLibraryScreenState
import moe.rukamori.archivetune.viewmodels.DownloadLibraryTab
import moe.rukamori.archivetune.viewmodels.DownloadLibraryViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun DownloadLibraryScreen(
    navController: NavController,
    viewModel: DownloadLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.screenState.collectAsStateWithLifecycle()
    val playerConnection = LocalPlayerConnection.current
    val snackbarHostState = remember { SnackbarHostState() }
    val (sortChain, onSortChainChange) = rememberStoredSongSortChain(DownloadedSongSortChainKey)

    LaunchedEffect(viewModel, playerConnection) {
        viewModel.events.collect { event ->
            when (event) {
                is DownloadLibraryEvent.Message -> {
                    snackbarHostState.showSnackbar(navController.context.getString(event.messageRes))
                }

                is DownloadLibraryEvent.Navigate -> {
                    navController.navigate(event.route)
                }

                is DownloadLibraryEvent.PlaySong -> {
                    playerConnection?.playQueue(
                        ListQueue(
                            title = event.metadata.title,
                            items = event.queue.map { metadata -> metadata.toMediaItem() },
                            startIndex = event.startIndex,
                        ),
                    )
                }
            }
        }
    }

    DownloadLibraryScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onBack = navController::navigateUp,
        onBackToMain = navController::backToMain,
        onActivateSearch = viewModel::activateSearch,
        onCloseSearch = viewModel::closeSearch,
        onSubmitSearch = viewModel::submitSearch,
        onQueryChange = viewModel::updateQuery,
        onClearQuery = viewModel::clearQuery,
        onTabSelected = viewModel::selectTab,
        onOpenEntry = viewModel::open,
        onPauseEntry = viewModel::pause,
        onResumeEntry = viewModel::resume,
        onRemoveEntry = viewModel::remove,
        onRequestRemoveEntry = viewModel::requestRemove,
        onPauseSection = viewModel::pause,
        onResumeSection = viewModel::resume,
        onRemoveSection = viewModel::remove,
        onRequestRemoveSection = viewModel::requestRemove,
        onConfirmRemove = viewModel::confirmRemove,
        onDismissRemoveConfirmation = viewModel::dismissRemoveConfirmation,
        onPauseRestoredQueue = viewModel::pauseRestoredQueue,
        onResumeRestoredQueue = viewModel::resumeRestoredQueue,
        onSkipRestoredQueue = viewModel::skipRestoredQueue,
        sortChain = sortChain,
        onSortChainChange = onSortChainChange,
        onToggleEntrySelection = viewModel::toggleSelection,
        onToggleSelectAll = viewModel::toggleSelectAll,
        onClearSelection = viewModel::clearSelection,
        onRequestRemoveSelected = viewModel::requestRemoveSelected,
    )
}

@Composable
private fun DownloadLibraryScreenContent(
    state: DownloadLibraryScreenState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onBackToMain: () -> Unit,
    onActivateSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSubmitSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onTabSelected: (DownloadLibraryTab) -> Unit,
    onOpenEntry: (DownloadEntryUiModel) -> Unit,
    onPauseEntry: (DownloadEntryUiModel) -> Unit,
    onResumeEntry: (DownloadEntryUiModel) -> Unit,
    onRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
    onConfirmRemove: () -> Unit,
    onDismissRemoveConfirmation: () -> Unit,
    onPauseRestoredQueue: () -> Unit,
    onResumeRestoredQueue: () -> Unit,
    onSkipRestoredQueue: () -> Unit,
    sortChain: List<StoredSongSortKey>,
    onSortChainChange: (List<StoredSongSortKey>) -> Unit,
    onToggleEntrySelection: (DownloadEntryUiModel) -> Unit,
    onToggleSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRequestRemoveSelected: () -> Unit,
) {
    val selectedTab = state.selectedTab()
    val query = state.query()
    val isSearchActive = state.isSearchActive()
    val selectedEntryIds = (state as? DownloadLibraryScreenState.Success)?.selectedEntryIds.orEmpty()
    val isSelectionMode = selectedEntryIds.isNotEmpty()
    val allEntriesSelected =
        (state as? DownloadLibraryScreenState.Success)
            ?.library
            ?.downloadedSections
            ?.all { section -> section.entries.all { entry -> entry.id in selectedEntryIds } } == true
    val tabs = remember { DownloadLibraryTab.entries }
    val pagerState = rememberPagerState(initialPage = tabs.indexOf(selectedTab), pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    BackHandler(enabled = isSearchActive, onBack = onCloseSearch)
    BackHandler(enabled = isSelectionMode && !isSearchActive, onBack = onClearSelection)

    val downloadedSortHeader: @Composable () -> Unit = {
        SortChainHeader(
            chain = sortChain,
            onChainChange = onSortChainChange,
        )
    }

    LaunchedEffect(selectedTab) {
        val targetPage = tabs.indexOf(selectedTab)
        if (pagerState.currentPage != targetPage) pagerState.animateScrollToPage(targetPage)
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page -> onTabSelected(tabs[page]) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AnimatedContent(
                targetState = isSearchActive,
                transitionSpec = {
                    fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                        fadeOut(spring(stiffness = Spring.StiffnessMediumLow))
                },
                label = "downloadLibraryTopBar",
            ) { searching ->
                if (searching) {
                    SearchBar(
                        inputField = {
                            SearchBarDefaults.InputField(
                                query = query,
                                onQueryChange = onQueryChange,
                                onSearch = { onSubmitSearch() },
                                expanded = false,
                                onExpandedChange = {},
                                placeholder = { Text(stringResource(R.string.search_downloads)) },
                                leadingIcon = {
                                    IconButton(onClick = onCloseSearch) {
                                        Icon(
                                            painter = painterResource(R.drawable.arrow_back),
                                            contentDescription = stringResource(R.string.back_button_desc),
                                        )
                                    }
                                },
                                trailingIcon =
                                    if (query.isNotEmpty()) {
                                        {
                                            IconButton(onClick = onClearQuery) {
                                                Icon(
                                                    painter = painterResource(R.drawable.close),
                                                    contentDescription = stringResource(R.string.close),
                                                )
                                            }
                                        }
                                    } else {
                                        null
                                    },
                            )
                        },
                        expanded = false,
                        onExpandedChange = {},
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(top = 8.dp, bottom = 4.dp),
                    ) {}
                } else {
                    Column {
                        MediumFlexibleTopAppBar(
                            title = {
                                Text(
                                    text =
                                        if (isSelectionMode) {
                                            pluralStringResource(
                                                R.plurals.n_selected,
                                                selectedEntryIds.size,
                                                selectedEntryIds.size,
                                            )
                                        } else {
                                            stringResource(R.string.downloads)
                                        },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            navigationIcon = {
                                if (isSelectionMode) {
                                    IconButton(onClick = onClearSelection) {
                                        Icon(
                                            painter = painterResource(R.drawable.close),
                                            contentDescription = stringResource(R.string.clear_selection),
                                        )
                                    }
                                } else {
                                    moe.rukamori.archivetune.ui.component.IconButton(
                                        onClick = onBack,
                                        onLongClick = onBackToMain,
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.arrow_back),
                                            contentDescription = null,
                                        )
                                    }
                                }
                            },
                            actions = {
                                if (isSelectionMode) {
                                    IconButton(onClick = onToggleSelectAll) {
                                        Icon(
                                            painter =
                                                painterResource(
                                                    if (allEntriesSelected) R.drawable.deselect else R.drawable.select_all,
                                                ),
                                            contentDescription =
                                                stringResource(
                                                    if (allEntriesSelected) R.string.clear_selection else R.string.select_all,
                                                ),
                                        )
                                    }
                                    IconButton(onClick = onRequestRemoveSelected) {
                                        Icon(
                                            painter = painterResource(R.drawable.delete),
                                            contentDescription = stringResource(R.string.remove_download),
                                        )
                                    }
                                } else {
                                    IconButton(onClick = onActivateSearch) {
                                        Icon(
                                            painter = painterResource(R.drawable.search),
                                            contentDescription = stringResource(R.string.search),
                                        )
                                    }
                                }
                            },
                            colors =
                                TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                    scrolledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                ),
                            scrollBehavior = scrollBehavior,
                        )
                        DownloadTabs(
                            tabs = tabs,
                            pagerState = pagerState,
                            onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0.dp),
    ) { innerPadding ->
        when (state) {
            is DownloadLibraryScreenState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    ContainedLoadingIndicator()
                }
            }

            is DownloadLibraryScreenState.Error -> {
                EmptyPlaceholder(
                    icon = R.drawable.error,
                    text = stringResource(state.messageRes),
                    modifier = Modifier.padding(innerPadding),
                )
            }

            is DownloadLibraryScreenState.Empty -> {
                DownloadPager(
                    pagerState = pagerState,
                    query = query,
                    downloadedSections = emptyList(),
                    progressSections = emptyList(),
                    restoredQueue = null,
                    contentPadding = innerPadding,
                    downloadedHeader = null,
                    sortChain = sortChain,
                    selectedEntryIds = emptySet(),
                    onToggleEntrySelection = onToggleEntrySelection,
                    onOpenEntry = onOpenEntry,
                    onPauseEntry = onPauseEntry,
                    onResumeEntry = onResumeEntry,
                    onRemoveEntry = onRemoveEntry,
                    onRequestRemoveEntry = onRequestRemoveEntry,
                    onPauseSection = onPauseSection,
                    onResumeSection = onResumeSection,
                    onRemoveSection = onRemoveSection,
                    onRequestRemoveSection = onRequestRemoveSection,
                    onPauseRestoredQueue = onPauseRestoredQueue,
                    onResumeRestoredQueue = onResumeRestoredQueue,
                    onSkipRestoredQueue = onSkipRestoredQueue,
                )
            }

            is DownloadLibraryScreenState.Success -> {
                DownloadPager(
                    pagerState = pagerState,
                    query = query,
                    downloadedSections = state.library.downloadedSections,
                    progressSections = state.library.progressSections,
                    restoredQueue = state.library.restoredQueue,
                    contentPadding = innerPadding,
                    downloadedHeader = downloadedSortHeader,
                    sortChain = sortChain,
                    selectedEntryIds = selectedEntryIds,
                    onToggleEntrySelection = onToggleEntrySelection,
                    onOpenEntry = onOpenEntry,
                    onPauseEntry = onPauseEntry,
                    onResumeEntry = onResumeEntry,
                    onRemoveEntry = onRemoveEntry,
                    onRequestRemoveEntry = onRequestRemoveEntry,
                    onPauseSection = onPauseSection,
                    onResumeSection = onResumeSection,
                    onRemoveSection = onRemoveSection,
                    onRequestRemoveSection = onRequestRemoveSection,
                    onPauseRestoredQueue = onPauseRestoredQueue,
                    onResumeRestoredQueue = onResumeRestoredQueue,
                    onSkipRestoredQueue = onSkipRestoredQueue,
                )
            }
        }
    }

    val pendingRemoval = state.pendingRemoval
    if (pendingRemoval != null) {
        AlertDialog(
            onDismissRequest = onDismissRemoveConfirmation,
            title = { Text(stringResource(R.string.remove_download)) },
            text = { Text(pendingRemoval.confirmationMessage()) },
            confirmButton = {
                TextButton(onClick = onConfirmRemove) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRemoveConfirmation) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun DownloadTabs(
    tabs: List<DownloadLibraryTab>,
    pagerState: PagerState,
    onSelect: (Int) -> Unit,
) {
    PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
        tabs.forEachIndexed { index, tab ->
            Tab(
                selected = pagerState.currentPage == index,
                onClick = { onSelect(index) },
                icon = {
                    Icon(
                        painter =
                            painterResource(
                                if (tab == DownloadLibraryTab.DOWNLOADED) {
                                    R.drawable.offline
                                } else {
                                    R.drawable.download
                                },
                            ),
                        contentDescription = null,
                    )
                },
                text = {
                    Text(
                        text =
                            stringResource(
                                if (tab == DownloadLibraryTab.DOWNLOADED) {
                                    R.string.filter_downloaded
                                } else {
                                    R.string.download_in_progress
                                },
                            ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun DownloadPager(
    pagerState: PagerState,
    query: String,
    downloadedSections: List<DownloadSectionUiModel>,
    progressSections: List<DownloadSectionUiModel>,
    restoredQueue: RestoredDownloadQueueUiModel?,
    contentPadding: PaddingValues,
    downloadedHeader: (@Composable () -> Unit)?,
    sortChain: List<StoredSongSortKey>,
    selectedEntryIds: Set<String>,
    onToggleEntrySelection: (DownloadEntryUiModel) -> Unit,
    onOpenEntry: (DownloadEntryUiModel) -> Unit,
    onPauseEntry: (DownloadEntryUiModel) -> Unit,
    onResumeEntry: (DownloadEntryUiModel) -> Unit,
    onRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
    onPauseRestoredQueue: () -> Unit,
    onResumeRestoredQueue: () -> Unit,
    onSkipRestoredQueue: () -> Unit,
) {
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.Top,
    ) { page ->
        val inProgress = page == DownloadLibraryTab.PROGRESS.ordinal
        DownloadSections(
            sections = if (inProgress) progressSections else downloadedSections,
            inProgress = inProgress,
            query = query,
            // The restored-backup queue is pending download work, so it belongs to the In progress tab only.
            restoredQueue = restoredQueue.takeIf { inProgress && query.isBlank() },
            contentPadding = contentPadding,
            header = downloadedHeader.takeIf { !inProgress },
            // Only the Downloaded tab is sorted by the chain; the In progress tab keeps queue order.
            sortChain = if (inProgress) emptyList() else sortChain,
            // Multi-selection is only offered for finished downloads.
            selectedEntryIds = if (inProgress) emptySet() else selectedEntryIds,
            onToggleEntrySelection = if (inProgress) null else onToggleEntrySelection,
            onOpenEntry = onOpenEntry,
            onPauseEntry = onPauseEntry,
            onResumeEntry = onResumeEntry,
            onRemoveEntry = onRemoveEntry,
            onRequestRemoveEntry = onRequestRemoveEntry,
            onPauseSection = onPauseSection,
            onResumeSection = onResumeSection,
            onRemoveSection = onRemoveSection,
            onRequestRemoveSection = onRequestRemoveSection,
            onPauseRestoredQueue = onPauseRestoredQueue,
            onResumeRestoredQueue = onResumeRestoredQueue,
            onSkipRestoredQueue = onSkipRestoredQueue,
        )
    }
}

@Composable
private fun DownloadSections(
    sections: List<DownloadSectionUiModel>,
    inProgress: Boolean,
    query: String,
    restoredQueue: RestoredDownloadQueueUiModel?,
    contentPadding: PaddingValues,
    header: (@Composable () -> Unit)?,
    sortChain: List<StoredSongSortKey>,
    selectedEntryIds: Set<String>,
    onToggleEntrySelection: ((DownloadEntryUiModel) -> Unit)?,
    onOpenEntry: (DownloadEntryUiModel) -> Unit,
    onPauseEntry: (DownloadEntryUiModel) -> Unit,
    onResumeEntry: (DownloadEntryUiModel) -> Unit,
    onRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
    onPauseRestoredQueue: () -> Unit,
    onResumeRestoredQueue: () -> Unit,
    onSkipRestoredQueue: () -> Unit,
) {
    var expandedItemIds by remember { mutableStateOf(emptySet<String>()) }
    val haptic = LocalHapticFeedback.current
    val selectionMode = selectedEntryIds.isNotEmpty()
    if (sections.isEmpty() && restoredQueue == null) {
        EmptyPlaceholder(
            icon =
                if (query.isNotBlank()) {
                    R.drawable.search
                } else if (inProgress) {
                    R.drawable.download
                } else {
                    R.drawable.offline
                },
            text =
                stringResource(
                    if (query.isNotBlank()) {
                        R.string.no_matching_downloads
                    } else if (inProgress) {
                        R.string.no_downloads_in_progress
                    } else {
                        R.string.no_downloads
                    },
                ),
            modifier = Modifier.padding(contentPadding),
        )
        return
    }

    val layoutDirection = LocalLayoutDirection.current
    val playerPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding =
            PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                top = contentPadding.calculateTopPadding() + 16.dp,
                end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
                bottom = playerPadding.calculateBottomPadding() + 24.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (header != null && sections.isNotEmpty()) {
            item(
                key = SORT_HEADER_ITEM_KEY,
                contentType = CONTENT_TYPE_SORT_HEADER,
            ) {
                Box(modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp)) {
                    header()
                }
            }
        }
        if (restoredQueue != null) {
            item(
                key = RESTORED_QUEUE_ITEM_KEY,
                contentType = CONTENT_TYPE_RESTORED_QUEUE,
            ) {
                RestoredDownloadQueueCard(
                    queue = restoredQueue,
                    onPause = onPauseRestoredQueue,
                    onResume = onResumeRestoredQueue,
                    onSkip = onSkipRestoredQueue,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                )
            }
        }
        sections.forEach { section ->
            item(
                key = "header:${section.mediaType}",
                contentType = CONTENT_TYPE_SECTION_HEADER,
            ) {
                val pauseAction = remember(section, onPauseSection) { { onPauseSection(section) } }
                val resumeAction = remember(section, onResumeSection) { { onResumeSection(section) } }
                val removeAction =
                    remember(section, inProgress, onRemoveSection, onRequestRemoveSection) {
                        {
                            if (inProgress) {
                                onRemoveSection(section)
                            } else {
                                onRequestRemoveSection(section)
                            }
                        }
                    }
                DownloadSectionHeader(
                    section = section,
                    inProgress = inProgress,
                    onPause = pauseAction,
                    onResume = resumeAction,
                    onRemove = removeAction,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                )
            }
            items(
                items = section.entries,
                key = DownloadEntryUiModel::id,
                contentType = { CONTENT_TYPE_DOWNLOAD_ENTRY },
            ) { entry ->
                val openAction = remember(entry, onOpenEntry) { { onOpenEntry(entry) } }
                val pauseAction = remember(entry, onPauseEntry) { { onPauseEntry(entry) } }
                val resumeAction = remember(entry, onResumeEntry) { { onResumeEntry(entry) } }
                val removeAction =
                    remember(entry, inProgress, onRemoveEntry, onRequestRemoveEntry) {
                        {
                            if (inProgress) {
                                onRemoveEntry(entry)
                            } else {
                                onRequestRemoveEntry(entry)
                            }
                        }
                    }
                val isExpanded = entry.id in expandedItemIds
                val toggleExpand = {
                    expandedItemIds = if (isExpanded) {
                        expandedItemIds - entry.id
                    } else {
                        expandedItemIds + entry.id
                    }
                }
                val toggleSelection =
                    onToggleEntrySelection?.let { toggle ->
                        remember(entry, toggle) { { toggle(entry) } }
                    }
                val startSelection =
                    toggleSelection?.let { toggle ->
                        {
                            if (!selectionMode) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                toggle()
                            }
                        }
                    }
                DownloadEntry(
                    entry = entry,
                    inProgress = inProgress,
                    sortChain = sortChain,
                    onOpen = if (selectionMode && toggleSelection != null) toggleSelection else openAction,
                    onPause = pauseAction,
                    onResume = resumeAction,
                    onRemove = removeAction,
                    isExpanded = isExpanded,
                    onExpandToggle = if (selectionMode && toggleSelection != null) toggleSelection else toggleExpand,
                    onRemoveChild = if (inProgress) onRemoveEntry else onRequestRemoveEntry,
                    onLongClick = startSelection,
                    selectionMode = selectionMode,
                    isSelected = entry.id in selectedEntryIds,
                    onToggleSelection = toggleSelection ?: {},
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                )
            }
            item(
                key = "spacer:${section.mediaType}",
                contentType = CONTENT_TYPE_SECTION_SPACER,
            ) {
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun RestoredDownloadQueueCard(
    queue: RestoredDownloadQueueUiModel,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val downloading = queue.mode == RestoredQueueMode.RESUMED
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = stringResource(R.string.restored_downloads_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text =
                            stringResource(
                                R.string.restored_downloads_summary,
                                queue.completedCount,
                                queue.totalCount,
                            ),
                    )
                    Text(
                        text =
                            when (queue.mode) {
                                RestoredQueueMode.RESUMED ->
                                    pluralStringResource(
                                        R.plurals.restored_downloads_active,
                                        queue.remainingCount,
                                        queue.remainingCount,
                                    )

                                RestoredQueueMode.PAUSED ->
                                    pluralStringResource(
                                        R.plurals.restored_downloads_paused,
                                        queue.remainingCount,
                                        queue.remainingCount,
                                    )

                                RestoredQueueMode.SKIPPED ->
                                    pluralStringResource(
                                        R.plurals.restored_downloads_skipped,
                                        queue.remainingCount,
                                        queue.remainingCount,
                                    )
                            },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (queue.failedCount > 0) {
                        Text(
                            text =
                                pluralStringResource(
                                    R.plurals.restored_downloads_failed,
                                    queue.failedCount,
                                    queue.failedCount,
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    LinearWavyProgressIndicator(
                        progress = { queue.progress },
                        modifier = Modifier.fillMaxWidth(),
                        amplitude = { if (downloading) 1f else 0f },
                    )
                }
            },
            leadingContent = {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.download),
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Skipping is offered until the queue is skipped; after that only resuming is left.
            if (queue.mode != RestoredQueueMode.SKIPPED) {
                TextButton(onClick = onSkip) {
                    Icon(
                        painter = painterResource(R.drawable.block),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.restored_downloads_skip_action),
                        maxLines = 1,
                    )
                }
            }
            FilledTonalButton(onClick = if (downloading) onPause else onResume) {
                Icon(
                    painter = painterResource(if (downloading) R.drawable.pause else R.drawable.play),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text =
                        stringResource(
                            if (downloading) {
                                R.string.restored_downloads_pause_action
                            } else {
                                R.string.restored_downloads_resume_action
                            },
                        ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DownloadSectionHeader(
    section: DownloadSectionUiModel,
    inProgress: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = stringResource(section.mediaType.titleRes()),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            supportingContent = {
                Text(
                    text =
                        if (inProgress) {
                            stringResource(
                                R.string.download_progress_summary,
                                section.percent,
                                formatFileSize(section.speedBytesPerSecond),
                            )
                        } else {
                            section.countText()
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingContent = {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(section.mediaType.iconRes()),
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            },
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (inProgress) {
                        PrimaryFilledIconButton(
                            icon = if (section.paused) R.drawable.play else R.drawable.pause,
                            contentDescription =
                                stringResource(
                                    if (section.paused) R.string.resume_download else R.string.pause_download,
                                ),
                            onClick = if (section.paused) onResume else onPause,
                        )
                    }
                    PrimaryFilledIconButton(
                        icon = if (inProgress) R.drawable.close else R.drawable.delete,
                        contentDescription =
                            stringResource(if (inProgress) android.R.string.cancel else R.string.remove_download),
                        onClick = onRemove,
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadEntry(
    entry: DownloadEntryUiModel,
    inProgress: Boolean,
    onOpen: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    sortChain: List<StoredSongSortKey> = emptyList(),
    isExpanded: Boolean = false,
    onExpandToggle: () -> Unit = {},
    onRemoveChild: (DownloadEntryUiModel) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelection: () -> Unit = {},
) {
    val containerColor =
        if (isSelected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    Card(
        modifier =
            modifier
                .clip(MaterialTheme.shapes.extraLarge)
                .combinedClickable(
                    onClick = if (inProgress || entry.children.isEmpty()) onOpen else onExpandToggle,
                    onLongClick = onLongClick,
                ),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entry.supportingText?.let { supportingText ->
                        Text(
                            text = supportingText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (inProgress) {
                        if (entry.failed) {
                            Text(
                                text = stringResource(R.string.download_failed_state),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.download_progress_percent, entry.percent),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                text = stringResource(R.string.download_speed, formatFileSize(entry.speedBytesPerSecond)),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        LinearWavyProgressIndicator(
                            progress = { entry.progress },
                            modifier = Modifier.fillMaxWidth(),
                            amplitude = { if (entry.paused) 0f else 1f },
                        )
                    } else {
                        if (entry.destinationRoute != null || entry.totalCount > 1) {
                            Text(
                                text = pluralStringResource(R.plurals.n_song, entry.totalCount, entry.totalCount),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        SortValueChips(entry = entry, sortChain = sortChain)
                    }
                }
            },
            leadingContent = {
                AsyncImage(
                    model = entry.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = painterResource(entry.placeholderIcon()),
                    error = painterResource(entry.placeholderIcon()),
                    modifier = Modifier.size(64.dp).clip(MaterialTheme.shapes.medium),
                )
            },
            trailingContent = {
                if (selectionMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelection() },
                    )
                } else Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!inProgress) {
                        if (entry.children.isNotEmpty()) {
                            IconButton(onClick = onExpandToggle) {
                                Icon(
                                    painter = painterResource(
                                        if (isExpanded) R.drawable.expand_less else R.drawable.expand_more
                                    ),
                                    contentDescription = null,
                                )
                            }
                        }
                        entry.durationSeconds?.let { durationSeconds ->
                            Surface(
                                shape = MaterialTheme.shapes.extraLarge,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = makeTimeString(durationSeconds * 1_000L),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    } else {
                        PrimaryFilledIconButton(
                            icon = if (entry.paused) R.drawable.play else R.drawable.pause,
                            contentDescription =
                                stringResource(
                                    if (entry.paused) R.string.resume_download else R.string.pause_download,
                                ),
                            onClick = if (entry.paused) onResume else onPause,
                        )
                    }
                    PrimaryFilledIconButton(
                        icon = if (inProgress) R.drawable.close else R.drawable.delete,
                        contentDescription =
                            stringResource(if (inProgress) android.R.string.cancel else R.string.remove_download),
                        onClick = onRemove,
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = containerColor),
        )
        if (isExpanded && entry.children.isNotEmpty()) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                entry.children.forEach { child ->
                    ListItem(
                        headlineContent = {
                            Text(
                                text = child.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent =
                            if (child.supportingText != null || sortChain.hasVisibleSortValues()) {
                                {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        child.supportingText?.let { supportingText ->
                                            Text(
                                                text = supportingText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        SortValueChips(entry = child, sortChain = sortChain)
                                    }
                                }
                            } else {
                                null
                            },
                        leadingContent = {
                            AsyncImage(
                                model = child.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.small),
                            )
                        },
                        trailingContent = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                child.durationSeconds?.let { durationSeconds ->
                                    Text(
                                        text = makeTimeString(durationSeconds * 1_000L),
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                }
                                if (!selectionMode) {
                                    PrimaryFilledIconButton(
                                        icon = R.drawable.delete,
                                        contentDescription = stringResource(R.string.remove_download),
                                        onClick = { onRemoveChild(child) },
                                    )
                                }
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryFilledIconButton(
    icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    FilledIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors =
            IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Shows the value [entry] has for each level of the active sort chain, in chain order, so the
 * position of an item in the Downloaded list can be traced back to the criteria picked in the
 * sort header. The primary level uses the same accent as its header chip, and each chip carries
 * the level's direction arrow. Name and artist are omitted: the title and supporting line
 * already show exactly the text those levels compare.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SortValueChips(
    entry: DownloadEntryUiModel,
    sortChain: List<StoredSongSortKey>,
    modifier: Modifier = Modifier,
) {
    val levels = sortChain.withIndex().filter { (_, key) -> key.type.hasVisibleSortValue() }
    if (levels.isEmpty()) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        levels.forEach { (index, key) ->
            val isPrimary = index == 0
            Surface(
                shape = MaterialTheme.shapes.small,
                color =
                    if (isPrimary) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                contentColor =
                    if (isPrimary) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_downward),
                        contentDescription =
                            stringResource(
                                if (key.descending) R.string.sort_order_descending else R.string.sort_order_ascending,
                            ),
                        modifier =
                            Modifier
                                .size(12.dp)
                                .rotate(if (key.descending) 0f else 180f),
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text =
                            stringResource(
                                R.string.sort_value_format,
                                stringResource(key.type.labelRes()),
                                entry.sortValueText(key.type),
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Name and artist are already visible as the entry's title and supporting line. */
private fun StoredSongSortType.hasVisibleSortValue(): Boolean =
    this != StoredSongSortType.NAME && this != StoredSongSortType.ARTIST

private fun List<StoredSongSortKey>.hasVisibleSortValues(): Boolean = any { key -> key.type.hasVisibleSortValue() }

/** Formats the exact value [DownloadLibraryViewModel] compares for [type]. */
@Composable
private fun DownloadEntryUiModel.sortValueText(type: StoredSongSortType): String =
    when (type) {
        StoredSongSortType.DATE_ADDED -> {
            val formatter = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT) }
            if (downloadedAtMs > 0L) {
                formatter.format(Instant.ofEpochMilli(downloadedAtMs).atZone(ZoneId.systemDefault()))
            } else {
                stringResource(R.string.unknown)
            }
        }

        StoredSongSortType.NAME -> title
        StoredSongSortType.ARTIST -> supportingText.orEmpty()
        StoredSongSortType.PLAY_COUNT ->
            pluralStringResource(
                R.plurals.n_time,
                playCount.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                playCount,
            )

        StoredSongSortType.PLAY_TIME -> makeTimeString(playTimeMs)
        StoredSongSortType.SIZE -> formatFileSize(sizeBytes)
        StoredSongSortType.DURATION -> makeTimeString(totalDurationSeconds * 1_000L)
        StoredSongSortType.BITRATE ->
            if (bitrate > 0) "${bitrate / 1000} kbps" else stringResource(R.string.unknown)
    }

@Composable
private fun DownloadSectionUiModel.countText(): String =
    when (mediaType) {
        DownloadMediaType.PLAYLIST -> pluralStringResource(R.plurals.n_playlist, entries.size, entries.size)
        DownloadMediaType.ALBUM -> pluralStringResource(R.plurals.n_album, entries.size, entries.size)
        DownloadMediaType.SONG -> pluralStringResource(R.plurals.n_song, entries.size, entries.size)
    }

private fun DownloadMediaType.titleRes(): Int =
    when (this) {
        DownloadMediaType.PLAYLIST -> R.string.playlists
        DownloadMediaType.ALBUM -> R.string.albums
        DownloadMediaType.SONG -> R.string.songs
    }

private fun DownloadMediaType.iconRes(): Int =
    when (this) {
        DownloadMediaType.PLAYLIST -> R.drawable.queue_music
        DownloadMediaType.ALBUM -> R.drawable.album
        DownloadMediaType.SONG -> R.drawable.music_note
    }

private fun DownloadEntryUiModel.placeholderIcon(): Int =
    when {
        destinationRoute?.startsWith("album/") == true -> R.drawable.album
        destinationRoute != null -> R.drawable.queue_music
        else -> R.drawable.music_note
    }

private fun DownloadLibraryScreenState.selectedTab(): DownloadLibraryTab =
    when (this) {
        is DownloadLibraryScreenState.Loading -> selectedTab
        is DownloadLibraryScreenState.Success -> selectedTab
        is DownloadLibraryScreenState.Empty -> selectedTab
        is DownloadLibraryScreenState.Error -> selectedTab
    }

private fun DownloadLibraryScreenState.query(): String =
    when (this) {
        is DownloadLibraryScreenState.Loading -> query
        is DownloadLibraryScreenState.Success -> query
        is DownloadLibraryScreenState.Empty -> query
        is DownloadLibraryScreenState.Error -> query
    }

private fun DownloadLibraryScreenState.isSearchActive(): Boolean =
    when (this) {
        is DownloadLibraryScreenState.Loading -> isSearchActive
        is DownloadLibraryScreenState.Success -> isSearchActive
        is DownloadLibraryScreenState.Empty -> isSearchActive
        is DownloadLibraryScreenState.Error -> isSearchActive
    }

@Composable
private fun DownloadRemovalConfirmation.confirmationMessage(): String =
    when (this) {
        is DownloadRemovalConfirmation.Entry -> stringResource(R.string.remove_download_confirm)
        is DownloadRemovalConfirmation.Section -> stringResource(R.string.remove_download_section_confirm)
        is DownloadRemovalConfirmation.Selection ->
            pluralStringResource(R.plurals.remove_selected_downloads_confirm, entries.size, entries.size)
    }

private const val RESTORED_QUEUE_ITEM_KEY = "restored_queue"
private const val SORT_HEADER_ITEM_KEY = "sort_header"
private const val CONTENT_TYPE_SORT_HEADER = "download_sort_header"
private const val CONTENT_TYPE_RESTORED_QUEUE = "restored_download_queue"
private const val CONTENT_TYPE_SECTION_HEADER = "download_section_header"
private const val CONTENT_TYPE_DOWNLOAD_ENTRY = "download_entry"
private const val CONTENT_TYPE_SECTION_SPACER = "download_section_spacer"
