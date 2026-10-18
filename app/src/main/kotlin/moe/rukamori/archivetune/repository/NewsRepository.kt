/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.repository

import moe.rukamori.archivetune.models.NewsItem
import javax.inject.Inject
import javax.inject.Singleton

/**
 * MaxTune has no remote news feed. The repository answers locally so no request
 * is made to the upstream ArchiveTune news source.
 */
@Singleton
class NewsRepository
    @Inject
    constructor() {
        @Volatile private var metadataCache: List<NewsItem>? = null

        suspend fun fetchNews(): List<NewsItem> {
            val items = emptyList<NewsItem>()
            metadataCache = items
            return items
        }

        suspend fun fetchNewsContent(id: String): String = ""

        fun getCachedItem(id: String): NewsItem? = metadataCache?.find { it.id == id }
    }
