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
import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.LocalItem
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.library.LibraryTopMix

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
    // Only shelves the feed itself renders belong here. Reserving an Android Auto-only label used to
    // delete the matching YouTube Music shelf from the feed, so neither surface ever showed it.
    HomeSectionKeys.BUILT_IN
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

/**
 * True for YouTube Music's "From your library" shelf. It only holds what the account has on YouTube
 * Music, so Home and Android Auto add the app's own library collections (downloads, cache, liked…)
 * to it. Recognised by its library browse endpoint, with the English title as a fallback for feeds
 * that omit the endpoint.
 */
fun HomePage.Section.isFromYourLibraryShelf(): Boolean {
    val browseId = endpoint?.browseId.orEmpty()
    return browseId.startsWith("FEmusic_library", ignoreCase = true) ||
        browseId.startsWith("FEmusic_liked", ignoreCase = true) ||
        title.normalizedShelfTitle() == "from your library"
}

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
        if (uiState.forgottenFavorites.isNotEmpty()) {
            add(builtIn(HomeSectionKeys.FORGOTTEN_FAVORITES))
        }
        if (uiState.similarRecommendations.isNotEmpty()) {
            add(builtIn(HomeSectionKeys.SIMILAR_RECOMMENDATIONS))
        }

        val remoteSections =
            mergeRemoteHomeSections(
                uiState.homePage
                    ?.sections
                    .orEmpty()
                    .filterNot { isDuplicateHomeShelfTitle(it.title, quickPicksLabel, reservedTitles) },
            )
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

/**
 * Collapses remote shelves that share a title into a single shelf.
 *
 * YouTube Music occasionally returns the same shelf ("Featured playlists for you") more than once,
 * either within one feed or across independently fetched continuations. Rendering each separately
 * produced duplicate rows on Home, so the first occurrence keeps its feed position and metadata
 * (label, thumbnail, endpoint) and later ones only contribute their items, de-duplicated by id.
 */
fun mergeRemoteHomeSections(sections: List<HomePage.Section>): List<HomePage.Section> {
    if (sections.size < 2) return sections
    val indexByTitle = HashMap<String, Int>()
    val merged = ArrayList<HomePage.Section>(sections.size)
    sections.forEach { section ->
        val titleKey = section.title.normalizedShelfTitle()
        val existingIndex = indexByTitle[titleKey]
        if (existingIndex == null) {
            indexByTitle[titleKey] = merged.size
            merged.add(section)
        } else {
            val existing = merged[existingIndex]
            merged[existingIndex] =
                existing.copy(
                    items = (existing.items + section.items).distinctBy { it.id },
                    featuredCards = (existing.featuredCards + section.featuredCards).distinctBy { it.id },
                    playEndpoint = existing.playEndpoint ?: section.playEndpoint,
                )
        }
    }
    return merged
}

fun List<HomeSectionEntry>.toCatalog(): List<HomeSectionDescriptor> = map { HomeSectionDescriptor(it.key, it.remoteTitle) }

/**
 * Records available feed shelves and their contents before surface-specific visibility and order.
 *
 * Built from [homeSectionEntries], the same source used by Home. Hidden shelves stay in the catalog
 * so they can be re-enabled; Home and Android Auto apply their own layout preferences to this data.
 */
fun homeContentSnapshot(
    uiState: HomeUiState,
    quickPicksLabel: String,
    reservedTitles: Set<String>,
    /** The app's own library collections, listed first in the "From your library" shelf. */
    libraryCollections: List<HomeSnapshotItem> = emptyList(),
): List<HomeSnapshotSection> {
    val entries = homeSectionEntries(uiState, quickPicksLabel, reservedTitles)
    return entries.mapNotNull { entry ->
        if (entry.key == HomeSectionKeys.SIMILAR_RECOMMENDATIONS) {
            val children = uiState.similarRecommendations.mapNotNull recommendation@{ recommendation ->
                val seed = recommendation.title.toSnapshotItem() ?: return@recommendation null
                val recommendationItems = recommendation.items.mapNotNull(YTItem::toSnapshotItem)
                if (recommendationItems.isEmpty()) null else HomeSnapshotSection(
                    key = "${entry.key}/${seed.type.name}/${seed.id}",
                    title = "Similar to ${recommendation.title.title}",
                    items = recommendationItems,
                )
            }
            if (children.isEmpty()) null else HomeSnapshotSection(
                key = entry.key,
                title = entry.remoteTitle,
                items = emptyList(),
                children = children,
            )
        } else {
            val items =
                if (entry.remoteSection?.isFromYourLibraryShelf() == true) {
                    // A playlist saved in the app is listed once, under its library entry, rather
                    // than again as the online copy YouTube Music puts on the shelf.
                    val libraryTitles =
                        libraryCollections
                            .filter { it.type == HomeSnapshotItemType.LOCAL_PLAYLIST }
                            .mapTo(HashSet()) { it.title.normalizedShelfTitle() }
                    libraryCollections +
                        uiState.sectionItems(entry).filterNot { item ->
                            item.type == HomeSnapshotItemType.ONLINE_PLAYLIST &&
                                item.title.normalizedShelfTitle() in libraryTitles
                        }
                } else {
                    uiState.sectionItems(entry)
                }
            // A shelf with nothing the car can address opens onto an empty list.
            if (items.isEmpty()) null else HomeSnapshotSection(entry.key, entry.remoteTitle, items)
        }
    }
}

/**
 * The "Top mixes for you" shelf as Android Auto replays it: one playable entry per mix.
 *
 * The mixes come from the AI mix generator, not from the Home feed, so Home adds the shelf itself
 * whenever mixes exist. Recording them here applies the same rule to the car: no mixes, no shelf,
 * and a mix plays the songs it holds on the phone. Only what the car needs is kept per song (it
 * plays a mix as a whole and shows the artwork of its first song), because the snapshot is stored
 * with the app's preferences.
 *
 * @return null when there is no mix with songs, so the shelf is absent from the snapshot.
 */
fun topMixesSnapshotSection(mixes: List<LibraryTopMix>): HomeSnapshotSection? {
    val children =
        mixes.mapNotNull { mix ->
            val songs =
                mix.tracks.distinctBy { it.id }.mapIndexed { index, track ->
                    HomeSnapshotItem(
                        type = HomeSnapshotItemType.LOCAL_SONG,
                        id = track.id,
                        title = track.title,
                        thumbnailUrl = track.thumbnailUrl.takeIf { index == 0 },
                    )
                }
            if (songs.isEmpty()) {
                null
            } else {
                HomeSnapshotSection(
                    key = "${HomeSectionKeys.LIBRARY_TOP_MIXES}/${mix.id}",
                    title = mix.title,
                    items = songs,
                )
            }
        }
    if (children.isEmpty()) return null
    return HomeSnapshotSection(
        key = HomeSectionKeys.LIBRARY_TOP_MIXES,
        title = null,
        items = emptyList(),
        children = children,
    )
}

private fun HomeUiState.sectionItems(entry: HomeSectionEntry): List<HomeSnapshotItem> =
    when (entry.key) {
        HomeSectionKeys.QUICK_PICKS ->
            if (quickPicksMode == QuickPicks.QUICK_PICKS) {
                remoteQuickPicks?.items.orEmpty().mapNotNull(YTItem::toSnapshotItem)
            } else {
                quickPicks.mapNotNull(LocalItem::toSnapshotItem)
            }

        HomeSectionKeys.SPEED_DIAL -> speedDialItems.mapNotNull(LocalItem::toSnapshotItem)
        HomeSectionKeys.KEEP_LISTENING -> keepListening.mapNotNull(LocalItem::toSnapshotItem)
        HomeSectionKeys.ACCOUNT_PLAYLISTS -> accountPlaylists.mapNotNull(YTItem::toSnapshotItem)
        HomeSectionKeys.FORGOTTEN_FAVORITES -> forgottenFavorites.mapNotNull(LocalItem::toSnapshotItem)
        else -> entry.remoteSection?.items.orEmpty().mapNotNull(YTItem::toSnapshotItem)
    }.distinctBy { it.type to it.id }

private fun LocalItem.toSnapshotItem(): HomeSnapshotItem? =
    when (this) {
        is Song ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.LOCAL_SONG,
                id = id,
                title = title,
                subtitle = artists.joinToString { it.name }.takeIf(String::isNotBlank),
                thumbnailUrl = thumbnailUrl,
            )

        is Album ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.LOCAL_ALBUM,
                id = id,
                title = title,
                subtitle = artists.joinToString { it.name }.takeIf(String::isNotBlank),
                thumbnailUrl = thumbnailUrl,
            )

        is Artist ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.LOCAL_ARTIST,
                id = id,
                title = title,
                thumbnailUrl = thumbnailUrl,
            )

        is Playlist ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.LOCAL_PLAYLIST,
                id = id,
                title = title,
                thumbnailUrl = thumbnails.firstOrNull(),
            )

        else -> null
    }

private fun YTItem.toSnapshotItem(): HomeSnapshotItem? =
    when (this) {
        is SongItem ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.ONLINE_SONG,
                id = id,
                title = title,
                subtitle = artists.joinToString { it.name }.takeIf(String::isNotBlank),
                thumbnailUrl = thumbnail,
            )

        is AlbumItem ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.ONLINE_ALBUM,
                id = browseId,
                title = title,
                subtitle = artists?.joinToString { it.name }?.takeIf(String::isNotBlank),
                thumbnailUrl = thumbnail,
            )

        is ArtistItem ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.ONLINE_ARTIST,
                id = id,
                title = title,
                subtitle = subscriberCountText,
                thumbnailUrl = thumbnail,
            )

        is PlaylistItem ->
            HomeSnapshotItem(
                type = HomeSnapshotItemType.ONLINE_PLAYLIST,
                id = id,
                title = title,
                subtitle = songCountText ?: author?.name,
                thumbnailUrl = thumbnail,
                playEndpoint = playEndpoint,
            )

        // Podcasts and episodes have no destination in the car browse tree, so listing them would
        // only produce rows that open onto nothing.
        else -> null
    }

private fun builtIn(key: String) =
    HomeSectionEntry(
        key = key,
        titleRes = homeSectionTitleRes(key),
        remoteTitle = null,
        remoteSection = null,
    )
