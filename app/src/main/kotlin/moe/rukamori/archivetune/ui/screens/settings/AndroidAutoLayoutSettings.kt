/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import moe.rukamori.archivetune.constants.AutoTopLevelEntry
import moe.rukamori.archivetune.constants.deserializeAutoBrowseOrder
import moe.rukamori.archivetune.constants.deserializeAutoBrowseStringOrder
import moe.rukamori.archivetune.playback.AutoArtworkRepository
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.AutoFoldersViewModel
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
) where T : Enum<T>, T : AutoBrowseEntry {
    val (orderStr, setOrderStr) = rememberPreference(orderKey, defaultValue = "")
    val (hidden, setHidden) = rememberPreference(hiddenKey, defaultValue = emptySet())
    val byName = remember(defaults) { defaults.associateBy { it.entryName } }
    val persistedOrder =
        remember(orderStr, defaults) {
            deserializeAutoBrowseOrder(orderStr, defaults).map { it.entryName }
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
                        setHidden(if (visible) hidden - key else hidden + key)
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
    /** Null hides the tile/row control for rows where the display style is not configurable. */
    tile: Boolean? = null,
    artworkKey: String = key,
    onTileChange: (Boolean) -> Unit = {},
    trailing: @Composable (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDisplaySettings by remember { mutableStateOf(false) }
    var styleMenuExpanded by remember { mutableStateOf(false) }
    var previewTile by remember(key) { mutableStateOf(tile == true) }
    var artwork by remember(artworkKey) { mutableStateOf<Uri?>(null) }
    var artworkLoading by remember(artworkKey) { mutableStateOf(false) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            artworkLoading = true
            scope.launch {
                artwork = withContext(Dispatchers.IO) { AutoArtworkRepository.importArtwork(context, artworkKey, uri) }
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
                .then(if (onRowClick != null) Modifier.clickable(onClick = onRowClick) else Modifier),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    // Room on the right for the tile control pinned to the corner, so the name is
                    // never squeezed into the sliver of width that caused character-by-character
                    // wrapping.
                    .padding(start = 12.dp, end = if (tile != null) 48.dp else 12.dp)
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showDragHandle) {
                Icon(
                    painter = painterResource(R.drawable.drag_handle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = dragModifier.size(24.dp),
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
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                // Long names such as "Featured playlists for you" wrap onto further lines and the
                // row grows to fit. The reserved space on the right is what keeps the wrap at word
                // boundaries — without it the text is squeezed to a sliver and breaks per character.
                color =
                    if (hidden) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                modifier = Modifier.weight(1f),
            )
            if (configurable) {
                // A chevron, not a list glyph: the tile/menu toggle already uses list and grid
                // icons, and reusing one of them here made "open this folder" look like a third
                // display-style option.
                IconButton(onClick = onConfigure, onLongClick = onConfigure) {
                    Icon(
                        painter = painterResource(R.drawable.navigate_next),
                        contentDescription = stringResource(R.string.android_auto_configure_folder),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            trailing?.invoke()
            if (showVisibilityToggle) {
                Switch(
                    checked = !hidden,
                    onCheckedChange = onVisibilityChange,
                )
            }
        }

        if (tile != null) {
            IconButton(
                onClick = { showDisplaySettings = true },
                onLongClick = { showDisplaySettings = true },
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
                Icon(
                    painter = painterResource(R.drawable.settings),
                    contentDescription =
                        stringResource(
                            R.string.android_auto_display_settings,
                        ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
        AutoTopLevelEntry.DOWNLOADED -> R.drawable.download
        AutoTopLevelEntry.CACHED -> R.drawable.cached
        AutoTopLevelEntry.LOCAL -> R.drawable.storage
        AutoTopLevelEntry.TOP -> R.drawable.trending_up
        AutoTopLevelEntry.SONG -> R.drawable.music_note
        AutoTopLevelEntry.ARTIST -> R.drawable.artist
        AutoTopLevelEntry.ALBUM -> R.drawable.album
        AutoTopLevelEntry.PLAYLIST -> R.drawable.queue_music
    }
