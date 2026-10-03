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
 * [MOST_PLAYED] always opens the page and [SHORTCUTS] always follows it (see
 * [FixedLibraryMixSections]); the remaining sections can be reordered among themselves. Every
 * section can be hidden.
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

    /** Only offered while the "Liked more songs" setting is enabled. */
    LIKED_MORE,
}

/** Sections pinned to the top of the page, in this order. */
val FixedLibraryMixSections = listOf(LibraryMixSection.MOST_PLAYED, LibraryMixSection.SHORTCUTS)

/** Sections the user may reorder, in their default order. */
val ReorderableLibraryMixSections = LibraryMixSection.entries.filterNot { it in FixedLibraryMixSections }

/** Full section order: the pinned sections first, then the saved order of the reorderable ones. */
fun String?.toLibraryMixSectionOrder(): List<LibraryMixSection> =
    FixedLibraryMixSections + parseEnumOrder(this, ReorderableLibraryMixSections)

/** Persisted form of a section order. Pinned sections are not stored: their place never changes. */
fun List<LibraryMixSection>.toLibraryMixSectionPreference(): String =
    filterNot { it in FixedLibraryMixSections }
        .distinct()
        .joinToString(",") { it.name }

fun String?.toLibraryShortcutOrder(): List<LibraryShortcut> = parseEnumOrder(this, LibraryShortcut.entries)

fun List<LibraryShortcut>.toLibraryShortcutPreference(): String = distinct().joinToString(",") { it.name }

/**
 * The Library shortcuts the user has enabled, in their configured order: the same list the Library
 * page shows. Home's "From your library" and the Android Auto shelf of the same name follow it too.
 */
fun visibleLibraryShortcuts(
    orderPreference: String?,
    hidden: Set<String>,
    likedMoreSongsEnabled: Boolean,
): List<LibraryShortcut> =
    orderPreference
        .toLibraryShortcutOrder()
        .filter { shortcut ->
            shortcut.name !in hidden &&
                (shortcut != LibraryShortcut.LIKED_MORE || likedMoreSongsEnabled)
        }

/**
 * Saved entries first, in their saved order; entries missing from [saved] (new ones, or none saved
 * yet) follow in their default order. Unknown names are ignored.
 */
private fun <T : Enum<T>> parseEnumOrder(
    saved: String?,
    defaults: List<T>,
): List<T> {
    val parsed =
        saved
            .orEmpty()
            .split(",")
            .mapNotNull { name -> defaults.firstOrNull { it.name == name.trim() } }
            .distinct()
    return parsed + defaults.filterNot(parsed::contains)
}
