/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoCustomFolder
import moe.rukamori.archivetune.constants.AutoCustomFoldersKey
import moe.rukamori.archivetune.constants.AutoFolderChild
import moe.rukamori.archivetune.constants.AutoItemKeys
import moe.rukamori.archivetune.constants.AutoTopLevelEntry
import moe.rukamori.archivetune.constants.autoHomeRootKeys
import moe.rukamori.archivetune.constants.autoSimilarSections
import moe.rukamori.archivetune.constants.autoHomeSections
import moe.rukamori.archivetune.constants.HomeSectionCatalogKey
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.PlaylistSortType
import moe.rukamori.archivetune.constants.isLikedMoreSongsOffered
import moe.rukamori.archivetune.constants.defaultAutoCustomFolders
import moe.rukamori.archivetune.constants.deserializeAutoCustomFolders
import moe.rukamori.archivetune.constants.deserializeHomeSectionCatalog
import moe.rukamori.archivetune.constants.newAutoFolderId
import moe.rukamori.archivetune.constants.serializeAutoCustomFolders
import moe.rukamori.archivetune.constants.withHomeFolder
import moe.rukamori.archivetune.constants.withAvailableHomeSections
import moe.rukamori.archivetune.constants.withCurrentHomeSections
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.home.homeSectionIconRes
import moe.rukamori.archivetune.home.HomeContentSnapshotKey
import moe.rukamori.archivetune.home.HomeSnapshotSection
import moe.rukamori.archivetune.home.deserializeHomeContentSnapshot
import moe.rukamori.archivetune.home.homeSectionTitleRes
import moe.rukamori.archivetune.ui.screens.settings.autoTopLevelIconRes
import moe.rukamori.archivetune.ui.screens.settings.autoTopLevelTitleRes
import moe.rukamori.archivetune.utils.dataStore
import javax.inject.Inject

/** Something that can be placed inside a custom Android Auto folder. */
@Immutable
data class AutoPlaceableItem(
    val key: String,
    val title: String,
    val iconRes: Int?,
    val thumbnailUrl: String? = null,
    val group: AutoPlaceableGroup,
    val children: List<AutoPlaceableItem> = emptyList(),
)

enum class AutoPlaceableGroup {
    LIBRARY,
    HOME_SHELF,
    PLAYLIST,
}

@Immutable
data class AutoFoldersState(
    val folders: List<AutoCustomFolder>,
    val available: List<AutoPlaceableItem>,
)

@HiltViewModel
class AutoFoldersViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) : ViewModel() {
        /** "Liked more songs" is listed under the same rule as everywhere else in the app. */
        private val likedMoreSongsOffered =
            combine(
                context.dataStore.data.map { it[LikedMoreSongsKey] ?: false },
                database.likedMoreSongsCount(),
            ) { enabled, count -> isLikedMoreSongsOffered(enabled, count) }
                .distinctUntilChanged()

        private val likedMoreSongsKey = AutoItemKeys.topLevel(AutoTopLevelEntry.LIKED_MORE)

        private val storedFolders =
            context.dataStore.data.map { preferences ->
                val catalog = deserializeHomeSectionCatalog(preferences[HomeSectionCatalogKey])
                val snapshot = deserializeHomeContentSnapshot(preferences[HomeContentSnapshotKey])
                // Once Home has recorded its shelves, that record decides what the car lists, also
                // when it is empty. The catalog only stands in before the first record.
                val reported = !preferences[HomeContentSnapshotKey].isNullOrBlank()
                val keys =
                    snapshot.autoHomeSections().map { it.key }.toList().let { snapshotKeys ->
                        if (reported) snapshotKeys else snapshotKeys.ifEmpty { catalog.map { it.key } }
                    }
                val rootKeys =
                    snapshot.map { it.key }.let { snapshotKeys ->
                        if (reported) snapshotKeys else snapshotKeys.ifEmpty { catalog.map { it.key } }
                    }
                deserializeAutoCustomFolders(preferences[AutoCustomFoldersKey])
                    .withHomeFolder(
                        homeTitle = context.getString(R.string.home),
                        libraryTitle = context.getString(R.string.filter_library),
                    ).withCurrentHomeSections(
                        keys = keys,
                        rootKeys = autoHomeRootKeys(rootKeys),
                        reported = reported || keys.isNotEmpty(),
                    )
            }

        private val availableItems =
            combine(
                context.dataStore.data,
                database.playlists(PlaylistSortType.CUSTOM, descending = false),
                likedMoreSongsOffered,
            ) { preferences, playlists, likedMoreOffered ->
                val catalog = deserializeHomeSectionCatalog(preferences[HomeSectionCatalogKey])
                val snapshot = deserializeHomeContentSnapshot(preferences[HomeContentSnapshotKey])
                fun sectionItem(section: HomeSnapshotSection): AutoPlaceableItem = AutoPlaceableItem(
                    key = section.key,
                    title = section.title?.takeIf(String::isNotBlank)
                        ?: homeSectionTitleRes(section.key)?.let(context::getString)
                        ?: HomeSectionKeys.remoteTitle(section.key),
                    iconRes = R.drawable.snippet_folder,
                    group = AutoPlaceableGroup.HOME_SHELF,
                    // The Settings editor lists only the structural children — sub-folders and
                    // playlists/albums — so a shelf drills down to its containers rather than to its
                    // individual songs. The car browse tree (MediaLibrarySessionCallback) still
                    // surfaces the songs themselves; this filter is Settings-only.
                    children = section.children.map { sectionItem(it) } +
                        section.items.filterNot { it.type.isSong }.map { item ->
                            AutoPlaceableItem(
                                key = "${item.type}:${item.id}",
                                title = item.title,
                                iconRes = R.drawable.snippet_folder,
                                thumbnailUrl = item.thumbnailUrl,
                                group = AutoPlaceableGroup.HOME_SHELF,
                            )
                        },
                )
                buildList {
                    // Exactly the shelves Home recorded, in its order. Padding this with every
                    // built-in offered shelves the phone does not draw, which then appeared in the
                    // car — an empty "Your YouTube playlists" being the usual one. "Top mixes for
                    // you" is part of Home's record while there are mixes, so it is offered then and
                    // only then. Before the first record the catalog stands in; a recorded empty
                    // Home offers no shelves.
                    val catalogByKey = catalog.associateBy { it.key }
                    val reported = !preferences[HomeContentSnapshotKey].isNullOrBlank()
                    val shelfKeys = autoHomeRootKeys(
                        if (reported) {
                            snapshot.map { it.key }
                        } else {
                            catalog.map { it.key }.ifEmpty { HomeSectionKeys.BUILT_IN }
                        },
                    )

                    shelfKeys.forEach { key ->
                        val titleRes = homeSectionTitleRes(key)
                        add(
                            AutoPlaceableItem(
                                key = key,
                                title =
                                    snapshot.firstOrNull { it.key == key }?.title?.takeIf(String::isNotBlank)
                                        ?: titleRes?.let(context::getString)
                                        ?: catalogByKey[key]?.title?.takeIf(String::isNotBlank)
                                        ?: HomeSectionKeys.remoteTitle(key),
                                iconRes = homeSectionIconRes(key),
                                group = AutoPlaceableGroup.HOME_SHELF,
                                children = if (key == HomeSectionKeys.SIMILAR_RECOMMENDATIONS && snapshot.autoSimilarSections().isNotEmpty()) {
                                    snapshot.autoSimilarSections().map(::sectionItem) +
                                        snapshot.firstOrNull { it.key == key }?.copy(children = emptyList())
                                            ?.let(::sectionItem)?.children.orEmpty()
                                } else {
                                    snapshot.firstOrNull { it.key == key }?.let(::sectionItem)?.children.orEmpty()
                                },
                            ),
                        )
                    }

                    // Everything the fixed browse root used to offer, minus Home, which stays
                    // hardcoded at the root and would only recurse if nested, and minus Quick picks,
                    // which is the same content as the Home shelf of that name.
                    AutoTopLevelEntry.entries
                        .filterNot { it == AutoTopLevelEntry.HOME || it == AutoTopLevelEntry.QUICK_PICKS }
                        .filterNot { it == AutoTopLevelEntry.LIKED_MORE && !likedMoreOffered }
                        .forEach { entry ->
                            add(
                                AutoPlaceableItem(
                                    key = AutoItemKeys.topLevel(entry),
                                    title = context.getString(autoTopLevelTitleRes(entry)),
                                    iconRes = autoTopLevelIconRes(entry),
                                    group = AutoPlaceableGroup.LIBRARY,
                                ),
                            )
                        }

                    playlists.forEach { playlist ->
                        add(
                            AutoPlaceableItem(
                                key = AutoItemKeys.playlist(playlist.id),
                                title = playlist.playlist.name,
                                iconRes = null,
                                thumbnailUrl = playlist.thumbnails.firstOrNull(),
                                group = AutoPlaceableGroup.PLAYLIST,
                            ),
                        )
                    }
                }.distinctBy { it.key }
            }

        val state: StateFlow<AutoFoldersState> =
            combine(storedFolders, availableItems, likedMoreSongsOffered) { folders, available, likedMoreOffered ->
                AutoFoldersState(
                    // Display only: edits are applied to the stored tree (see [update]), so the entry
                    // keeps its place and settings while it is not offered.
                    folders = if (likedMoreOffered) folders else folders.withoutKey(likedMoreSongsKey),
                    available = available,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = AutoFoldersState(emptyList(), emptyList()),
            )

        fun addFolder(title: String) =
            update { folders ->
                folders + AutoCustomFolder(id = newAutoFolderId(), title = title.trim(), children = emptyList())
            }

        /** Home and Library keep the names the app gives them; only user folders can be renamed. */
        fun renameFolder(
            folderId: String,
            title: String,
        ) = update { folders ->
            folders.map { if (it.id == folderId && !it.isProtected) it.copy(title = title.trim()) else it }
        }

        /** Home and Library are fixed parts of the tree, so they are never removable. */
        fun deleteFolder(folderId: String) =
            update { folders ->
                if (folders.any { it.id == folderId && it.isProtected }) {
                    folders
                } else {
                    folders.filterNot { it.id == folderId }
                }
            }

        /**
         * Restores one folder to how it ships.
         *
         * Home and Library have a defined default, so their whole contents come back. A folder the
         * user built has no such definition, so "default" means its entries with visibility and
         * display style cleared, keeping what they chose to put in it.
         */
        fun resetFolder(
            folderId: String,
            subFolderId: String?,
        ) = updateFolder(folderId) { folder ->
            val default =
                defaultAutoCustomFolders(
                    homeTitle = context.getString(R.string.home),
                    libraryTitle = context.getString(R.string.filter_library),
                ).firstOrNull { it.id == folderId }

            when {
                subFolderId != null ->
                    folder.withChildren(subFolderId) { children -> children.map { it.cleared() } }

                default != null -> default
                else -> folder.copy(children = folder.children.map { it.cleared() })
            }
        }

        private fun AutoFolderChild.cleared(): AutoFolderChild =
            when (this) {
                is AutoFolderChild.Item -> copy(hidden = false, tile = false)
                is AutoFolderChild.SubFolder ->
                    copy(
                        hidden = false,
                        tile = false,
                        items = items.map { it.copy(hidden = false, tile = false) },
                    )
            }

        fun setFolderHidden(
            folderId: String,
            hidden: Boolean,
        ) = update { folders ->
            folders.map { if (it.id == folderId) it.copy(hidden = hidden) else it }
        }

        fun setFolderTile(
            folderId: String,
            tile: Boolean,
        ) = update { folders ->
            folders.map { if (it.id == folderId) it.copy(tile = tile) else it }
        }

        fun reorderFolders(order: List<String>) =
            update { folders ->
                val byId = folders.associateBy { it.id }
                val known = order.toHashSet()
                (order.mapNotNull(byId::get) + folders.filterNot { it.id in known })
                    // Home stays first regardless of where it was dropped.
                    .sortedByDescending { it.isHome }
            }

        fun addSubFolder(
            folderId: String,
            title: String,
        ) = updateFolder(folderId) { folder ->
            folder.copy(
                children =
                    folder.children +
                        AutoFolderChild.SubFolder(id = newAutoFolderId(), title = title.trim(), items = emptyList()),
            )
        }

        fun renameSubFolder(
            folderId: String,
            subFolderId: String,
            title: String,
        ) = updateFolder(folderId) { folder ->
            folder.copy(
                children =
                    folder.children.map { child ->
                        if (child is AutoFolderChild.SubFolder && child.id == subFolderId) {
                            child.copy(title = title.trim())
                        } else {
                            child
                        }
                    },
            )
        }

        fun addItem(
            folderId: String,
            subFolderId: String?,
            key: String,
        ) = updateFolder(folderId) { folder ->
            folder.withChildren(subFolderId) { children ->
                if (children.any { it is AutoFolderChild.Item && it.key == key }) {
                    children
                } else {
                    children + AutoFolderChild.Item(id = newAutoFolderId(), key = key)
                }
            }
        }

        fun removeChild(
            folderId: String,
            subFolderId: String?,
            childId: String,
        ) = updateFolder(folderId) { folder ->
            folder.withChildren(subFolderId) { children -> children.filterNot { it.id == childId } }
        }

        fun setChildHidden(
            folderId: String,
            subFolderId: String?,
            childId: String,
            hidden: Boolean,
        ) = updateFolder(folderId) { folder ->
            folder.withChildren(subFolderId) { children ->
                children.map { child ->
                    if (child.id != childId) {
                        child
                    } else {
                        when (child) {
                            is AutoFolderChild.Item -> child.copy(hidden = hidden)
                            is AutoFolderChild.SubFolder -> child.copy(hidden = hidden)
                        }
                    }
                }
            }
        }

        fun setChildTile(
            folderId: String,
            subFolderId: String?,
            childId: String,
            tile: Boolean,
        ) = updateFolder(folderId) { folder ->
            folder.withChildren(subFolderId) { children ->
                children.map { child ->
                    if (child.id != childId) {
                        child
                    } else {
                        when (child) {
                            is AutoFolderChild.Item -> child.copy(tile = tile)
                            is AutoFolderChild.SubFolder -> child.copy(tile = tile)
                        }
                    }
                }
            }
        }

        fun reorderChildren(
            folderId: String,
            subFolderId: String?,
            order: List<String>,
        ) = updateFolder(folderId) { folder ->
            folder.withChildren(subFolderId) { children ->
                val byId = children.associateBy { it.id }
                val known = order.toHashSet()
                // A child the editor did not list (one not offered right now) stays right after the
                // sibling it followed, rather than being pushed to the end by an unrelated drag.
                val result = order.mapNotNull(byId::get).toMutableList()
                children.forEachIndexed { index, child ->
                    if (child.id in known) return@forEachIndexed
                    val previousId = children.getOrNull(index - 1)?.id
                    val anchor = result.indexOfFirst { it.id == previousId }
                    result.add(anchor + 1, child)
                }
                result
            }
        }

        private fun List<AutoCustomFolder>.withoutKey(key: String): List<AutoCustomFolder> =
            map { folder ->
                folder.copy(
                    children =
                        folder.children.mapNotNull { child ->
                            when (child) {
                                is AutoFolderChild.Item -> child.takeUnless { it.key == key }
                                is AutoFolderChild.SubFolder -> child.copy(items = child.items.filterNot { it.key == key })
                            }
                        },
                )
            }

        /**
         * Relocates a child between folders — including in and out of Home, which is what makes the
         * Home shelves ordinary members of the tree rather than a fixed list.
         *
         * A sub-folder cannot be moved into another sub-folder; the nesting cap is enforced here as
         * well as by the model, because the picker offers sub-folders as destinations.
         */
        fun moveChild(
            fromFolderId: String,
            fromSubFolderId: String?,
            childId: String,
            toFolderId: String,
            toSubFolderId: String?,
        ) = update { folders ->
            val source = folders.firstOrNull { it.id == fromFolderId } ?: return@update folders
            val moved = source.childrenAt(fromSubFolderId).firstOrNull { it.id == childId } ?: return@update folders
            if (moved is AutoFolderChild.SubFolder && toSubFolderId != null) return@update folders
            if (fromFolderId == toFolderId && fromSubFolderId == toSubFolderId) return@update folders

            folders.map { folder ->
                var next = folder
                if (next.id == fromFolderId) {
                    next = next.withChildren(fromSubFolderId) { children -> children.filterNot { it.id == childId } }
                }
                if (next.id == toFolderId) {
                    next = next.withChildren(toSubFolderId) { children -> children + moved }
                }
                next
            }
        }

        private fun AutoCustomFolder.childrenAt(subFolderId: String?): List<AutoFolderChild> =
            if (subFolderId == null) {
                children
            } else {
                children
                    .filterIsInstance<AutoFolderChild.SubFolder>()
                    .firstOrNull { it.id == subFolderId }
                    ?.items
                    .orEmpty()
            }

        /** Applies [transform] to the folder's own children, or to one sub-folder's items. */
        private fun AutoCustomFolder.withChildren(
            subFolderId: String?,
            transform: (List<AutoFolderChild>) -> List<AutoFolderChild>,
        ): AutoCustomFolder =
            if (subFolderId == null) {
                copy(children = transform(children))
            } else {
                copy(
                    children =
                        children.map { child ->
                            if (child is AutoFolderChild.SubFolder && child.id == subFolderId) {
                                child.copy(items = transform(child.items).filterIsInstance<AutoFolderChild.Item>())
                            } else {
                                child
                            }
                        },
                )
            }

        private fun updateFolder(
            folderId: String,
            transform: (AutoCustomFolder) -> AutoCustomFolder,
        ) = update { folders -> folders.map { if (it.id == folderId) transform(it) else it } }

        private fun update(transform: (List<AutoCustomFolder>) -> List<AutoCustomFolder>) {
            viewModelScope.launch {
                val current =
                    context.dataStore.data.first().let { preferences ->
                        val catalog = deserializeHomeSectionCatalog(preferences[HomeSectionCatalogKey])
                        val snapshot = deserializeHomeContentSnapshot(preferences[HomeContentSnapshotKey])
                        deserializeAutoCustomFolders(preferences[AutoCustomFoldersKey])
                        .withHomeFolder(
                            homeTitle = context.getString(R.string.home),
                            libraryTitle = context.getString(R.string.filter_library),
                        )                        .withAvailableHomeSections(
                            listOf(HomeSectionKeys.LIBRARY_TOP_MIXES) +
                                autoHomeRootKeys(snapshot.map { it.key }.ifEmpty { catalog.map { it.key } }),
                        )
                    }
                val next = transform(current).withHomeFolder(
                    homeTitle = context.getString(R.string.home),
                    libraryTitle = context.getString(R.string.filter_library),
                )
                context.dataStore.edit { it[AutoCustomFoldersKey] = serializeAutoCustomFolders(next) }
            }
        }
    }
