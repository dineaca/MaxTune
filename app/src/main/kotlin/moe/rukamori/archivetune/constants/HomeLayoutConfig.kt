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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stable identifiers for the shelves rendered on the Home feed.
 *
 * The built-in keys are produced by the app itself. Remote shelves come from the InnerTube home
 * response and are keyed by their server-provided title ("Mixed for you", "Albums for you", …),
 * which is the only identifier YouTube Music gives us that survives a reload — the shelf index and
 * the browse endpoint both change between requests.
 */
object HomeSectionKeys {
    const val QUICK_PICKS = "quick_picks"
    const val SPEED_DIAL = "speed_dial"
    const val KEEP_LISTENING = "keep_listening"
    const val ACCOUNT_PLAYLISTS = "account_playlists"
    const val FORGOTTEN_FAVORITES = "forgotten_favorites"
    const val SIMILAR_RECOMMENDATIONS = "similar_recommendations"

    /**
     * Shelves that exist only in the Android Auto browse tree. They have no counterpart on the
     * phone Home feed — "Top mixes for you" lives in the Library there — but they are carried in
     * the same catalog so the car layout is edited in one place.
     */
    const val AUTO_SUGGESTED_SONGS = "auto_suggested_songs"
    const val LIBRARY_TOP_MIXES = "library_top_mixes"

    val AUTO_ONLY = listOf(AUTO_SUGGESTED_SONGS, LIBRARY_TOP_MIXES)

    const val REMOTE_PREFIX = "remote:"

    val BUILT_IN =
        listOf(
            QUICK_PICKS,
            SPEED_DIAL,
            KEEP_LISTENING,
            FORGOTTEN_FAVORITES,
            SIMILAR_RECOMMENDATIONS,
        )

    private val DUPLICATE_SUFFIX = Regex("#\\d+$")

    fun isRemote(key: String): Boolean = key.startsWith(REMOTE_PREFIX)

    fun isAutoOnly(key: String): Boolean = key in AUTO_ONLY

    /**
     * Builds the keys for a list of remote shelf titles. Duplicate titles (YouTube occasionally
     * returns two shelves with the same name) get a positional suffix so each shelf stays
     * individually addressable.
     */
    fun remoteKeys(titles: List<String>): List<String> {
        val seen = HashMap<String, Int>()
        return titles.map { title ->
            val occurrence = seen.getOrDefault(title, 0)
            seen[title] = occurrence + 1
            if (occurrence == 0) "$REMOTE_PREFIX$title" else "$REMOTE_PREFIX$title#$occurrence"
        }
    }

    fun remoteTitle(key: String): String = key.removePrefix(REMOTE_PREFIX).replace(DUPLICATE_SUFFIX, "")
}

// User configuration, so it travels with the "App Settings" backup category like every other
// preference; it must not be added to BackupArchiveRepository.NON_PORTABLE_PREFERENCE_KEYS.
val HomeSectionOrderKey = stringPreferencesKey("homeSectionOrder")
val HomeSectionHiddenKey = stringSetPreferencesKey("homeSectionHidden")

/** Shortcut buttons of the Home top bar (before Settings, which always stays), in default order. */
enum class HomeTopBarAction {
    HISTORY,
    NEWS,
    NEW_RELEASES,
}

val HomeTopBarActionOrderKey = stringPreferencesKey("homeTopBarActionOrder")
val HomeTopBarActionHiddenKey = stringSetPreferencesKey("homeTopBarActionHidden")

/**
 * The in-app News feature is switched off: it has no MaxTune news source yet. While false, the
 * News top-bar button is hidden everywhere and no news feed is fetched.
 */
const val NewsFeatureEnabled = false

/** Whether the floating "…" button (music recognition, Music Together, shuffle) shows on Home. */
val ShowHomeOverflowFabKey = booleanPreferencesKey("showHomeOverflowFab")

/** Saved actions first, in their saved order; actions not saved yet follow in default order. */
fun String?.toHomeTopBarActionOrder(): List<HomeTopBarAction> {
    val parsed =
        orEmpty()
            .split(",")
            .mapNotNull { name -> HomeTopBarAction.entries.firstOrNull { it.name == name.trim() } }
            .distinct()
    return (parsed + HomeTopBarAction.entries.filterNot(parsed::contains))
        .filter { NewsFeatureEnabled || it != HomeTopBarAction.NEWS }
}

fun List<HomeTopBarAction>.toHomeTopBarActionPreference(): String = distinct().joinToString(",") { it.name }

/**
 * Snapshot of the shelves the Home feed last rendered, persisted so that surfaces without access to
 * the Home view model — the layout settings screen and the Android Auto browse tree — can offer the
 * same list without refetching the feed.
 */
val HomeSectionCatalogKey = stringPreferencesKey("homeSectionCatalog")

data class HomeSectionDescriptor(
    val key: String,
    /** Server-provided label for remote shelves; null for built-ins, which resolve from resources. */
    val title: String?,
)

fun serializeHomeSectionCatalog(sections: List<HomeSectionDescriptor>): String =
    JSONArray()
        .apply {
            sections.forEach { section ->
                put(
                    JSONObject()
                        .put("k", section.key)
                        .put("t", section.title ?: JSONObject.NULL),
                )
            }
        }.toString()

fun deserializeHomeSectionCatalog(raw: String?): List<HomeSectionDescriptor> {
    if (raw.isNullOrBlank()) return defaultHomeSectionCatalog()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val key = item.optString("k").takeIf { it.isNotBlank() } ?: continue
                add(
                    HomeSectionDescriptor(
                        key = key,
                        title = item.optString("t").takeIf { it.isNotBlank() && it != "null" },
                    ),
                )
            }
            }.ifEmpty { defaultHomeSectionCatalog() }
    }.getOrElse { defaultHomeSectionCatalog() }
}

/**
 * Used until the Home feed has been rendered at least once.
 *
 * Deliberately *not* merged into a stored catalog. The catalog records the shelves the Home feed
 * actually drew, and padding it with every built-in put shelves in Android Auto that the phone never
 * shows — an empty "Your YouTube playlists" being the one users hit, since it is built-in but only
 * has content while signed in to an account that owns playlists.
 */
fun defaultHomeSectionCatalog(): List<HomeSectionDescriptor> =
    HomeSectionKeys.BUILT_IN.map { HomeSectionDescriptor(it, null) }

/**
 * Applies the stored order to the shelves that currently exist. Unknown shelves (a new "Mixed for
 * you" appearing for the first time) are appended in feed order rather than dropped.
 */
fun orderedHomeSections(
    orderStr: String?,
    available: List<String>,
): List<String> {
    if (orderStr.isNullOrBlank()) return available
    val availableByIdentity = available.groupBy(::homeSectionVisibilityIdentity)
    val ordered =
        orderStr
            .splitOrderEntries()
            .map(::homeSectionVisibilityIdentity)
            .filter { it in availableByIdentity }
            .distinct()
    val seen = ordered.toHashSet()
    return ordered.flatMap { availableByIdentity.getValue(it) } +
        available.filterNot { homeSectionVisibilityIdentity(it) in seen }
}

fun visibleHomeSections(
    orderStr: String?,
    hidden: Set<String>,
    available: List<String>,
): List<String> {
    val hiddenIdentities = hidden.mapTo(HashSet(), ::homeSectionVisibilityIdentity)
    return orderedHomeSections(orderStr, available).filterNot { homeSectionVisibilityIdentity(it) in hiddenIdentities }
}

/** Remote duplicates share visibility and ordering across independently fetched feeds. */
fun homeSectionVisibilityIdentity(key: String): String =
    if (HomeSectionKeys.isRemote(key)) {
        HomeSectionKeys.REMOTE_PREFIX + HomeSectionKeys.remoteTitle(key)
            .trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ")
    } else key

/**
 * Serialises a new order while preserving the recorded position of shelves that are not in the feed
 * right now, so reordering while offline does not wipe the layout of remote shelves.
 */
fun persistHomeSectionOrder(
    previousOrderStr: String?,
    newOrder: List<String>,
): String {
    val previous = previousOrderStr?.splitOrderEntries().orEmpty()
    val known = newOrder.toHashSet()
    return (newOrder + previous.filterNot { it in known }).joinToString("\n")
}

/**
 * Newline-separated because remote shelf titles legitimately contain commas.
 *
 * Backups round-trip preferences through XML attributes, where a serializer writes the separator as
 * a character reference and a parser gives it back; splitting on CR as well as LF keeps a restore
 * working even if an archive picked up CRLF along the way.
 */
private fun String.splitOrderEntries(): List<String> =
    split('\n', '\r')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
