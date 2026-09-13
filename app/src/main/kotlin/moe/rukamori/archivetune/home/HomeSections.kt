/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.HomeSectionDescriptor
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.innertube.pages.HomePage

/**
 * A shelf the Home feed can render, in feed order.
 *
 * Built-ins carry a string resource; remote shelves carry the label YouTube Music sent. Both the
 * Home screen and the layout settings screen build their list from here so a shelf can never be
 * reorderable in one place and missing in the other.
 */
@Immutable
data class HomeSectionEntry(
    val key: String,
    @StringRes val titleRes: Int?,
    val remoteTitle: String?,
    val remoteSection: HomePage.Section?,
)

/**
 * True when a remote shelf is the one the Home feed lifts out and renders as its built-in Quick
 * picks row (see `HomeViewModel.extractQuickPicks`).
 *
 * Anything deriving the shelf list straight from `YouTube.home()` has to apply the same rule,
 * otherwise the shelf is counted twice: once as the built-in [HomeSectionKeys.QUICK_PICKS] and
 * again as a remote shelf with the same label.
 */
fun isQuickPicksShelfTitle(
    title: String,
    quickPicksLabel: String,
): Boolean = title.equals(quickPicksLabel, ignoreCase = true) || title.contains("quick pick", ignoreCase = true)

/**
 * The labels the app already renders as shelves of its own.
 *
 * Remote shelves are keyed by their server-provided title, so a YouTube Music shelf called
 * "Forgotten favorites" becomes `remote:Forgotten favorites` alongside the built-in
 * [HomeSectionKeys.FORGOTTEN_FAVORITES] — two rows with the same name in every layout editor, one
 * carrying the built-in icon and one the generic remote one. Every surface that derives shelf keys
 * from `YouTube.home()` filters the feed through [isDuplicateHomeShelfTitle] with this set, and they
 * must all filter identically: the positional `#n` suffix in [HomeSectionKeys.remoteKeys] is
 * assigned over the surviving list, so a surface that skips the filter resolves the wrong shelf.
 *
 * @param resolveString resolves a string resource, so this stays usable from view models, the
 * playback service and composables alike.
 */
fun reservedHomeSectionTitles(resolveString: (Int) -> String): Set<String> =
    (HomeSectionKeys.BUILT_IN + HomeSectionKeys.AUTO_ONLY)
        .mapNotNull(::homeSectionTitleRes)
        .mapTo(HashSet()) { resolveString(it).normalizedShelfTitle() }

/** True when a remote shelf merely repeats something the app already shows itself. */
fun isDuplicateHomeShelfTitle(
    title: String,
    quickPicksLabel: String,
    reservedTitles: Set<String>,
): Boolean = isQuickPicksShelfTitle(title, quickPicksLabel) || title.normalizedShelfTitle() in reservedTitles

/** Comparison form for shelf and entry labels: case and surrounding space are not distinguishing. */
fun String.normalizedShelfTitle(): String = trim().lowercase()

@StringRes
fun homeSectionTitleRes(key: String): Int? =
    when (key) {
        HomeSectionKeys.QUICK_PICKS -> R.string.quick_picks
        HomeSectionKeys.SPEED_DIAL -> R.string.speed_dial
        HomeSectionKeys.KEEP_LISTENING -> R.string.keep_listening
        HomeSectionKeys.ACCOUNT_PLAYLISTS -> R.string.your_youtube_playlists
        HomeSectionKeys.FORGOTTEN_FAVORITES -> R.string.forgotten_favorites
        HomeSectionKeys.SIMILAR_RECOMMENDATIONS -> R.string.home_section_similar_recommendations
        HomeSectionKeys.AUTO_SUGGESTED_SONGS -> R.string.android_auto_suggested_songs
        HomeSectionKeys.LIBRARY_TOP_MIXES -> R.string.home_section_library_top_mixes
        else -> null
    }

/** Icon shown for a shelf in the layout editors and in the Android Auto browse tree. */
fun homeSectionIconRes(key: String): Int =
    when (key) {
        HomeSectionKeys.QUICK_PICKS -> R.drawable.playlist_play
        HomeSectionKeys.SPEED_DIAL -> R.drawable.trending_up
        HomeSectionKeys.KEEP_LISTENING -> R.drawable.history
        HomeSectionKeys.ACCOUNT_PLAYLISTS -> R.drawable.queue_music
        HomeSectionKeys.FORGOTTEN_FAVORITES -> R.drawable.favorite
        HomeSectionKeys.SIMILAR_RECOMMENDATIONS -> R.drawable.artist
        HomeSectionKeys.AUTO_SUGGESTED_SONGS -> R.drawable.music_note
        HomeSectionKeys.LIBRARY_TOP_MIXES -> R.drawable.mix
        else -> R.drawable.playlist_play
    }

/**
 * The shelves this feed can currently show, before the user's order and hidden set are applied.
 * A shelf with no content is left out entirely so it cannot occupy a slot in the layout editor.
 *
 * @param quickPicksLabel the localized Quick picks label; the feed renders that shelf itself.
 * @param reservedTitles see [reservedHomeSectionTitles] — remote shelves repeating a built-in label
 * are dropped so the layout editors cannot list the same name twice.
 */
fun homeSectionEntries(
    uiState: HomeUiState,
    quickPicksLabel: String,
    reservedTitles: Set<String>,
): List<HomeSectionEntry> {
    val hasRemoteQuickPicks =
        uiState.quickPicksMode == QuickPicks.QUICK_PICKS &&
            uiState.remoteQuickPicks?.items?.isNotEmpty() == true
    val hasLocalQuickPicks =
        uiState.quickPicksMode == QuickPicks.LAST_LISTEN &&
            uiState.quickPicks.isNotEmpty()

    return buildList {
        if (hasRemoteQuickPicks || hasLocalQuickPicks) {
            add(builtIn(HomeSectionKeys.QUICK_PICKS))
        }
        if (uiState.speedDialItems.isNotEmpty()) {
            add(builtIn(HomeSectionKeys.SPEED_DIAL))
        }
        if (uiState.keepListening.isNotEmpty()) {
            add(builtIn(HomeSectionKeys.KEEP_LISTENING))
        }
        if (uiState.accountPlaylists.isNotEmpty()) {
            add(builtIn(HomeSectionKeys.ACCOUNT_PLAYLISTS))
        }
        if (uiState.forgottenFavorites.isNotEmpty()) {
            add(builtIn(HomeSectionKeys.FORGOTTEN_FAVORITES))
        }
        if (uiState.similarRecommendations.isNotEmpty()) {
            add(builtIn(HomeSectionKeys.SIMILAR_RECOMMENDATIONS))
        }

        val remoteSections =
            uiState.homePage
                ?.sections
                .orEmpty()
                .filterNot { isDuplicateHomeShelfTitle(it.title, quickPicksLabel, reservedTitles) }
        val remoteKeys = HomeSectionKeys.remoteKeys(remoteSections.map { it.title })
        remoteSections.forEachIndexed { index, section ->
            if (section.items.isEmpty()) return@forEachIndexed
            add(
                HomeSectionEntry(
                    key = remoteKeys[index],
                    titleRes = null,
                    remoteTitle = section.title,
                    remoteSection = section,
                ),
            )
        }
    }
}

fun List<HomeSectionEntry>.toCatalog(): List<HomeSectionDescriptor> = map { HomeSectionDescriptor(it.key, it.remoteTitle) }

private fun builtIn(key: String) =
    HomeSectionEntry(
        key = key,
        titleRes = homeSectionTitleRes(key),
        remoteTitle = null,
        remoteSection = null,
    )
