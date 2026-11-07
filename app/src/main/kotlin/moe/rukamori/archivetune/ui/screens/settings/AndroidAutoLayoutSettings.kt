/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.datastore.preferences.core.Preferences
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoBrowseEntry
import moe.rukamori.archivetune.constants.AutoCustomFolder
import moe.rukamori.archivetune.constants.AutoHomeChildHiddenKey
import moe.rukamori.archivetune.constants.AutoHomeChildOrderKey
import moe.rukamori.archivetune.constants.AutoTopLevelEntry
import moe.rukamori.archivetune.constants.deserializeAutoBrowseOrder
import moe.rukamori.archivetune.constants.deserializeAutoBrowseStringOrder
import moe.rukamori.archivetune.constants.deserializeAutoHomeChildOrder
import moe.rukamori.archivetune.constants.orderedAutoHomeChildKeys
import moe.rukamori.archivetune.constants.serializeAutoHomeChildOrder
import moe.rukamori.archivetune.playback.AutoArtworkRepository
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.AutoFoldersViewModel
import moe.rukamori.archivetune.viewmodels.AutoPlaceableItem
import moe.rukamori.archivetune.viewmodels.HomeLayoutViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun AndroidAutoLayoutSettings(navController: NavController) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.android_auto_customize_layout)) },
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
        AndroidAutoLayoutList(
            navController = navController,
            modifier =
                Modifier
                    .padding(top = innerPadding.calculateTopPadding())
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ),
        )
    }
}

/**
 * Single editor for everything Android Auto shows.
 *
 * The car root is the fixed Home folder followed by the folders listed here, so this screen edits
 * the root itself. Below it are the Home folder's shelves, listed inline rather than behind a
 * per-entry configuration button because they are the part users actually want to curate â€” the
 * YouTube Music shelves ("Mixed for you", "Trending songs for you", "Featured playlists for you", â€¦)
 * change per account and were otherwise invisible from this screen.
 */
@Composable
private fun AndroidAutoLayoutList(
    navController: NavController,
    modifier: Modifier = Modifier,
    viewModel: HomeLayoutViewModel = hiltViewModel(),
    foldersViewModel: AutoFoldersViewModel = hiltViewModel(),
) {
    // Instantiated for its side effect: it hydrates the Home shelf catalog from YouTube Music, which
    // is what populates the remote shelves in the folder editor's item picker.
    val layoutState by viewModel.state.collectAsStateWithLifecycle()
    val foldersState by foldersViewModel.state.collectAsStateWithLifecycle()

    val folders = foldersState.folders
    val folderById = remember(folders) { folders.associateBy { it.id } }
    val folderIds = remember(folders) { folders.map { it.id } }
    val entries = remember { mutableStateListOf<String>() }
    LaunchedEffect(folderIds) {
        if (entries != folderIds) {
            entries.clear()
            entries.addAll(folderIds)
        }
    }
    var showAddFolder by remember { mutableStateOf(false) }

    val lazyListState = rememberLazyListState()
    val reorderableState =
        rememberReorderableLazyListState(lazyListState) { from, to ->
            // Flat layout: [hint][folder rowsâ€¦][add folder]. Home is index 0 of the folder list and
            // is pinned there by the view model, so dropping onto it is a no-op rather than an error.
            val start = 1
            val end = start + entries.size
            if (from.index in start until end && to.index in start until end) {
                entries.add(to.index - start, entries.removeAt(from.index - start))
                foldersViewModel.reorderFolders(entries.toList())
            }
        }

    LazyColumn(
        state = lazyListState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "__hint__") {
            ReorderHint(R.string.android_auto_root_hint)
        }
        items(entries, key = { "folder:$it" }) { folderId ->
            val folder = folderById[folderId] ?: return@items
            ReorderableItem(reorderableState, key = "folder:$folderId") {
                ReorderRow(
                    key = folderId,
                    title = autoFolderTitle(folder),
                    iconRes = if (folder.isHome) R.drawable.home_filled else R.drawable.snippet_folder,
                    thumbnailUrl = null,
                    hidden = folder.hidden,
                    configurable = true,
                    onConfigure = { navController.navigate("settings/android_auto/folders/$folderId") },
                    onRowClick = { navController.navigate("settings/android_auto/folders/$folderId") },
                    // Home is the browse entry point, so it cannot be hidden either.
                    showVisibilityToggle = !folder.isHome,
                    onVisibilityChange = { visible -> foldersViewModel.setFolderHidden(folderId, !visible) },
                    tile = folder.tile,
                    onTileChange = { asTile -> foldersViewModel.setFolderTile(folderId, asTile) },
                    dragModifier = Modifier.draggableHandle(),
                )
            }
        }
        item(key = "__add_folder__") {
            TextButton(onClick = { showAddFolder = true }) {
                Text(stringResource(R.string.android_auto_add_folder))
            }
        }
        if (layoutState.isLoading) {
            item(key = "__loading__") {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }

    AddFolderDialogHost(
        show = showAddFolder,
        onDismiss = { showAddFolder = false },
        onConfirm = { title ->
            foldersViewModel.addFolder(title)
            showAddFolder = false
        },
    )
}

/**
 * Full-screen editor for the contents of a Home/Library shelf ("Similar to…", "From your library",
 * …). Mirrors the folder editor: a shelf's sub-folders/playlists can be reordered and toggled here,
 * and any child that itself contains more drills down into the same screen. Overrides persist in
 * [AutoHomeChildHiddenKey]/[AutoHomeChildOrderKey] and are applied by the car browse tree.
 */
@Composable
fun AutoHomeShelfEditor(
    navController: NavController,
    shelfKey: String,
    viewModel: AutoFoldersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val root = state.available.firstOrNull { it.key == shelfKey }
    // Drill-down happens in-screen: the path is the chain of keys from the shelf to the open node.
    var path by remember(shelfKey) { mutableStateOf(listOf(shelfKey)) }
    val current: AutoPlaceableItem? =
        remember(root, path) {
            var node = root
            for (segment in path.drop(1)) {
                node = node?.children?.firstOrNull { it.key == segment }
            }
            node
        }
    val currentKey = path.last()

    val (hidden, setHidden) = rememberPreference(AutoHomeChildHiddenKey, emptySet<String>())
    val (orderRaw, setOrderRaw) = rememberPreference(AutoHomeChildOrderKey, "")
    val orderMap = remember(orderRaw) { deserializeAutoHomeChildOrder(orderRaw) }

    var showReset by remember { mutableStateOf(false) }

    val children = current?.children.orEmpty()
    val childByKey = remember(children) { children.associateBy { it.key } }
    val orderedKeys =
        remember(orderMap, children, currentKey) {
            orderedAutoHomeChildKeys(orderMap[currentKey].orEmpty(), children.map { it.key })
        }

    val listState = rememberLazyListState()
    val reorderState =
        rememberReorderableLazyListState(listState) { from, to ->
            val fromIndex = orderedKeys.indexOfFirst { "child:$it" == from.key }
            val toIndex = orderedKeys.indexOfFirst { "child:$it" == to.key }
            if (fromIndex >= 0 && toIndex >= 0) {
                val reordered = orderedKeys.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
                setOrderRaw(serializeAutoHomeChildOrder(orderMap + (currentKey to reordered)))
            }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(current?.title ?: shelfKey) },
                navigationIcon = {
                    IconButton(
                        onClick = { if (path.size > 1) path = path.dropLast(1) else navController.navigateUp() },
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
                    }
                },
                actions = {
                    // Home shelves and their sub-shelves are folders too, so they get the same
                    // "Reset folder" affordance as the custom folder editor.
                    IconButton(
                        onClick = { showReset = true },
                        onLongClick = { showReset = true },
                    ) {
                        Icon(
                            painterResource(R.drawable.restore),
                            contentDescription = stringResource(R.string.android_auto_reset_folder),
                        )
                    }
                },
            )
        },
        contentWindowInsets = LocalPlayerAwareWindowInsets.current,
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "__hint__") { ReorderHint(R.string.android_auto_reorder_hint) }
            items(orderedKeys, key = { "child:$it" }) { childKey ->
                val child = childByKey[childKey] ?: return@items
                val hasChildren = child.children.isNotEmpty()
                ReorderableItem(reorderState, key = "child:$childKey") {
                    ReorderRow(
                        key = childKey,
                        title = child.title,
                        iconRes = child.iconRes,
                        thumbnailUrl = child.thumbnailUrl,
                        hidden = childKey in hidden,
                        configurable = hasChildren,
                        onConfigure = { if (hasChildren) path = path + childKey },
                        onRowClick = if (hasChildren) ({ path = path + childKey }) else null,
                        onVisibilityChange = { visible ->
                            setHidden(if (visible) hidden - childKey else hidden + childKey)
                        },
                        dragModifier = Modifier.draggableHandle(),
                    )
                }
            }
        }
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text(stringResource(R.string.android_auto_reset_folder)) },
            text = { Text(stringResource(R.string.android_auto_reset_folder_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    // Drop this shelf's saved order and un-hide its children, restoring the
                    // account's default layout for the open shelf.
                    val childKeys = children.map { it.key }.toSet()
                    setHidden(hidden - childKeys)
                    setOrderRaw(serializeAutoHomeChildOrder(orderMap - currentKey))
                    showReset = false
                }) {
                    Text(stringResource(R.string.android_auto_reset_folder))
                }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun AddFolderDialogHost(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    if (show) {
        TextPromptDialog(
            titleRes = R.string.android_auto_add_folder,
            initialValue = "",
            onDismiss = onDismiss,
            onConfirm = onConfirm,
        )
    }
}

@Composable
internal fun <T> AutoBrowseReorderList(
    orderKey: Preferences.Key<String>,
    hiddenKey: Preferences.Key<Set<String>>,
    defaults: List<T>,
    titleResFor: (T) -> Int,
    iconResFor: (T) -> Int,
    modifier: Modifier = Modifier,
    isConfigurable: (T) -> Boolean = { false },
    onConfigure: (T) -> Unit = {},
    deserializeOrder: (String?) -> List<T> = { deserializeAutoBrowseOrder(it, defaults) },
    // When set, at most this many entries can be visible (not hidden) at once. Used by the media
    // player buttons screen because the media notification only surfaces a couple of custom actions.
    maxVisible: Int? = null,
    // Hidden set used until the user changes it; must match what the consumer of [hiddenKey] assumes.
    defaultHidden: Set<String> = emptySet(),
    // Optional row above the reorder hint, e.g. the switch that turns the whole list on or off.
    header: (@Composable () -> Unit)? = null,
    // Whether the "drag to reorder" hint is shown above the entries.
    showReorderHint: Boolean = true,
) where T : Enum<T>, T : AutoBrowseEntry {
    val context = LocalContext.current
    val (orderStr, setOrderStr) = rememberPreference(orderKey, defaultValue = "")
    val (hidden, setHidden) = rememberPreference(hiddenKey, defaultValue = defaultHidden)
    val byName = remember(defaults) { defaults.associateBy { it.entryName } }
    val persistedOrder =
        remember(orderStr, defaults) {
            deserializeOrder(orderStr).map { it.entryName }
        }
    val entries = remember { mutableStateListOf<String>() }
    LaunchedEffect(persistedOrder) {
        if (entries != persistedOrder) {
            entries.clear()
            entries.addAll(persistedOrder)
        }
    }

    // Enforce the cap on entry: an existing layout (or the all-visible default) may have more than
    // [maxVisible] active, so trim the extras down to the first few in order and persist it.
    if (maxVisible != null) {
        LaunchedEffect(persistedOrder, hidden) {
            val visible = persistedOrder.filter { it !in hidden }
            if (visible.size > maxVisible) {
                val keep = visible.take(maxVisible).toHashSet()
                val trimmed = persistedOrder.filterNot { it in keep }.toHashSet()
                if (trimmed != hidden) setHidden(trimmed)
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState =
        rememberReorderableLazyListState(lazyListState) { from, to ->
            // By key, so the rows above the entries (hint, optional header) never shift the indices.
            val fromIndex = (from.key as? String)?.let(entries::indexOf) ?: -1
            val toIndex = (to.key as? String)?.let(entries::indexOf) ?: -1
            if (fromIndex in entries.indices && toIndex in entries.indices) {
                entries.add(toIndex, entries.removeAt(fromIndex))
                setOrderStr(entries.joinToString(","))
            }
        }

    LazyColumn(
        state = lazyListState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (header != null) {
            item(key = "__header__") { header() }
        }
        if (showReorderHint) {
            item(key = "__hint__") {
                ReorderHint()
            }
        }
        items(entries, key = { it }) { key ->
            val entry = byName[key] ?: return@items
            ReorderableItem(reorderableState, key = key) {
                ReorderRow(
                    key = key,
                    title = stringResource(titleResFor(entry)),
                    iconRes = iconResFor(entry),
                    thumbnailUrl = null,
                    hidden = key in hidden,
                    configurable = isConfigurable(entry),
                    onConfigure = { onConfigure(entry) },
                    onVisibilityChange = { visible ->
                        if (visible) {
                            val currentVisible = entries.count { it !in hidden }
                            if (maxVisible == null || currentVisible < maxVisible) {
                                setHidden(hidden - key)
                            } else {
                                Toast
                                    .makeText(
                                        context,
                                        context.getString(R.string.media_player_buttons_limit, maxVisible),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                            }
                        } else {
                            setHidden(hidden + key)
                        }
                    },
                    dragModifier = Modifier.draggableHandle(),
                )
            }
        }
    }
}

internal data class AutoBrowseStringItem(
    val key: String,
    val title: String,
    val iconRes: Int? = null,
    val thumbnailUrl: String? = null,
)

@Composable
internal fun AutoBrowseStringReorderList(
    orderKey: Preferences.Key<String>,
    hiddenKey: Preferences.Key<Set<String>>,
    items: List<AutoBrowseStringItem>,
    modifier: Modifier = Modifier,
) {
    val (orderStr, setOrderStr) = rememberPreference(orderKey, defaultValue = "")
    val (hidden, setHidden) = rememberPreference(hiddenKey, defaultValue = emptySet())
    val byKey = remember(items) { items.associateBy { it.key } }
    val available = remember(items) { items.map { it.key } }
    val persistedOrder =
        remember(orderStr, available) {
            deserializeAutoBrowseStringOrder(orderStr, available)
        }
    val entries = remember { mutableStateListOf<String>() }
    LaunchedEffect(persistedOrder) {
        if (entries != persistedOrder) {
            entries.clear()
            entries.addAll(persistedOrder)
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState =
        rememberReorderableLazyListState(lazyListState) { from, to ->
            val fromIndex = from.index - 1
            val toIndex = to.index - 1
            if (fromIndex in entries.indices && toIndex in entries.indices) {
                entries.add(toIndex, entries.removeAt(fromIndex))
                setOrderStr(entries.joinToString(","))
            }
        }

    LazyColumn(
        state = lazyListState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "__hint__") {
            ReorderHint()
        }
        items(entries, key = { it }) { key ->
            val entry = byKey[key] ?: return@items
            ReorderableItem(reorderableState, key = key) {
                ReorderRow(
                    key = key,
                    title = entry.title,
                    iconRes = entry.iconRes,
                    thumbnailUrl = entry.thumbnailUrl,
                    hidden = key in hidden,
                    configurable = false,
                    onConfigure = {},
                    onVisibilityChange = { visible ->
                        setHidden(if (visible) hidden - key else hidden + key)
                    },
                    dragModifier = Modifier.draggableHandle(),
                )
            }
        }
    }
}

@Composable
internal fun ReorderHint(
    @androidx.annotation.StringRes textRes: Int = R.string.android_auto_reorder_hint,
) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/**
 * Display name for a folder. Home and Library are fixed and resolve from resources; only a folder
 * the user created shows a stored, renameable title.
 */
@Composable
internal fun autoFolderTitle(folder: AutoCustomFolder): String =
    when {
        folder.isHome -> stringResource(R.string.home)
        folder.id == AutoCustomFolder.LIBRARY_FOLDER_ID -> stringResource(R.string.filter_library)
        else -> folder.title.ifBlank { stringResource(R.string.custom) }
    }

@Composable
internal fun ReorderRow(
    key: String,
    title: String,
    iconRes: Int?,
    thumbnailUrl: String?,
    hidden: Boolean,
    configurable: Boolean,
    onConfigure: () -> Unit,
    onVisibilityChange: (Boolean) -> Unit,
    dragModifier: Modifier,
    /** Folder contents are removed outright rather than hidden, so they opt out of the switch. */
    showVisibilityToggle: Boolean = true,
    /**
     * False for rows in a list with a fixed order. The handle is the affordance that promises the
     * row can be dragged, so a row that cannot must not show one.
     */
    showDragHandle: Boolean = true,
    /** Makes the whole row open what [onConfigure] opens, instead of only the chevron. */
    onRowClick: (() -> Unit)? = null,
    /**
     * "Move to…" action offered in the row's long-press menu. When set (or when [tile] provides a
     * Settings entry), a long-press opens a dropdown instead of a dedicated trailing button.
     */
    onMoveTo: (() -> Unit)? = null,
    /** Null hides the tile/row control for rows where the display style is not configurable. */
    tile: Boolean? = null,
    artworkKey: String = key,
    onTileChange: (Boolean) -> Unit = {},
    trailing: @Composable (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDisplaySettings by remember { mutableStateOf(false) }
    var showRowMenu by remember { mutableStateOf(false) }
    var styleMenuExpanded by remember { mutableStateOf(false) }
    // A long-press has something to offer when the row can be moved or has display settings.
    val hasRowMenu = onMoveTo != null || tile != null
    var previewTile by remember(key) { mutableStateOf(tile == true) }
    var artwork by remember(artworkKey) { mutableStateOf<Uri?>(null) }
    var artworkLoading by remember(artworkKey) { mutableStateOf(false) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            artworkLoading = true
            scope.launch {
                val imported = withContext(Dispatchers.IO) { AutoArtworkRepository.importArtwork(context, artworkKey, uri) }
                if (imported != null) {
                    artwork = imported
                } else {
                    AppToast.show(
                        context,
                        context.getString(R.string.android_auto_artwork_decode_failed),
                        Toast.LENGTH_LONG,
                    )
                }
                artworkLoading = false
            }
        }
    }
    LaunchedEffect(artworkKey) {
        artwork = withContext(Dispatchers.IO) { AutoArtworkRepository.artworkUri(context, artworkKey) }
    }
    LaunchedEffect(tile) {
        previewTile = tile == true
    }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .then(if (onRowClick != null) Modifier else Modifier),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    // Keep every row the same height whether or not it carries a leading Switch: a
                    // switch-bearing row is ~64dp tall (the Switch's 48dp interactive size plus the
                    // 8dp vertical padding on each side), so rows without one (e.g. Home, or the
                    // top-level Home/Library folders in both the Android Auto and Appearance
                    // "Customize content" editors) are pinned to the same minimum instead of
                    // collapsing shorter than their switch-bearing siblings.
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 12.dp)
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // The enable/disable switch leads the row at the far left; the drag handle trails it at
            // the far right (the two swapped places).
            if (showVisibilityToggle) {
                Switch(
                    checked = !hidden,
                    onCheckedChange = onVisibilityChange,
                )
            }
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (hidden) 0.5f else 1f),
                    modifier = Modifier.size(24.dp),
                )
            } else {
                AsyncImage(
                    model = artwork ?: thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }
            // The name takes the row's flexible width so the trailing controls stay pinned right.
            // A short tap on a row that has sub-items opens them (what the old trailing chevron did);
            // otherwise it invokes the row's navigation, if any. A long-press opens the row menu
            // ("Move to…", "Settings") where one is offered.
            val openSubItems: (() -> Unit)? = onRowClick ?: onConfigure.takeIf { configurable }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (openSubItems != null || hasRowMenu) {
                            Modifier.combinedClickable(
                                onClick = { openSubItems?.invoke() },
                                onLongClick = if (hasRowMenu) {
                                    { showRowMenu = true }
                                } else {
                                    null
                                },
                            )
                        } else {
                            Modifier
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    // Rows that drill into sub-items carry a trailing ">" in their name (e.g.
                    // "Mixed for you >"); a short tap on the row opens those sub-items, so no separate
                    // chevron button is needed. The space before ">" is a non-breaking space (U+00A0)
                    // so that, when a long name wraps, the ">" stays attached to the last word instead
                    // of dropping onto a line of its own.
                    text = if (configurable) "$title\u00A0>" else title,
                    style = MaterialTheme.typography.bodyLarge,
                    // Long names such as "Featured playlists for you" wrap onto further lines and the
                    // row grows to fit.
                    color =
                        if (hidden) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            trailing?.invoke()
            if (showDragHandle) {
                Icon(
                    painter = painterResource(R.drawable.drag_handle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = dragModifier.size(24.dp),
                )
            }
        }

        // Long-press menu, styled like the app's other row dropdowns, exposing the same actions the
        // row already offers: moving the entry, and its display settings.
        DropdownMenu(
            expanded = showRowMenu,
            onDismissRequest = { showRowMenu = false },
        ) {
            if (onMoveTo != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.android_auto_move_to)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.arrow_forward), contentDescription = null)
                    },
                    onClick = {
                        showRowMenu = false
                        onMoveTo()
                    },
                )
            }
            if (tile != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.settings)) },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.settings), contentDescription = null)
                    },
                    onClick = {
                        showRowMenu = false
                        showDisplaySettings = true
                    },
                )
            }
        }

    }
    if (showDisplaySettings && tile != null) {
        Dialog(
            onDismissRequest = { if (!artworkLoading) showDisplaySettings = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(title) },
                            navigationIcon = {
                                IconButton(
                                    onClick = { if (!artworkLoading) showDisplaySettings = false },
                                    onLongClick = { if (!artworkLoading) showDisplaySettings = false },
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
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(innerPadding)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.android_auto_display_style), style = MaterialTheme.typography.titleMedium)
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(modifier = Modifier.widthIn(min = 280.dp, max = 380.dp)) {
                            OutlinedButton(
                                onClick = { styleMenuExpanded = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(if (previewTile) R.string.android_auto_style_tile else R.string.android_auto_style_list))
                            }
                            DropdownMenu(
                                expanded = styleMenuExpanded,
                                onDismissRequest = { styleMenuExpanded = false },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                listOf(false, true).forEach { asTile ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(if (asTile) R.string.android_auto_style_tile else R.string.android_auto_style_list),
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                        },
                                        modifier = Modifier.heightIn(min = 56.dp),
                                        onClick = {
                                            previewTile = asTile
                                            onTileChange(asTile)
                                            styleMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(stringResource(R.string.android_auto_selected_artwork), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        enabled = !artworkLoading,
                        onClick = { imagePicker.launch(arrayOf("image/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.android_auto_choose_artwork))
                    }
                    Text(
                        text = stringResource(R.string.android_auto_artwork_format_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (artwork != null) {
                        TextButton(
                            enabled = !artworkLoading,
                            onClick = {
                                AutoArtworkRepository.resetArtwork(context, artworkKey)
                                artwork = null
                            },
                        ) {
                            Text(stringResource(R.string.reset))
                        }
                    }
                    Surface(
                        color = Color(0xFF17191C),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
                    ) {
                        if (previewTile) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier.widthIn(max = 240.dp).fillMaxWidth().aspectRatio(1f),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (artwork != null || thumbnailUrl != null) {
                                        AsyncImage(
                                            model = artwork ?: thumbnailUrl,
                                            contentDescription = stringResource(R.string.android_auto_artwork_preview),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                                        )
                                    } else if (iconRes != null) {
                                        Icon(
                                            painter = painterResource(iconRes),
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(96.dp),
                                        )
                                    }
                                }
                                Text(
                                    title,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                    if (artwork != null || thumbnailUrl != null) {
                                        AsyncImage(
                                            model = artwork ?: thumbnailUrl,
                                            contentDescription = stringResource(R.string.android_auto_artwork_preview),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                                        )
                                    } else if (iconRes != null) {
                                        Icon(
                                            painter = painterResource(iconRes),
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(56.dp),
                                        )
                                    }
                                }
                                Text(
                                    title,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                        Text(stringResource(R.string.android_auto_preview_note), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

internal fun autoTopLevelTitleRes(entry: AutoTopLevelEntry): Int =
    when (entry) {
        AutoTopLevelEntry.HOME -> R.string.home
        AutoTopLevelEntry.QUICK_PICKS -> R.string.quick_picks
        AutoTopLevelEntry.RECENT -> R.string.recently_played
        AutoTopLevelEntry.LIKED -> R.string.liked_songs
        AutoTopLevelEntry.LIKED_MORE -> R.string.liked_more_songs
        AutoTopLevelEntry.DOWNLOADED -> R.string.downloaded_songs
        AutoTopLevelEntry.CACHED -> R.string.cached_playlist
        AutoTopLevelEntry.LOCAL -> R.string.local_files
        AutoTopLevelEntry.TOP -> R.string.my_top
        AutoTopLevelEntry.SONG -> R.string.songs
        AutoTopLevelEntry.ARTIST -> R.string.artists
        AutoTopLevelEntry.ALBUM -> R.string.albums
        // Not "Your playlists": that label belongs to the Home shelf of account playlists, and two
        // entries sharing a name in the item picker are impossible to tell apart.
        AutoTopLevelEntry.PLAYLIST -> R.string.playlists
    }

internal fun autoTopLevelIconRes(entry: AutoTopLevelEntry): Int =
    when (entry) {
        AutoTopLevelEntry.HOME -> R.drawable.home_filled
        AutoTopLevelEntry.QUICK_PICKS -> R.drawable.playlist_play
        AutoTopLevelEntry.RECENT -> R.drawable.history
        AutoTopLevelEntry.LIKED -> R.drawable.favorite
        AutoTopLevelEntry.LIKED_MORE -> R.drawable.favorite_add
        AutoTopLevelEntry.DOWNLOADED -> R.drawable.download
        AutoTopLevelEntry.CACHED -> R.drawable.cached
        AutoTopLevelEntry.LOCAL -> R.drawable.storage
        AutoTopLevelEntry.TOP -> R.drawable.trending_up
        AutoTopLevelEntry.SONG -> R.drawable.music_note
        AutoTopLevelEntry.ARTIST -> R.drawable.artist
        AutoTopLevelEntry.ALBUM -> R.drawable.album
        AutoTopLevelEntry.PLAYLIST -> R.drawable.queue_music
    }
