/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.HomeSectionCatalogKey
import moe.rukamori.archivetune.constants.HomeSectionDescriptor
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.deserializeHomeSectionCatalog
import moe.rukamori.archivetune.constants.serializeHomeSectionCatalog
import moe.rukamori.archivetune.home.HomeContentSnapshotKey
import moe.rukamori.archivetune.home.deserializeHomeContentSnapshot
import moe.rukamori.archivetune.home.loadRemoteHomeSectionCatalog
import moe.rukamori.archivetune.home.reservedHomeSectionTitles
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject

data class HomeLayoutState(
    val sections: List<HomeSectionDescriptor>,
    val isLoading: Boolean,
)

/**
 * Backs the Home layout editor, which is reachable both from Settings and from the Android Auto
 * "Customize content" screen.
 *
 * The Home feed publishes its shelves to [HomeSectionCatalogKey] while it is on screen, but the
 * editor has to work before the Home tab has ever been opened in this install — otherwise it lists
 * only the built-in shelves and none of the YouTube Music ones ("Mixed for you", "Albums for you",
 * …). It refreshes the complete paginated feed whenever the editor is created, which also updates
 * the car browse tree without requiring the Home screen to be opened or scrolled first.
 */
@HiltViewModel
class HomeLayoutViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ViewModel() {
        private val isLoading = MutableStateFlow(false)

        val state: StateFlow<HomeLayoutState> =
            combine(
                context.dataStore.data.map { deserializeHomeSectionCatalog(it[HomeSectionCatalogKey]) },
                isLoading,
            ) { catalog, loading ->
                HomeLayoutState(sections = catalog, isLoading = loading)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = HomeLayoutState(sections = emptyList(), isLoading = true),
            )

        init {
            // Always refresh: the stored catalog can be stale or partial (the Home feed publishes
            // only what it had loaded at the time), and a shelf missing here is a shelf the user
            // cannot hide or reorder in the car.
            hydrateRemoteSections()
        }

        fun refresh() = hydrateRemoteSections()

        private fun hydrateRemoteSections() {
            if (isLoading.value) return
            viewModelScope.launch {
                val preferences = context.dataStore.data.first()
                // The Home feed publishes what it actually drew. Once it has, that is the definition
                // of which shelves exist, and refetching here would re-add shelves it left out.
                if (deserializeHomeContentSnapshot(preferences[HomeContentSnapshotKey]).isNotEmpty()) {
                    isLoading.value = false
                    return@launch
                }
                val current = deserializeHomeSectionCatalog(preferences[HomeSectionCatalogKey])

                isLoading.value = true
                try {
                    val remote = withContext(Dispatchers.IO) { fetchRemoteHomeSections() } ?: return@launch
                    context.dataStore.edit {
                        it[HomeSectionCatalogKey] = serializeHomeSectionCatalog(mergeCatalog(current, remote))
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    reportException(error)
                } finally {
                    isLoading.value = false
                }
            }
        }

        /**
         * The home feed is paginated: the first response only carries the shelves above the fold,
         * so "From Community", "Long listens" and friends would never appear in the editor without
         * walking the bounded continuation chain.
         */
        private suspend fun fetchRemoteHomeSections(): List<HomeSectionDescriptor>? =
            loadRemoteHomeSectionCatalog(
                quickPicksLabel = context.getString(R.string.quick_picks),
                reservedTitles = reservedHomeSectionTitles(context::getString),
                loadInitialPage = { YouTube.home().getOrNull() },
                loadContinuation = { continuation -> YouTube.home(continuation).getOrNull() },
            )

        /** Keeps built-ins while replacing the remote snapshot with the current feed. */
        private fun mergeCatalog(
            current: List<HomeSectionDescriptor>,
            remote: List<HomeSectionDescriptor>,
        ): List<HomeSectionDescriptor> {
            val builtIns = current.filterNot { HomeSectionKeys.isRemote(it.key) }
            return builtIns + remote
        }
    }
