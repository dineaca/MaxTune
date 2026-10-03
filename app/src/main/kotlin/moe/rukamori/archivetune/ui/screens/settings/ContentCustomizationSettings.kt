/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import android.net.Uri
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.*
import moe.rukamori.archivetune.home.homeSectionIconRes
import moe.rukamori.archivetune.home.homeSectionTitleRes
import moe.rukamori.archivetune.ui.screens.library.libraryFilterIconRes
import moe.rukamori.archivetune.ui.screens.library.libraryFilterTitleRes
import moe.rukamori.archivetune.ui.screens.library.libraryMixSectionIconRes
import moe.rukamori.archivetune.ui.screens.library.libraryMixSectionTitleRes
import moe.rukamori.archivetune.ui.screens.library.libraryShortcutIconRes
import moe.rukamori.archivetune.ui.screens.library.libraryShortcutTitleRes
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.HomeLayoutViewModel
import moe.rukamori.archivetune.viewmodels.AutoFoldersViewModel
import moe.rukamori.archivetune.viewmodels.AutoPlaceableGroup
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.lazy.rememberLazyListState

/**
 * Landing screen for "Customize content" in Appearance settings.
 *
 * Mirrors the Android Auto layout editor: Home and Library are folders whose contents open on their
 * own page rather than expanding inline, so each list gets a full screen to reorder and toggle in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentCustomizationSettings(
    navController: NavController,
    viewModel: HomeLayoutViewModel = hiltViewModel(),
) {
    // Instantiated for its side effect: hydrating the Home shelf catalog so the Home sub-page can
    // list remote shelves as soon as it is opened.
    viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.android_auto_customize_content)) }, navigationIcon = {
            IconButton(onClick = navController::navigateUp) { Icon(painterResource(R.drawable.arrow_back), null) }
        }) },
        contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "home_folder") {
                ReorderRow(
                    key = "content_home", title = stringResource(R.string.customize_content_home_tab),
                    iconRes = R.drawable.home_filled, thumbnailUrl = null, hidden = false,
                    configurable = true,
                    onConfigure = { navController.navigate("settings/content_customization/home") },
                    onRowClick = { navController.navigate("settings/content_customization/home") },
                    onVisibilityChange = {},
                    dragModifier = Modifier, showVisibilityToggle = false, showDragHandle = false,
                )
            }
            item(key = "library_folder") {
                ReorderRow(
                    key = "content_library", title = stringResource(R.string.customize_content_library_tab),
                    // Same icon as the Library entry of the navigation bar, as Home uses Home's.
                    iconRes = R.drawable.library_filled, thumbnailUrl = null, hidden = false,
                    configurable = true,
                    onConfigure = { navController.navigate("settings/content_customization/library") },
                    onRowClick = { navController.navigate("settings/content_customization/library") },
                    onVisibilityChange = {},
                    dragModifier = Modifier, showVisibilityToggle = false, showDragHandle = false,
                )
            }
            item(key = "home_top_bar") {
                ReorderRow(
                    key = "content_home_top_bar", title = stringResource(R.string.customize_content_home_top_bar),
                    iconRes = R.drawable.more_horiz, thumbnailUrl = null, hidden = false,
                    configurable = true,
                    onConfigure = { navController.navigate("settings/content_customization/home_top_bar") },
                    onRowClick = { navController.navigate("settings/content_customization/home_top_bar") },
                    onVisibilityChange = {},
                    dragModifier = Modifier, showVisibilityToggle = false, showDragHandle = false,
                )
            }
        }
    }
}

@androidx.annotation.StringRes
private fun homeTopBarActionTitleRes(action: HomeTopBarAction): Int =
    when (action) {
        HomeTopBarAction.HISTORY -> R.string.history
        HomeTopBarAction.NEWS -> R.string.news
        HomeTopBarAction.NEW_RELEASES -> R.string.new_releases
    }

@androidx.annotation.DrawableRes
private fun homeTopBarActionIconRes(action: HomeTopBarAction): Int =
    when (action) {
        HomeTopBarAction.HISTORY -> R.drawable.history
        HomeTopBarAction.NEWS -> R.drawable.newspaper
        HomeTopBarAction.NEW_RELEASES -> R.drawable.new_release
    }

/**
 * Home top bar editor: reorder and show/hide the History, News and New releases buttons (Settings
 * always stays, last), and show/hide the floating "…" button of the Home screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentCustomizationHomeTopBarSettings(
    navController: NavController,
) {
    val (actionOrder, setActionOrder) = rememberPreference(HomeTopBarActionOrderKey, "")
    val (hiddenActions, setHiddenActions) = rememberPreference(HomeTopBarActionHiddenKey, emptySet<String>())
    val (showOverflowFab, setShowOverflowFab) = rememberPreference(ShowHomeOverflowFabKey, true)
    val storedActions = remember(actionOrder) { actionOrder.toHomeTopBarActionOrder() }
    // Reordered locally during a drag and persisted when it ends; see ContentCustomizationLibrarySettings.
    var actions by remember { mutableStateOf(storedActions) }
    var pendingOrder by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = actions.indexOfFirst { "top_bar:${it.name}" == from.key }
        val toIndex = actions.indexOfFirst { "top_bar:${it.name}" == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            actions = actions.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            pendingOrder = true
        }
    }
    LaunchedEffect(storedActions) {
        if (!pendingOrder && !reorderState.isAnyItemDragging) actions = storedActions
    }
    LaunchedEffect(reorderState.isAnyItemDragging) {
        if (!reorderState.isAnyItemDragging && pendingOrder) {
            setActionOrder(actions.toHomeTopBarActionPreference())
            pendingOrder = false
        }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.customize_content_home_top_bar)) }, navigationIcon = {
            IconButton(onClick = navController::navigateUp) { Icon(painterResource(R.drawable.arrow_back), null) }
        }) },
        contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "__hint__") { ReorderHint(R.string.android_auto_reorder_hint) }
            items(actions, key = { "top_bar:${it.name}" }) { action ->
                ReorderableItem(reorderState, key = "top_bar:${action.name}") {
                    ReorderRow(
                        key = "top_bar:${action.name}",
                        title = stringResource(homeTopBarActionTitleRes(action)),
                        iconRes = homeTopBarActionIconRes(action),
                        thumbnailUrl = null,
                        hidden = action.name in hiddenActions,
                        configurable = false,
                        onConfigure = {},
                        onVisibilityChange = { visible ->
                            setHiddenActions(if (visible) hiddenActions - action.name else hiddenActions + action.name)
                        },
                        dragModifier = Modifier.draggableHandle(),
                    )
                }
            }
            item(key = "__fab_spacer__") { Spacer(Modifier.height(8.dp)) }
            item(key = "home_overflow_fab") {
                // A fixed control rather than a top bar button, so it has a switch but no handle.
                ReorderRow(
                    key = "home_overflow_fab",
                    title = stringResource(R.string.customize_content_home_overflow_fab),
                    iconRes = R.drawable.more_horiz,
                    thumbnailUrl = null,
                    hidden = !showOverflowFab,
                    configurable = false,
                    onConfigure = {},
                    onVisibilityChange = setShowOverflowFab,
                    dragModifier = Modifier,
                    showDragHandle = false,
                )
            }
        }
    }
}

/**
 * Home shelves editor: reorder and toggle the shelves shown on the phone Home feed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentCustomizationHomeSettings(
    navController: NavController,
    viewModel: HomeLayoutViewModel = hiltViewModel(),
    foldersViewModel: AutoFoldersViewModel = hiltViewModel(),
) {
    viewModel.state.collectAsStateWithLifecycle()
    val foldersState by foldersViewModel.state.collectAsStateWithLifecycle()
    val (order, setOrder) = rememberPreference(HomeSectionOrderKey, "")
    val (hidden, setHidden) = rememberPreference(HomeSectionHiddenKey, emptySet<String>())
    // Share the Auto picker catalog so dynamic shelves and their child folders stay in sync.
    val available = foldersState.available.filter { it.group == AutoPlaceableGroup.HOME_SHELF }
    val ordered = remember(order, available) {
        orderedHomeSections(order, available.map { it.key })
    }
    val titleByKey = remember(available) { available.associate { it.key to it.title } }
    val childKeys = remember(available) { available.filter { it.children.isNotEmpty() }.map { it.key }.toSet() }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromHome = ordered.indexOfFirst { "home:$it" == from.key }
        val toHome = ordered.indexOfFirst { "home:$it" == to.key }
        if (fromHome >= 0 && toHome >= 0) {
            val reordered = ordered.toMutableList().apply { add(toHome, removeAt(fromHome)) }
            setOrder(persistHomeSectionOrder(order, reordered))
        }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.customize_content_home_tab)) }, navigationIcon = {
            IconButton(onClick = navController::navigateUp) { Icon(painterResource(R.drawable.arrow_back), null) }
        }) },
        contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { ReorderHint(R.string.android_auto_reorder_hint) }
            items(ordered, key = { "home:$it" }) { key ->
                val title = titleByKey[key] ?: homeSectionTitleRes(key)?.let { stringResource(it) } ?: HomeSectionKeys.remoteTitle(key)
                ReorderableItem(reorderState, key = "home:$key") {
                    val identity = homeSectionVisibilityIdentity(key)
                    val openChildren: () -> Unit = {
                        navController.navigate("settings/content_customization/home_shelf/${Uri.encode(key)}")
                    }
                    ReorderRow(key, title, homeSectionIconRes(key), null, hidden.any { homeSectionVisibilityIdentity(it) == identity }, key in childKeys, openChildren,
                        onVisibilityChange = { visible ->
                            setHidden(if (visible) hidden.filterNot { homeSectionVisibilityIdentity(it) == identity }.toSet() else hidden + key)
                        },
                        dragModifier = Modifier.draggableHandle(), onRowClick = if (key in childKeys) openChildren else null)
                }
            }
        }
    }
}

/**
 * Library filters editor: reorder and toggle the chips shown on the Library screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentCustomizationLibrarySettings(
    navController: NavController,
) {
    val (libraryOrder, setLibraryOrder) = rememberPreference(LibraryChipOrderKey, DefaultLibraryFilterOrderPreference)
    val (libraryHidden, setLibraryHidden) = rememberPreference(LibraryChipHiddenKey, emptySet<String>())
    // Keep this list in step with what the Library screen actually shows: the Spotify tab only
    // appears when Spotify playlists are enabled and an account is logged in, so it must not be
    // offered here otherwise. Same gate as LibraryScreen.libraryFilters.
    val (showSpotifyPlaylists) = rememberPreference(ShowSpotifyPlaylistsKey, defaultValue = false)
    val (spotifySpDc) = rememberPreference(SpotifySpDcKey, defaultValue = "")
    val spotifyAvailable = showSpotifyPlaylists && spotifySpDc.isNotBlank()
    val storedItems =
        remember(libraryOrder, spotifyAvailable) {
            libraryOrder
                .toLibraryFilterOrder()
                .filter { spotifyAvailable || it != LibraryFilter.SPOTIFY }
        }
    // A drag delivers its moves faster than DataStore writes land, so reordering straight from the
    // stored preference computed each move from a list that had not caught up with the previous one
    // and the Library screen could end up with a different order than the one dropped here. The
    // list is therefore reordered locally during the drag and persisted once, when the drag ends.
    var libraryItems by remember { mutableStateOf(storedItems) }
    var pendingOrder by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromLibrary = libraryItems.indexOfFirst { "library:${it.name}" == from.key }
        val toLibrary = libraryItems.indexOfFirst { "library:${it.name}" == to.key }
        if (fromLibrary >= 0 && toLibrary >= 0) {
            libraryItems = libraryItems.toMutableList().apply { add(toLibrary, removeAt(fromLibrary)) }
            pendingOrder = true
        }
    }
    LaunchedEffect(storedItems) {
        if (!pendingOrder && !reorderState.isAnyItemDragging) libraryItems = storedItems
    }
    LaunchedEffect(reorderState.isAnyItemDragging) {
        if (!reorderState.isAnyItemDragging && pendingOrder) {
            setLibraryOrder(libraryItems.toLibraryFilterPreference())
            pendingOrder = false
        }
    }
    val openLibrarySections: () -> Unit = { navController.navigate("settings/content_customization/library_sections") }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.customize_content_library_tab)) }, navigationIcon = {
            IconButton(onClick = navController::navigateUp) { Icon(painterResource(R.drawable.arrow_back), null) }
        }) },
        contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { ReorderHint(R.string.android_auto_reorder_hint) }
            items(libraryItems, key = { "library:${it.name}" }) { filter ->
                // The "Library" tab has sub-items (the sections of its page), opened by tapping it.
                val hasSections = filter == LibraryFilter.LIBRARY
                ReorderableItem(reorderState, key = "library:${filter.name}") {
                    ReorderRow(
                        key = "library:${filter.name}",
                        title = stringResource(libraryFilterTitleRes(filter)),
                        iconRes = libraryFilterIconRes(filter),
                        thumbnailUrl = null,
                        hidden = filter.name in libraryHidden,
                        configurable = hasSections,
                        onConfigure = if (hasSections) openLibrarySections else ({}),
                        onVisibilityChange = { visible ->
                            setLibraryHidden(if (visible) libraryHidden - filter.name else libraryHidden + filter.name)
                        },
                        showVisibilityToggle = true,
                        dragModifier = Modifier.draggableHandle(),
                        onRowClick = if (hasSections) openLibrarySections else null,
                    )
                }
            }
        }
    }
}

private const val LibrarySectionKeyPrefix = "section:"
private const val LibraryShortcutKeyPrefix = "shortcut:"

private fun LibraryMixSection.reorderKey(): String = LibrarySectionKeyPrefix + name

private fun LibraryShortcut.reorderKey(): String = LibraryShortcutKeyPrefix + name

/**
 * Editor for the sections of the Library tab's "Library" page (Library tab > Library).
 *
 * "Most played" is pinned first and the shortcut cards second; the cards reorder only among
 * themselves, and the sections after them only among themselves. Every entry can be switched off.
 * What is set here is what [moe.rukamori.archivetune.ui.screens.library.LibraryMixScreen] renders.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentCustomizationLibrarySectionsSettings(
    navController: NavController,
) {
    val (sectionOrder, setSectionOrder) = rememberPreference(LibraryMixSectionOrderKey, "")
    val (hiddenSections, setHiddenSections) = rememberPreference(LibraryMixSectionHiddenKey, emptySet<String>())
    val (shortcutOrder, setShortcutOrder) = rememberPreference(LibraryShortcutOrderKey, "")
    val (hiddenShortcuts, setHiddenShortcuts) = rememberPreference(LibraryShortcutHiddenKey, emptySet<String>())
    val (likedMoreSongsEnabled) = rememberPreference(LikedMoreSongsKey, false)
    val (topSize) = rememberPreference(TopSize, "50")

    val storedSections = remember(sectionOrder) { sectionOrder.toLibraryMixSectionOrder() }
    val storedShortcuts = remember(shortcutOrder) { shortcutOrder.toLibraryShortcutOrder() }
    // Reordered locally during a drag and persisted when it ends; see ContentCustomizationLibrarySettings.
    var sections by remember { mutableStateOf(storedSections) }
    var shortcuts by remember { mutableStateOf(storedShortcuts) }
    var pendingSections by remember { mutableStateOf(false) }
    var pendingShortcuts by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        when {
            // Shortcut cards move only among themselves.
            fromKey.startsWith(LibraryShortcutKeyPrefix) && toKey.startsWith(LibraryShortcutKeyPrefix) -> {
                val fromIndex = shortcuts.indexOfFirst { it.reorderKey() == fromKey }
                val toIndex = shortcuts.indexOfFirst { it.reorderKey() == toKey }
                if (fromIndex >= 0 && toIndex >= 0) {
                    shortcuts = shortcuts.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
                    pendingShortcuts = true
                }
            }

            // Sections move only among the reorderable ones, never above the pinned two.
            fromKey.startsWith(LibrarySectionKeyPrefix) && toKey.startsWith(LibrarySectionKeyPrefix) -> {
                val fromIndex = sections.indexOfFirst { it.reorderKey() == fromKey }
                val toIndex = sections.indexOfFirst { it.reorderKey() == toKey }
                if (fromIndex >= 0 && toIndex >= 0 &&
                    sections[fromIndex] !in FixedLibraryMixSections &&
                    sections[toIndex] !in FixedLibraryMixSections
                ) {
                    sections = sections.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
                    pendingSections = true
                }
            }
        }
    }
    LaunchedEffect(storedSections) {
        if (!pendingSections && !reorderState.isAnyItemDragging) sections = storedSections
    }
    LaunchedEffect(storedShortcuts) {
        if (!pendingShortcuts && !reorderState.isAnyItemDragging) shortcuts = storedShortcuts
    }
    LaunchedEffect(reorderState.isAnyItemDragging) {
        if (reorderState.isAnyItemDragging) return@LaunchedEffect
        if (pendingSections) {
            setSectionOrder(sections.toLibraryMixSectionPreference())
            pendingSections = false
        }
        if (pendingShortcuts) {
            setShortcutOrder(shortcuts.toLibraryShortcutPreference())
            pendingShortcuts = false
        }
    }

    // "Liked more songs" is offered only while its setting is on, as its card on the Library page.
    val visibleShortcuts =
        remember(shortcuts, likedMoreSongsEnabled) {
            shortcuts.filter { it != LibraryShortcut.LIKED_MORE || likedMoreSongsEnabled }
        }
    val reorderableSections = remember(sections) { sections.filterNot { it in FixedLibraryMixSections } }
    val myTopTitle = stringResource(R.string.my_top)

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.filter_library)) }, navigationIcon = {
            IconButton(onClick = navController::navigateUp) { Icon(painterResource(R.drawable.arrow_back), null) }
        }) },
        contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "__hint__") { ReorderHint(R.string.library_sections_reorder_hint) }

            // 1. Most played: pinned first, so it has a switch but no drag handle.
            item(key = LibraryMixSection.MOST_PLAYED.reorderKey()) {
                val section = LibraryMixSection.MOST_PLAYED
                ReorderRow(
                    key = section.reorderKey(),
                    title = stringResource(libraryMixSectionTitleRes(section)),
                    iconRes = libraryMixSectionIconRes(section),
                    thumbnailUrl = null,
                    hidden = section.name in hiddenSections,
                    configurable = false,
                    onConfigure = {},
                    onVisibilityChange = { visible ->
                        setHiddenSections(if (visible) hiddenSections - section.name else hiddenSections + section.name)
                    },
                    dragModifier = Modifier,
                    showDragHandle = false,
                )
            }

            // 2. Shortcut cards: pinned second as a group, reorderable only among themselves.
            item(key = "__shortcuts_caption__") {
                Text(
                    text = stringResource(libraryMixSectionTitleRes(LibraryMixSection.SHORTCUTS)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                )
            }
            items(visibleShortcuts, key = { it.reorderKey() }) { shortcut ->
                ReorderableItem(reorderState, key = shortcut.reorderKey()) {
                    Box(Modifier.padding(start = 16.dp)) {
                        ReorderRow(
                            key = shortcut.reorderKey(),
                            title =
                                if (shortcut == LibraryShortcut.MY_TOP) {
                                    "$myTopTitle $topSize"
                                } else {
                                    stringResource(libraryShortcutTitleRes(shortcut))
                                },
                            iconRes = libraryShortcutIconRes(shortcut),
                            thumbnailUrl = null,
                            hidden = shortcut.name in hiddenShortcuts,
                            configurable = false,
                            onConfigure = {},
                            onVisibilityChange = { visible ->
                                setHiddenShortcuts(if (visible) hiddenShortcuts - shortcut.name else hiddenShortcuts + shortcut.name)
                            },
                            dragModifier = Modifier.draggableHandle(),
                        )
                    }
                }
            }

            // 3. The remaining sections, reorderable among themselves.
            item(key = "__sections_spacer__") { Spacer(Modifier.height(8.dp)) }
            items(reorderableSections, key = { it.reorderKey() }) { section ->
                ReorderableItem(reorderState, key = section.reorderKey()) {
                    ReorderRow(
                        key = section.reorderKey(),
                        title = stringResource(libraryMixSectionTitleRes(section)),
                        iconRes = libraryMixSectionIconRes(section),
                        thumbnailUrl = null,
                        hidden = section.name in hiddenSections,
                        configurable = false,
                        onConfigure = {},
                        onVisibilityChange = { visible ->
                            setHiddenSections(if (visible) hiddenSections - section.name else hiddenSections + section.name)
                        },
                        dragModifier = Modifier.draggableHandle(),
                    )
                }
            }
        }
    }
}
