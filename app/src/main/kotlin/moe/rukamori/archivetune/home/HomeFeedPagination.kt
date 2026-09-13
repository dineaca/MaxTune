/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import moe.rukamori.archivetune.constants.HomeSectionDescriptor
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.innertube.pages.HomePage

const val MAX_HOME_FEED_PAGES = 20

/**
 * Loads the bounded Home continuation chain independently of any UI scroll position.
 *
 * Repeated continuation tokens are rejected to avoid looping forever on a malformed response.
 */
suspend fun loadHomeFeedContinuations(
    initialPage: HomePage,
    maxPages: Int = MAX_HOME_FEED_PAGES,
    loadContinuation: suspend (String) -> HomePage?,
): HomePage {
    require(maxPages > 0) { "maxPages must be positive" }

    var mergedPage = initialPage
    var pagesLoaded = 1
    val requestedContinuations = HashSet<String>()

    while (pagesLoaded < maxPages) {
        val continuation = mergedPage.continuation ?: break
        if (!requestedContinuations.add(continuation)) break

        val nextPage = loadContinuation(continuation) ?: break
        if (nextPage.sections.isEmpty()) break
        mergedPage =
            mergedPage.copy(
                sections = mergedPage.sections + nextPage.sections,
                continuation = nextPage.continuation,
            )
        pagesLoaded++
    }

    return mergedPage
}

/**
 * Returns the current remote shelf catalog, or null when the initial Home request fails.
 *
 * @param reservedTitles labels the app already renders as built-in shelves; see
 * [reservedHomeSectionTitles]. A remote shelf repeating one of them is dropped so the layout editors
 * never list the same name twice.
 */
suspend fun loadRemoteHomeSectionCatalog(
    quickPicksLabel: String,
    reservedTitles: Set<String> = emptySet(),
    loadInitialPage: suspend () -> HomePage?,
    loadContinuation: suspend (String) -> HomePage?,
): List<HomeSectionDescriptor>? {
    val initialPage = loadInitialPage() ?: return null
    val page =
        loadHomeFeedContinuations(
            initialPage = initialPage,
            loadContinuation = loadContinuation,
        )
    val titles =
        page.sections
            .map { it.title }
            .filterNot { isDuplicateHomeShelfTitle(it, quickPicksLabel, reservedTitles) }
    return HomeSectionKeys.remoteKeys(titles).mapIndexed { index, key ->
        HomeSectionDescriptor(key = key, title = titles[index])
    }
}
