/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.constants

/**
 * Sections of the Library tab's "Library" page, in their default top-to-bottom order.
 *
 * Every section, the [SHORTCUTS] group included, can be reordered among the others and hidden.
 */
enum class LibraryMixSection {
    MOST_PLAYED,
    SHORTCUTS,
    RECENTLY_PLAYED,
    YOUR_PLAYLISTS,
    SONGS,
    ARTISTS,
    ALBUMS,
}

/**
 * Cards of the [LibraryMixSection.SHORTCUTS] section, in their default order. They are reordered
 * only among themselves, never mixed with the page's other sections.
 */
enum class LibraryShortcut {
    LIKED,
    DOWNLOADED,
    CACHED,
    LOCAL,
    MY_TOP,

    /** Only offered while [isLikedMoreSongsOffered]. */
    LIKED_MORE,
}

/**
 * Whether "Liked more songs" is listed anywhere (Library page, its editor, Home, Android Auto): while
 * its setting is on, or once songs were added to it, so those songs never become unreachable.
 */
fun isLikedMoreSongsOffered(
    settingEnabled: Boolean,
    songCount: Int,
): Boolean = settingEnabled || songCount > 0

/**
 * Whether a saved playlist is the account's online copy of "Liked more songs", whose id the sync
 * stores in [LikedMorePlaylistBrowseIdKey]. It is hidden with the Library item while
 * [isLikedMoreSongsOffered] is false.
 */
fun isLikedMoreAccountPlaylist(
    browseId: String?,
    storedLikedMoreBrowseId: String?,
): Boolean {
    val id = browseId?.removePrefix("VL")?.takeIf { it.isNotBlank() } ?: return false
    val storedId = storedLikedMoreBrowseId?.removePrefix("VL")?.takeIf { it.isNotBlank() } ?: return false
    return id == storedId
}

/**
 * Sections that used to be pinned to the top of the page, in this order. Orders saved back then do
 * not list them, so they are put back first when such an order is read.
 */
private val LegacyPinnedLibraryMixSections = listOf(LibraryMixSection.MOST_PLAYED, LibraryMixSection.SHORTCUTS)

/** Full section order: the saved order, then any section it does not list, in default order. */
fun String?.toLibraryMixSectionOrder(): List<LibraryMixSection> {
    val saved = parseEnumOrder(this, LibraryMixSection.entries, appendMissing = false)
    if (saved.isEmpty()) return LibraryMixSection.entries.toList()
    val withLegacyPinned = LegacyPinnedLibraryMixSections.filterNot(saved::contains) + saved
    return withLegacyPinned + LibraryMixSection.entries.filterNot(withLegacyPinned::contains)
}

/** Persisted form of a section order. Every section is stored, so its place is kept. */
fun List<LibraryMixSection>.toLibraryMixSectionPreference(): String = distinct().joinToString(",") { it.name }

fun String?.toLibraryShortcutOrder(): List<LibraryShortcut> = parseEnumOrder(this, LibraryShortcut.entries)

fun List<LibraryShortcut>.toLibraryShortcutPreference(): String = distinct().joinToString(",") { it.name }

/**
 * The Library shortcuts the user has enabled, in their configured order: the same list the Library
 * page shows. Home's "From your library" and the Android Auto shelf of the same name follow it too.
 */
fun visibleLibraryShortcuts(
    orderPreference: String?,
    hidden: Set<String>,
    /** See [isLikedMoreSongsOffered]. */
    likedMoreSongsOffered: Boolean,
): List<LibraryShortcut> =
    orderPreference
        .toLibraryShortcutOrder()
        .filter { shortcut ->
            shortcut.name !in hidden &&
                (shortcut != LibraryShortcut.LIKED_MORE || likedMoreSongsOffered)
        }

/**
 * Saved entries first, in their saved order; entries missing from [saved] (new ones, or none saved
 * yet) follow in their default order. Unknown names are ignored.
 */
private fun <T : Enum<T>> parseEnumOrder(
    saved: String?,
    defaults: List<T>,
    appendMissing: Boolean = true,
): List<T> {
    val parsed =
        saved
            .orEmpty()
            .split(",")
            .mapNotNull { name -> defaults.firstOrNull { it.name == name.trim() } }
            .distinct()
    return if (appendMissing) parsed + defaults.filterNot(parsed::contains) else parsed
}
