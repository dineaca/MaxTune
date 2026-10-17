/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.constants

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey

interface AutoBrowseEntry {
    val entryName: String
}

/**
 * Library destinations that can be placed into an Android Auto folder.
 *
 * Not a browse root any more — the root is user-defined (see AutoFolderConfig) and these are simply
 * the built-in things a folder can hold, alongside Home shelves and individual playlists.
 */
enum class AutoTopLevelEntry(
    val mediaId: String,
) : AutoBrowseEntry {
    HOME("home"),
    QUICK_PICKS("quick_picks"),
    RECENT("recent"),
    LIKED("liked"),

    /** "Liked more songs"; listed only while [isLikedMoreSongsOffered]. */
    LIKED_MORE("liked_more"),
    DOWNLOADED("downloaded"),
    CACHED("cached"),
    LOCAL("local"),
    TOP("top"),
    SONG("song"),
    ARTIST("artist"),
    ALBUM("album"),
    PLAYLIST("playlist"),
    ;

    override val entryName: String get() = name
}

enum class AutoPlaybackButton : AutoBrowseEntry {
    LIKE,
    REPEAT,
    SHUFFLE,
    RADIO,
    CONTINUOUS,
    ;

    override val entryName: String get() = name
}

// The car's browse root is the fixed Home folder plus the user's own folders (see AutoFolderConfig),
// and the Home folder's contents come from the shared home layout (see HomeLayoutConfig) so a shelf
// is ordered and hidden once for both the phone feed and Android Auto. AutoTopLevelEntry survives
// only as the set of library destinations that can be placed inside a folder.

val AutoPlaylistsFolderOrderKey = stringPreferencesKey("autoPlaylistsFolderOrder")
val AutoPlaylistsFolderHiddenKey = stringSetPreferencesKey("autoPlaylistsFolderHidden")
val AutoPlaybackButtonsOrderKey = stringPreferencesKey("autoPlaybackButtonsOrder")
val AutoPlaybackButtonsHiddenKey = stringSetPreferencesKey("autoPlaybackButtonsHidden")

/** When false, the "Play" row is omitted from mixed nodes (nodes that have sub-playlists, albums,
 *  artists or other sub-folders alongside or instead of bare songs). Default true to keep the
 *  existing behaviour. */
val AutoShowPlayAllItemKey = booleanPreferencesKey("autoShowPlayAllItem")

// Buttons shown on the media (and lock screen) notification. Same button set and behaviour as the
// Android Auto playback buttons, but ordered/hidden independently.
val PlayerPlaybackButtonsOrderKey = stringPreferencesKey("playerPlaybackButtonsOrder")
val PlayerPlaybackButtonsHiddenKey = stringSetPreferencesKey("playerPlaybackButtonsHidden")

/** At most this many media (and lock screen) notification buttons can be active at once. */
const val MaxMediaPlaybackButtons = 2

/**
 * Hidden set of [AutoPlaybackButtonsHiddenKey] and [PlayerPlaybackButtonsHiddenKey] until the user
 * changes it: only Like and Repeat start enabled, in Android Auto and in the notification.
 */
val DefaultHiddenPlaybackButtons: Set<String> =
    AutoPlaybackButton.entries
        .filterNot { it == AutoPlaybackButton.LIKE || it == AutoPlaybackButton.REPEAT }
        .map { it.entryName }
        .toSet()

/**
 * Playback-buttons order with a like-first guarantee: orders persisted before the like button
 * became configurable do not mention LIKE, and it must surface as the first entry rather than be
 * appended at the end like other late-added defaults.
 */
fun deserializePlaybackButtonsOrder(orderStr: String?): List<AutoPlaybackButton> {
    val parsed = deserializeAutoBrowseOrder(orderStr, AutoPlaybackButton.entries)
    if (orderStr.isNullOrBlank()) return parsed
    val explicit = orderStr.split(",").map { it.trim() }
    if (AutoPlaybackButton.LIKE.entryName in explicit) return parsed
    return listOf(AutoPlaybackButton.LIKE) + parsed.filterNot { it == AutoPlaybackButton.LIKE }
}

fun effectivePlaybackButtonsOrder(
    orderStr: String?,
    hidden: Set<String>,
): List<AutoPlaybackButton> = deserializePlaybackButtonsOrder(orderStr).filterNot { it.entryName in hidden }

fun <T> deserializeAutoBrowseOrder(
    orderStr: String?,
    defaults: List<T>,
): List<T> where T : Enum<T>, T : AutoBrowseEntry {
    if (orderStr.isNullOrBlank()) return defaults
    val byName = defaults.associateBy { it.entryName }
    val parsed =
        orderStr
            .split(",")
            .mapNotNull { byName[it.trim()] }
            .distinct()
    val missing = defaults.filterNot { it in parsed }
    return parsed + missing
}

fun <T> effectiveAutoBrowseOrder(
    orderStr: String?,
    hidden: Set<String>,
    defaults: List<T>,
): List<T> where T : Enum<T>, T : AutoBrowseEntry =
    deserializeAutoBrowseOrder(orderStr, defaults).filterNot { it.entryName in hidden }

fun deserializeAutoBrowseStringOrder(
    orderStr: String?,
    available: List<String>,
): List<String> {
    if (orderStr.isNullOrBlank()) return available
    val availableSet = available.toHashSet()
    val parsed =
        orderStr
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it in availableSet }
            .distinct()
    val seen = parsed.toHashSet()
    val missing = available.filterNot { it in seen }
    return parsed + missing
}

fun effectiveAutoBrowseStringOrder(
    orderStr: String?,
    hidden: Set<String>,
    available: List<String>,
): List<String> =
    deserializeAutoBrowseStringOrder(orderStr, available).filterNot { it in hidden }
