/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.aicontentfilter.FilterAiContentUseCase
import moe.rukamori.archivetune.aicontentfilter.LoadAiContentFilterPolicyUseCase
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.extensions.filterBlockedArtists
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.pages.BrowseResult
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject

@HiltViewModel
class YouTubeBrowseViewModel
    @Inject
    constructor(
        @ApplicationContext val context: Context,
        private val database: MusicDatabase,
        savedStateHandle: SavedStateHandle,
        private val loadAiContentFilterPolicy: LoadAiContentFilterPolicyUseCase,
        private val filterAiContent: FilterAiContentUseCase,
    ) : ViewModel() {
        private val browseId = savedStateHandle.get<String>("browseId")!!
        private val params = savedStateHandle.get<String>("params")

        val result = MutableStateFlow<BrowseResult?>(null)
        val isLoading = MutableStateFlow(false)
        val hasError = MutableStateFlow(false)

        init {
            load()
        }

        fun load() {
            if (isLoading.value) return
            isLoading.value = true
            hasError.value = false
            viewModelScope.launch {
                try {
                    withTimeout(30_000L) {
                        var browsed = fetch(params)
                        // Some shelves — notably "From your library" — advertise more-content params
                        // that a standalone browse rejects or answers empty. The original behaviour
                        // browsed without params, so retry that way before giving up.
                        if (browsed.items.isEmpty() && params != null) {
                            browsed = fetch(null)
                        }
                        result.value = browsed
                    }
                } catch (error: Exception) {
                    if (error is CancellationException && error !is TimeoutCancellationException) throw error
                    val recovered =
                        if (params != null) {
                            runCatching { withTimeout(30_000L) { fetch(null) } }.getOrNull()
                        } else {
                            null
                        }
                    if (recovered != null) {
                        result.value = recovered
                    } else {
                        hasError.value = true
                        reportException(error)
                    }
                } finally {
                    isLoading.value = false
                }
            }
        }

        /** Browses [browseId] with the given params and applies the user's content filters. */
        private suspend fun fetch(browseParams: String?): BrowseResult {
            val response = YouTube.browse(browseId, browseParams).getOrThrow()
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            val aiContentFilterPolicy = loadAiContentFilterPolicy()
            val contentFilteredResult =
                response
                    .filterExplicit(context.dataStore.get(HideExplicitKey, false))
                    .filterVideo(hideVideo)
                    .filterBlockedArtists(database.getBlockedArtistIds().toSet())
            return contentFilteredResult.copy(
                items =
                    contentFilteredResult.items.mapNotNull { section ->
                        section
                            .copy(items = filterAiContent(section.items, aiContentFilterPolicy))
                            .takeIf { filteredSection -> filteredSection.items.isNotEmpty() }
                    },
            )
        }
    }
