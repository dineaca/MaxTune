/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.constants

import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import moe.rukamori.archivetune.home.HomeSnapshotSection
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * The Android Auto browse tree.
 *
 * Home is a folder like any other — it simply cannot be deleted, because it is the entry point every
 * car surfaces first. Its contents are ordinary children, so a shelf can be hidden, reordered, or
 * moved out into a folder of your own, and anything else can be moved into it.
 *
 * Nesting is capped at one sub-folder level, enforced structurally: a sub-folder holds items only.
 * A car browser is used at a glance while driving, and deeper trees are hostile to both use and
 * editing on a phone.
 */
data class AutoCustomFolder(
    val id: String,
    val title: String,
    val children: List<AutoFolderChild>,
    val hidden: Boolean = false,
    /** Drawn as a large artwork tile in the car rather than a list row. */
    val tile: Boolean = false,
) {
    val isHome: Boolean get() = id == HOME_FOLDER_ID

    /**
     * Home and Library are fixed parts of the tree and cannot be deleted. They disappear from the
     * car on their own once nothing inside them is enabled, which is the same thing a user would
     * have wanted delete for.
     */
    val isProtected: Boolean get() = id == HOME_FOLDER_ID || id == LIBRARY_FOLDER_ID

    /** True when the car should not draw this folder at all. */
    val hasVisibleChildren: Boolean
        get() =
            children.any { child ->
                !child.hidden && (child !is AutoFolderChild.SubFolder || child.items.any { !it.hidden })
            }

    companion object {
        const val HOME_FOLDER_ID = "home"
        const val LIBRARY_FOLDER_ID = "default_library"
    }
}

sealed interface AutoFolderChild {
    val id: String
    val hidden: Boolean

    /**
     * Whether the car should draw this as a large artwork tile rather than a list row.
     *
     * Defaults to a list row: a car list fits far more entries per screen and is the safer default
     * for a glanceable browse tree.
     */
    val tile: Boolean

    /** A reference to something that already exists elsewhere in the app; see [AutoItemKeys]. */
    data class Item(
        override val id: String,
        val key: String,
        override val hidden: Boolean = false,
        override val tile: Boolean = false,
    ) : AutoFolderChild

    data class SubFolder(
        override val id: String,
        val title: String,
        val items: List<Item>,
        override val hidden: Boolean = false,
        override val tile: Boolean = false,
    ) : AutoFolderChild
}

/**
 * The whole browse tree, as JSON.
 *
 * Backup exports every DataStore preference that is not an account secret and not on the
 * non-portable denylist, so this travels with the "App Settings" category automatically. It must
 * never be added to `BackupArchiveRepository.NON_PORTABLE_PREFERENCE_KEYS`: the tree is user
 * configuration, not device-bound state.
 */
val AutoCustomFoldersKey = stringPreferencesKey("autoCustomFolders")

/**
 * Per-child visibility and order for the contents of a Home/Library shelf, edited on the shelf's own
 * settings screen. Shelf contents are remote (derived from the Home snapshot) rather than stored in
 * the folder tree, so their user overrides live here, keyed by the child's stable key.
 *
 * User configuration, so it travels with the "App Settings" backup like every other preference.
 */
val AutoHomeChildHiddenKey = stringSetPreferencesKey("autoHomeChildHidden")
val AutoHomeChildOrderKey = stringPreferencesKey("autoHomeChildOrder")

/** Serialises `{ parentKey: [childKey, …] }` for [AutoHomeChildOrderKey]. */
fun serializeAutoHomeChildOrder(order: Map<String, List<String>>): String =
    JSONObject()
        .apply {
            order.forEach { (parent, children) ->
                if (children.isNotEmpty()) put(parent, JSONArray(children))
            }
        }.toString()

fun deserializeAutoHomeChildOrder(raw: String?): Map<String, List<String>> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val obj = JSONObject(raw)
        buildMap {
            obj.keys().forEach { parent ->
                val array = obj.optJSONArray(parent) ?: return@forEach
                val children =
                    (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                if (children.isNotEmpty()) put(parent, children)
            }
        }
    }.getOrElse { emptyMap() }
}

/**
 * Applies a stored child order to the keys currently available under a shelf. Keys not yet recorded
 * (new content the feed just added) keep their feed position at the end rather than being dropped.
 */
fun orderedAutoHomeChildKeys(
    stored: List<String>,
    available: List<String>,
): List<String> {
    if (stored.isEmpty()) return available
    val availableSet = available.toHashSet()
    val ordered = stored.filter { it in availableSet }.distinct()
    val seen = ordered.toHashSet()
    return ordered + available.filterNot { it in seen }
}

/**
 * Namespacing for the things a folder can contain.
 *
 * Bare keys are Home shelf keys (see [HomeSectionKeys]) so the phone's Home layout and the car tree
 * describe shelves the same way; the prefixes below cover everything that is not a shelf.
 */
object AutoItemKeys {
    const val TOP_LEVEL_PREFIX = "top:"
    const val PLAYLIST_PREFIX = "playlist:"

    fun topLevel(entry: AutoTopLevelEntry): String = "$TOP_LEVEL_PREFIX${entry.entryName}"

    fun playlist(playlistId: String): String = "$PLAYLIST_PREFIX$playlistId"

    fun topLevelEntry(key: String): AutoTopLevelEntry? =
        if (!key.startsWith(TOP_LEVEL_PREFIX)) {
            null
        } else {
            val name = key.removePrefix(TOP_LEVEL_PREFIX)
            AutoTopLevelEntry.entries.firstOrNull { it.entryName == name }
        }

    fun playlistId(key: String): String? = if (key.startsWith(PLAYLIST_PREFIX)) key.removePrefix(PLAYLIST_PREFIX) else null
}

fun newAutoFolderId(): String = UUID.randomUUID().toString().take(8)

fun serializeAutoCustomFolders(folders: List<AutoCustomFolder>): String =
    JSONArray()
        .apply {
            folders.forEach { folder ->
                put(
                    JSONObject()
                        .put("id", folder.id)
                        .put("title", folder.title)
                        .put("hidden", folder.hidden)
                        .put("tile", folder.tile)
                        .put(
                            "children",
                            JSONArray().apply {
                                folder.children.forEach { child -> put(child.toJson()) }
                            },
                        ),
                )
            }
        }.toString()

private fun AutoFolderChild.toJson(): JSONObject =
    when (this) {
        is AutoFolderChild.Item ->
            JSONObject()
                .put("t", "i")
                .put("id", id)
                .put("k", key)
                .put("hidden", hidden)
                .put("tile", tile)

        is AutoFolderChild.SubFolder ->
            JSONObject()
                .put("t", "f")
                .put("id", id)
                .put("title", title)
                .put("hidden", hidden)
                .put("tile", tile)
                .put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
    }

fun deserializeAutoCustomFolders(raw: String?): List<AutoCustomFolder> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val folder = array.optJSONObject(index) ?: continue
                val id = folder.optString("id").takeIf { it.isNotBlank() } ?: continue
                add(
                    AutoCustomFolder(
                        id = id,
                        title = folder.optString("title"),
                        hidden = folder.optBoolean("hidden", false),
                        tile = folder.optBoolean("tile", false),
                        children = folder.optJSONArray("children").toFolderChildren(),
                    ),
                )
            }
        }
    }.getOrElse { emptyList() }
}

private fun JSONArray?.toFolderChildren(): List<AutoFolderChild> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            val child = optJSONObject(index) ?: continue
            val id = child.optString("id").takeIf { it.isNotBlank() } ?: continue
            when (child.optString("t")) {
                "i" -> child.toItem(id)?.let(::add)

                "f" ->
                    add(
                        AutoFolderChild.SubFolder(
                            id = id,
                            title = child.optString("title"),
                            hidden = child.optBoolean("hidden", false),
                            tile = child.optBoolean("tile", false),
                            items = child.optJSONArray("items").toItems(),
                        ),
                    )
            }
        }
    }
}

private fun JSONObject.toItem(id: String): AutoFolderChild.Item? {
    val key = optString("k").takeIf { it.isNotBlank() } ?: return null
    return AutoFolderChild.Item(
        id = id,
        key = key,
        hidden = optBoolean("hidden", false),
        tile = optBoolean("tile", false),
    )
}

private fun JSONArray?.toItems(): List<AutoFolderChild.Item> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            // Older builds stored sub-folder contents as bare key strings.
            optJSONObject(index)?.let { obj ->
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: newAutoFolderId()
                obj.toItem(id)?.let(::add)
            } ?: optString(index).takeIf { it.isNotBlank() }?.let { key ->
                add(AutoFolderChild.Item(id = newAutoFolderId(), key = key))
            }
        }
    }
}

/**
 * The tree a fresh install starts from: Home holding the shelves it has always shown, and a Library
 * folder holding everything the old fixed browse root offered, so nothing becomes unreachable.
 */
fun defaultAutoCustomFolders(
    homeTitle: String,
    libraryTitle: String,
): List<AutoCustomFolder> =
    listOf(
        AutoCustomFolder(
            id = AutoCustomFolder.HOME_FOLDER_ID,
            title = homeTitle,
            children =
                DEFAULT_HOME_SHELF_KEYS.map { key ->
                    AutoFolderChild.Item(id = "default_$key", key = key)
                },
        ),
        AutoCustomFolder(
            id = AutoCustomFolder.LIBRARY_FOLDER_ID,
            title = libraryTitle,
            children =
                AutoTopLevelEntry.entries
                    // Home is the root folder, and Quick picks already sits in it — listing it here
                    // too would put the same entry on screen twice.
                    .filterNot { it == AutoTopLevelEntry.HOME || it == AutoTopLevelEntry.QUICK_PICKS }
                    .map { entry ->
                        AutoFolderChild.Item(id = "default_${entry.entryName}", key = AutoItemKeys.topLevel(entry))
                    },
        ),
    )

/**
 * The car's Home folder mirrors the phone's Home feed, so it starts from the shelves the phone can
 * draw and nothing else. Shelves the feed reports later are appended by [withAvailableHomeSections],
 * and ones it stops reporting drop out through [withCurrentHomeSections].
 */
private val DEFAULT_HOME_SHELF_KEYS = listOf(HomeSectionKeys.LIBRARY_TOP_MIXES) + HomeSectionKeys.BUILT_IN

/**
 * Guarantees Home exists and is first, whatever is in storage. Deleting it is not offered, but a
 * hand-edited or partially migrated config should not be able to strand the car with no root.
 */
fun List<AutoCustomFolder>.withHomeFolder(
    homeTitle: String,
    libraryTitle: String,
): List<AutoCustomFolder> {
    if (isEmpty()) return defaultAutoCustomFolders(homeTitle, libraryTitle)
    val home =
        firstOrNull { it.isHome }
            ?: defaultAutoCustomFolders(homeTitle, libraryTitle).first { it.isHome }
    return (listOf(home) + filterNot { it.isHome }).withAddedLibraryEntries()
}

/**
 * Library destinations introduced after trees were already being saved. A stored tree predates them,
 * so without this they would only be reachable through "Add item".
 */
private val AddedLibraryEntries = listOf(AutoTopLevelEntry.LIKED_MORE)

/**
 * Puts each of [AddedLibraryEntries] that is absent from the entire tree into the Library folder,
 * right after the entry it follows in [AutoTopLevelEntry] when that entry sits there, else last.
 * An entry the user moved elsewhere is left where it is, as for Home shelves.
 */
private fun List<AutoCustomFolder>.withAddedLibraryEntries(): List<AutoCustomFolder> {
    if (none { it.id == AutoCustomFolder.LIBRARY_FOLDER_ID }) return this
    val existingKeys =
        flatMap { folder ->
            folder.children.flatMap { child ->
                when (child) {
                    is AutoFolderChild.Item -> listOf(child.key)
                    is AutoFolderChild.SubFolder -> child.items.map { it.key }
                }
            }
        }.toHashSet()
    val missing = AddedLibraryEntries.filterNot { AutoItemKeys.topLevel(it) in existingKeys }
    if (missing.isEmpty()) return this

    return map { folder ->
        if (folder.id != AutoCustomFolder.LIBRARY_FOLDER_ID) return@map folder
        val children = folder.children.toMutableList()
        val usedIds = children.map { it.id }.toHashSet()
        missing.forEach { entry ->
            // Deterministic: the tree is reconciled on every read and only saved on the next edit, so
            // the id has to be the same each time for the editor and the car to agree on it.
            val id =
                generateSequence(0) { it + 1 }
                    .map { n -> if (n == 0) "default_${entry.entryName}" else "default_${entry.entryName}_$n" }
                    .first { it !in usedIds }
            usedIds += id
            val item = AutoFolderChild.Item(id = id, key = AutoItemKeys.topLevel(entry))
            val previousKey = AutoTopLevelEntry.entries.getOrNull(entry.ordinal - 1)?.let(AutoItemKeys::topLevel)
            val anchor = children.indexOfFirst { it is AutoFolderChild.Item && it.key == previousKey }
            if (anchor >= 0) children.add(anchor + 1, item) else children.add(item)
        }
        folder.copy(children = children)
    }
}

/**
 * Appends newly discovered Home shelves to Home without undoing the user's folder choices.
 *
 * A key already moved into another folder or sub-folder stays there. Existing Home children retain
 * their order, hidden state and display style; only keys absent from the entire tree are appended.
 */
fun List<AutoCustomFolder>.withAvailableHomeSections(keys: List<String>): List<AutoCustomFolder> {
    val existingKeys =
        flatMap { folder ->
            folder.children.flatMap { child ->
                when (child) {
                    is AutoFolderChild.Item -> listOf(child.key)
                    is AutoFolderChild.SubFolder -> child.items.map { it.key }
                }
            }
        }.toHashSet()
    val missingKeys = keys.distinct().filterNot { it in existingKeys }
    if (missingKeys.isEmpty()) return this

    return map { folder ->
        if (!folder.isHome) {
            folder
        } else {
            folder.copy(
                children =
                    folder.children +
                        missingKeys.map { key ->
                            AutoFolderChild.Item(
                                id = "home_${UUID.nameUUIDFromBytes(key.toByteArray(Charsets.UTF_8)).toString()}",
                                key = key,
                            )
                        },
            )
        }
    }
}

/**
 * True for the keys that name a Home shelf, as opposed to a library destination or a playlist.
 *
 * Shelf keys are bare by construction (see [AutoItemKeys]), so anything without one of the explicit
 * prefixes describes a shelf and its existence is decided by the Home feed.
 */
fun isHomeShelfKey(key: String): Boolean =
    !key.startsWith(AutoItemKeys.TOP_LEVEL_PREFIX) && !key.startsWith(AutoItemKeys.PLAYLIST_PREFIX)

/** Recommendation shelves are children of Similar, not additional Home roots. */
fun autoHomeRootKeys(keys: List<String>): List<String> =
    keys.map { key ->
        if (key.startsWith("${HomeSectionKeys.SIMILAR_RECOMMENDATIONS}/")) {
            HomeSectionKeys.SIMILAR_RECOMMENDATIONS
        } else {
            key
        }
    }.distinct()

fun List<HomeSnapshotSection>.autoSimilarSections(): List<HomeSnapshotSection> =
    firstOrNull { it.key == HomeSectionKeys.SIMILAR_RECOMMENDATIONS }?.children
        ?.takeIf { it.isNotEmpty() }
        ?: filter { it.key.startsWith("${HomeSectionKeys.SIMILAR_RECOMMENDATIONS}/") }

fun List<HomeSnapshotSection>.autoHomeSections(): Sequence<HomeSnapshotSection> = sequence {
    for (section in this@autoHomeSections) {
        yield(section)
        yieldAll(section.children.autoHomeSections())
    }
}

/**
 * Restricts the tree to the shelves the Home feed currently draws, without changing stored config.
 *
 * Applies to built-in shelves as well as remote ones: "Your YouTube playlists" is built-in but only
 * has content while signed in, and Android Auto offering a shelf the phone does not show is the
 * mismatch this exists to prevent. "Top mixes for you" follows the same rule: Home records it with
 * its other shelves while there are mixes (see `topMixesSnapshotSection`).
 *
 * @param reported whether Home has recorded its shelves at all. Before that, filtering would empty
 * the car's Home folder on a fresh install, so the stored tree is passed through, apart from the
 * shelves in [UnreportedHomeShelfKeys]. Once Home has reported, an empty [keys] is an empty Home,
 * and the car shows none of its shelves either.
 */
fun List<AutoCustomFolder>.withCurrentHomeSections(
    keys: List<String>,
    rootKeys: List<String> = autoHomeRootKeys(keys),
    reported: Boolean = keys.isNotEmpty(),
): List<AutoCustomFolder> {
    if (!reported) return withoutHomeShelves(UnreportedHomeShelfKeys)
    val effectiveRootKeys =
        rootKeys
            .filterNot { it in RemovedHomeShelfKeys }
            .distinct()
    val availableKeys = (keys.filterNot { it in RemovedHomeShelfKeys } + effectiveRootKeys).toHashSet()
    fun AutoFolderChild.Item.isAbsent(): Boolean = isHomeShelfKey(key) && key !in availableKeys
    return withAvailableHomeSections(effectiveRootKeys).map { folder ->
        folder.copy(
            children =
                folder.children.mapNotNull { child ->
                    when (child) {
                        is AutoFolderChild.Item -> child.takeUnless { it.isAbsent() }

                        is AutoFolderChild.SubFolder ->
                            child.copy(items = child.items.filterNot { it.isAbsent() })
                    }
                },
        )
    }
}

/**
 * Home shelves that are no longer offered on Home or in Android Auto. "Your YouTube playlists" was
 * removed; configurations saved before that may still name it, so it is filtered out on read.
 */
private val RemovedHomeShelfKeys = setOf(HomeSectionKeys.ACCOUNT_PLAYLISTS)

/**
 * Shelves the car does not list before Home has recorded its shelves. The other built-in shelves
 * can be filled from the library until then; "Top mixes for you" cannot, because only Home's record
 * says whether there are mixes and what they hold.
 */
private val UnreportedHomeShelfKeys = RemovedHomeShelfKeys + HomeSectionKeys.LIBRARY_TOP_MIXES

private fun List<AutoCustomFolder>.withoutHomeShelves(keys: Set<String>): List<AutoCustomFolder> =
    map { folder ->
        folder.copy(
            children =
                folder.children.mapNotNull { child ->
                    when (child) {
                        is AutoFolderChild.Item -> child.takeUnless { it.key in keys }

                        is AutoFolderChild.SubFolder ->
                            child.copy(items = child.items.filterNot { it.key in keys })
                    }
                },
        )
    }
