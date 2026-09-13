/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoCustomFolder
import moe.rukamori.archivetune.constants.AutoFolderChild
import moe.rukamori.archivetune.constants.AutoItemKeys
import moe.rukamori.archivetune.constants.AutoTopLevelEntry
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.home.homeSectionTitleRes
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.viewmodels.AutoFoldersViewModel
import moe.rukamori.archivetune.viewmodels.AutoPlaceableGroup
import moe.rukamori.archivetune.viewmodels.AutoPlaceableItem
import moe.rukamori.archivetune.viewmodels.HomeLayoutViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Edits one custom Android Auto folder, or one of its sub-folders when [subFolderId] is set.
 *
 * Renaming and deleting live here rather than on the folder row so the row itself stays a plain
 * drag-and-switch control, consistent with every other Android Auto layout list.
 */
@Composable
fun AutoCustomFolderEditor(
    navController: NavController,
    folderId: String,
    subFolderId: String? = null,
    viewModel: AutoFoldersViewModel = hiltViewModel(),
    // Instantiated for its side effect: it hydrates the Home shelf catalog from YouTube Music so the
    // item picker can offer remote shelves such as "From Community" even if this screen was opened
    // without visiting the Android Auto layout list first.
    homeLayoutViewModel: HomeLayoutViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val homeLayoutState by homeLayoutViewModel.state.collectAsStateWithLifecycle()
    val folder = state.folders.firstOrNull { it.id == folderId }
    val subFolder =
        subFolderId?.let { id ->
            folder?.children?.filterIsInstance<AutoFolderChild.SubFolder>()?.firstOrNull { it.id == id }
        }

    var showRename by remember { mutableStateOf(false) }
    var showAddSubFolder by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }

    /** Id of the child awaiting a move destination, or null when the picker is closed. */
    var moveTarget by remember { mutableStateOf<String?>(null) }

    val title =
        when {
            subFolder != null -> subFolder.title.ifBlank { stringResource(R.string.custom) }
            folder != null -> autoFolderTitle(folder)
            else -> stringResource(R.string.android_auto_custom_folders)
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showPicker = true },
                        onLongClick = { showPicker = true },
                    ) {
                        Icon(painterResource(R.drawable.add), contentDescription = null)
                    }
                    // Home and Library are fixed parts of the tree and keep their names. Their
                    // sub-folders, and folders the user created, can be renamed.
                    if (folder?.isProtected != true || subFolderId != null) {
                        IconButton(
                            onClick = { showRename = true },
                            onLongClick = { showRename = true },
                        ) {
                            Icon(
                                painterResource(R.drawable.edit),
                                contentDescription = stringResource(R.string.android_auto_rename_folder),
                            )
                        }
                    }
                    IconButton(
                        onClick = { showReset = true },
                        onLongClick = { showReset = true },
                    ) {
                        Icon(
                            painterResource(R.drawable.restore),
                            contentDescription = stringResource(R.string.android_auto_reset_folder),
                        )
                    }
                    // Home and Library are fixed parts of the tree; only their sub-folders and
                    // user-created folders can be deleted.
                    if (folder?.isProtected != true || subFolderId != null) {
                        IconButton(
                            onClick = { showDelete = true },
                            onLongClick = { showDelete = true },
                        ) {
                            Icon(painterResource(R.drawable.delete), contentDescription = null)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (folder == null) return@Scaffold

        val children: List<AutoFolderChild> = subFolder?.items ?: folder.children
        val childIds = children.map { it.id }
        val entries = remember { mutableStateListOf<String>() }
        LaunchedEffect(childIds) {
            if (entries != childIds) {
                entries.clear()
                entries.addAll(childIds)
            }
        }

        val childById = remember(children) { children.associateBy { it.id } }
        val byKey = remember(state.available) { state.available.associateBy { it.key } }
        val playlistsEntryKey = remember { AutoItemKeys.topLevel(AutoTopLevelEntry.PLAYLIST) }
        val lazyListState = rememberLazyListState()
        val reorderableState =
            rememberReorderableLazyListState(lazyListState) { from, to ->
                val fromIndex = from.index - 1
                val toIndex = to.index - 1
                if (fromIndex in entries.indices && toIndex in entries.indices) {
                    entries.add(toIndex, entries.removeAt(fromIndex))
                    viewModel.reorderChildren(folderId, subFolderId, entries.toList())
                }
            }

        LazyColumn(
            state = lazyListState,
            modifier =
                Modifier
                    .padding(top = innerPadding.calculateTopPadding())
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "__hint__") {
                ReorderHint(R.string.android_auto_folder_editor_hint)
            }
            items(entries, key = { it }) { childId ->
                val child = childById[childId] ?: return@items
                val nested = child as? AutoFolderChild.SubFolder
                val itemKey = (child as? AutoFolderChild.Item)?.key
                val placeable = itemKey?.let(byKey::get)

                ReorderableItem(reorderableState, key = childId) {
                    ReorderRow(
                        key = childId,
                        title =
                            nested?.title?.ifBlank { stringResource(R.string.custom) }
                                ?: placeable?.title
                                // Last resort for a key the picker no longer offers — a library
                                // entry withdrawn because its name collided, or a shelf that is
                                // absent from the current feed. Derive a label rather than printing
                                // the raw key at the user.
                                ?: itemKey?.let { key ->
                                    homeSectionTitleRes(key)?.let { stringResource(it) }
                                        ?: AutoItemKeys.topLevelEntry(key)?.let {
                                            stringResource(autoTopLevelTitleRes(it))
                                        }
                                        ?: HomeSectionKeys.remoteTitle(key)
                                }.orEmpty(),
                        iconRes = nested?.let { R.drawable.snippet_folder } ?: placeable?.iconRes ?: R.drawable.music_note,
                        thumbnailUrl = placeable?.thumbnailUrl,
                        hidden = child.hidden,
                        // The Playlists entry keeps its own sub-editor for choosing which playlists
                        // the car lists; everything else is configured by what you put in the folder.
                        configurable = nested != null || itemKey == playlistsEntryKey,
                        onConfigure = {
                            when {
                                nested != null ->
                                    navController.navigate("settings/android_auto/folders/$folderId/${nested.id}")

                                itemKey == playlistsEntryKey ->
                                    navController.navigate("settings/android_auto/layout/playlist")
                            }
                        },
                        onVisibilityChange = { visible ->
                            viewModel.setChildHidden(folderId, subFolderId, childId, !visible)
                        },
                        tile = child.tile,
                        onTileChange = { asTile ->
                            viewModel.setChildTile(folderId, subFolderId, childId, asTile)
                        },
                        // No remove button: the switch already takes an entry out of the car, and
                        // two controls that both make something disappear is one too many.
                        trailing = {
                            IconButton(
                                onClick = { moveTarget = childId },
                                onLongClick = { moveTarget = childId },
                            ) {
                                Icon(
                                    painterResource(R.drawable.arrow_forward),
                                    contentDescription = stringResource(R.string.android_auto_move_to),
                                )
                            }
                        },
                        dragModifier = Modifier.draggableHandle(),
                    )
                }
            }
            if (subFolder == null) {
                item(key = "__add_subfolder__") {
                    TextButton(onClick = { showAddSubFolder = true }) {
                        Text(stringResource(R.string.android_auto_add_subfolder))
                    }
                }
            }
        }
    }

    moveTarget?.let { childId ->
        val isSubFolder =
            subFolder == null &&
                folder?.children?.any { it is AutoFolderChild.SubFolder && it.id == childId } == true
        AutoFolderPickerDialog(
            folders = state.folders,
            // A sub-folder cannot be nested inside another sub-folder.
            allowSubFolders = !isSubFolder,
            currentFolderId = folderId,
            currentSubFolderId = subFolderId,
            onDismiss = { moveTarget = null },
            onPick = { targetFolderId, targetSubFolderId ->
                viewModel.moveChild(folderId, subFolderId, childId, targetFolderId, targetSubFolderId)
                moveTarget = null
            },
        )
    }

    if (showPicker && folder != null) {
        AutoItemPickerDialog(
            available = state.available,
            loading = homeLayoutState.isLoading,
            onDismiss = { showPicker = false },
            onPick = { key ->
                viewModel.addItem(folderId, subFolderId, key)
                showPicker = false
            },
        )
    }

    if (showRename && folder != null) {
        TextPromptDialog(
            titleRes = R.string.android_auto_rename_folder,
            initialValue = subFolder?.title ?: folder.title,
            onDismiss = { showRename = false },
            onConfirm = { value ->
                if (subFolderId == null) {
                    viewModel.renameFolder(folderId, value)
                } else {
                    viewModel.renameSubFolder(folderId, subFolderId, value)
                }
                showRename = false
            },
        )
    }

    if (showAddSubFolder && folder != null) {
        TextPromptDialog(
            titleRes = R.string.android_auto_add_subfolder,
            initialValue = "",
            onDismiss = { showAddSubFolder = false },
            onConfirm = { value ->
                viewModel.addSubFolder(folderId, value)
                showAddSubFolder = false
            },
        )
    }

    if (showReset && folder != null) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text(stringResource(R.string.android_auto_reset_folder)) },
            text = { Text(stringResource(R.string.android_auto_reset_folder_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.resetFolder(folderId, subFolderId)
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

    if (showDelete && folder != null) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.android_auto_delete_folder)) },
            text = { Text(title) },
            confirmButton = {
                TextButton(onClick = {
                    if (subFolderId == null) {
                        viewModel.deleteFolder(folderId)
                    } else {
                        viewModel.removeChild(folderId, null, subFolderId)
                    }
                    showDelete = false
                    navController.navigateUp()
                }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

/** Destination picker for moving a child between folders, including in and out of Home. */
@Composable
private fun AutoFolderPickerDialog(
    folders: List<AutoCustomFolder>,
    allowSubFolders: Boolean,
    currentFolderId: String,
    currentSubFolderId: String?,
    onDismiss: () -> Unit,
    onPick: (String, String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.android_auto_move_to)) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                folders.forEach { target ->
                    val isCurrentRoot = target.id == currentFolderId && currentSubFolderId == null
                    item(key = "folder_${target.id}") {
                        FolderPickerRow(
                            title = target.title.ifBlank { stringResource(R.string.filter_library) },
                            iconRes = if (target.isHome) R.drawable.home_filled else R.drawable.snippet_folder,
                            enabled = !isCurrentRoot,
                            indent = 0.dp,
                            onClick = { onPick(target.id, null) },
                        )
                    }
                    if (!allowSubFolders) return@forEach
                    target.children.filterIsInstance<AutoFolderChild.SubFolder>().forEach { sub ->
                        item(key = "sub_${target.id}_${sub.id}") {
                            FolderPickerRow(
                                title = sub.title.ifBlank { stringResource(R.string.custom) },
                                iconRes = R.drawable.snippet_folder,
                                enabled = !(target.id == currentFolderId && sub.id == currentSubFolderId),
                                indent = 20.dp,
                                onClick = { onPick(target.id, sub.id) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun FolderPickerRow(
    title: String,
    iconRes: Int,
    enabled: Boolean,
    indent: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(start = indent, top = 10.dp, bottom = 10.dp),
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color =
                if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
internal fun AutoItemPickerDialog(
    available: List<AutoPlaceableItem>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.android_auto_add_item)) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                if (loading) {
                    item(key = "__loading__") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.android_auto_loading_shelves),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
                AutoPlaceableGroup.entries.forEach { group ->
                    val items = available.filter { it.group == group }
                    if (items.isEmpty()) return@forEach
                    item(key = "header_${group.name}") {
                        Text(
                            text = stringResource(group.titleRes()),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(items, key = { it.key }) { item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(item.key) }
                                    .padding(vertical = 10.dp),
                        ) {
                            item.iconRes?.let {
                                Icon(
                                    painterResource(it),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
        },
    )
}

@Composable
internal fun TextPromptDialog(
    titleRes: Int,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank(),
                onClick = { onConfirm(value) },
            ) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

private fun AutoPlaceableGroup.titleRes(): Int =
    when (this) {
        AutoPlaceableGroup.LIBRARY -> R.string.filter_library
        AutoPlaceableGroup.HOME_SHELF -> R.string.android_auto_home_sections
        AutoPlaceableGroup.PLAYLIST -> R.string.playlists
    }
