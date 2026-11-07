/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.common.collect.ImmutableList
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DownloadedSongSortChainKey
import moe.rukamori.archivetune.constants.StoredSongSortType
import moe.rukamori.archivetune.downloads.DownloadEntryUiModel
import moe.rukamori.archivetune.downloads.DownloadLibraryUiModel
import moe.rukamori.archivetune.downloads.DownloadMediaType
import moe.rukamori.archivetune.downloads.DownloadSectionUiModel
import moe.rukamori.archivetune.downloads.ManageDownloadsUseCase
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.utils.NotPlayedSortValue
import moe.rukamori.archivetune.utils.StoredSongSortKey
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
import moe.rukamori.archivetune.utils.toComparator
import moe.rukamori.archivetune.utils.toStoredSongSortChain
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

enum class DownloadLibraryTab {
    DOWNLOADED,
    PROGRESS,
}

sealed interface DownloadLibraryScreenState {
    val pendingRemoval: DownloadRemovalConfirmation?

    data class Loading(
        val selectedTab: DownloadLibraryTab,
        val query: String,
        val isSearchActive: Boolean,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
    ) : DownloadLibraryScreenState

    data class Success(
        val selectedTab: DownloadLibraryTab,
        val library: DownloadLibraryUiModel,
        val query: String,
        val isSearchActive: Boolean,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
        /** Ids of the Downloaded-tab entries currently selected; empty outside selection mode. */
        val selectedEntryIds: Set<String> = emptySet(),
    ) : DownloadLibraryScreenState

    data class Empty(
        val selectedTab: DownloadLibraryTab,
        val query: String,
        val isSearchActive: Boolean,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
    ) : DownloadLibraryScreenState

    data class Error(
        val selectedTab: DownloadLibraryTab,
        @StringRes val messageRes: Int,
        val query: String,
        val isSearchActive: Boolean,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
    ) : DownloadLibraryScreenState
}

@Immutable
sealed interface DownloadRemovalConfirmation {
    data class Entry(
        val entry: DownloadEntryUiModel,
    ) : DownloadRemovalConfirmation

    data class Section(
        val section: DownloadSectionUiModel,
    ) : DownloadRemovalConfirmation

    data class Selection(
        val entries: List<DownloadEntryUiModel>,
    ) : DownloadRemovalConfirmation
}


sealed interface DownloadLibraryEvent {
    data class Message(
        @StringRes val messageRes: Int,
    ) : DownloadLibraryEvent

    data class Navigate(
        val route: String,
    ) : DownloadLibraryEvent

    data class PlaySong(
        val metadata: MediaMetadata,
        val queue: ImmutableList<MediaMetadata>,
        val startIndex: Int,
    ) : DownloadLibraryEvent
}

@HiltViewModel
class DownloadLibraryViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        savedStateHandle: SavedStateHandle,
        private val manageDownloads: ManageDownloadsUseCase,
    ) : ViewModel() {
        private val selectedTab =
            MutableStateFlow(
                if (savedStateHandle.get<String>("tab") == PROGRESS_TAB_ARGUMENT) {
                    DownloadLibraryTab.PROGRESS
                } else {
                    DownloadLibraryTab.DOWNLOADED
                },
            )
        private val query = MutableStateFlow("")
        private val isSearchActive = MutableStateFlow(false)
        private val pendingRemoval = MutableStateFlow<DownloadRemovalConfirmation?>(null)
        private val selectedEntryIds = MutableStateFlow<Set<String>>(emptySet())
        private val sortChain =
            context.dataStore.data
                .map { preferences -> preferences[DownloadedSongSortChainKey].toStoredSongSortChain() }
                .distinctUntilChanged()
        private val actionJobs = ConcurrentHashMap<String, Job>()
        private val eventChannel = Channel<DownloadLibraryEvent>(Channel.BUFFERED)
        val events = eventChannel.receiveAsFlow()

        private val viewInputs =
            combine(
                query,
                isSearchActive,
                pendingRemoval,
                sortChain,
                selectedEntryIds,
            ) { currentQuery, searchActive, removalConfirmation, chain, selectedIds ->
                ViewInputs(currentQuery, searchActive, removalConfirmation, chain, selectedIds)
            }

        val screenState =
            combine(
                manageDownloads
                    .observe()
                    .map<DownloadLibraryUiModel, DownloadLibraryResult> { DownloadLibraryResult.Data(it) }
                    .catch {
                        emit(DownloadLibraryResult.Failure)
                    },
                selectedTab,
                viewInputs,
            ) { result, tab, inputs ->
                when (result) {
                    is DownloadLibraryResult.Data -> {
                        if (result.library.isEmpty) {
                            DownloadLibraryScreenState.Empty(
                                selectedTab = tab,
                                query = inputs.query,
                                isSearchActive = inputs.isSearchActive,
                                pendingRemoval = inputs.pendingRemoval,
                            )
                        } else {
                            val library =
                                result.library
                                    .filteredBy(inputs.query)
                                    .sortedBy(inputs.sortChain)
                            val visibleIds =
                                library.downloadedSections
                                    .flatMap { section -> section.entries }
                                    .mapTo(mutableSetOf()) { entry -> entry.id }
                            DownloadLibraryScreenState.Success(
                                selectedTab = tab,
                                library = library,
                                query = inputs.query,
                                isSearchActive = inputs.isSearchActive,
                                pendingRemoval = inputs.pendingRemoval,
                                selectedEntryIds =
                                    if (tab == DownloadLibraryTab.DOWNLOADED) {
                                        inputs.selectedEntryIds.intersect(visibleIds)
                                    } else {
                                        emptySet()
                                    },
                            )
                        }
                    }

                    DownloadLibraryResult.Failure -> {
                        DownloadLibraryScreenState.Error(
                            selectedTab = tab,
                            messageRes = R.string.downloads_load_failed,
                            query = inputs.query,
                            isSearchActive = inputs.isSearchActive,
                            pendingRemoval = inputs.pendingRemoval,
                        )
                    }
                }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue =
                    DownloadLibraryScreenState.Loading(
                        selectedTab = selectedTab.value,
                        query = "",
                        isSearchActive = false,
                    ),
            )

        /**
         * The chained sort is only meant to last while this screen is open. [onCleared] runs when the
         * screen is closed for good (not on rotation or while another screen is on top), so the chain
         * goes back to the default for the next visit. [viewModelScope] is already cancelled by then,
         * hence the standalone scope.
         */
        override fun onCleared() {
            val dataStore = context.dataStore
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    dataStore.edit { preferences -> preferences.remove(DownloadedSongSortChainKey) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                }
            }
            super.onCleared()
        }

        fun selectTab(tab: DownloadLibraryTab) {
            if (selectedTab.value != tab) selectedEntryIds.value = emptySet()
            selectedTab.value = tab
        }

        /** Adds or removes a Downloaded-tab entry from the selection; selecting the first one enters selection mode. */
        fun toggleSelection(entry: DownloadEntryUiModel) {
            val current = currentSelectedIds()
            selectedEntryIds.value = if (entry.id in current) current - entry.id else current + entry.id
        }

        /** Selects every visible Downloaded-tab entry, or clears the selection when all are already selected. */
        fun toggleSelectAll() {
            val visibleIds = currentDownloadedEntries().mapTo(mutableSetOf()) { entry -> entry.id }
            selectedEntryIds.value = if (currentSelectedIds().containsAll(visibleIds)) emptySet() else visibleIds
        }

        fun clearSelection() {
            selectedEntryIds.value = emptySet()
        }

        fun requestRemoveSelected() {
            val selectedIds = currentSelectedIds()
            val entries = currentDownloadedEntries().filter { entry -> entry.id in selectedIds }
            if (entries.isEmpty()) return
            pendingRemoval.value = DownloadRemovalConfirmation.Selection(entries)
        }

        private fun currentSelectedIds(): Set<String> =
            (screenState.value as? DownloadLibraryScreenState.Success)?.selectedEntryIds.orEmpty()

        private fun currentDownloadedEntries(): List<DownloadEntryUiModel> {
            val state = screenState.value as? DownloadLibraryScreenState.Success ?: return emptyList()
            if (state.selectedTab != DownloadLibraryTab.DOWNLOADED) return emptyList()
            return state.library.downloadedSections.flatMap { section -> section.entries }
        }

        fun activateSearch() {
            isSearchActive.value = true
        }

        fun closeSearch() {
            query.value = ""
            isSearchActive.value = false
        }

        fun submitSearch() {
            isSearchActive.value = false
        }

        fun updateQuery(value: String) {
            query.value = value
        }

        fun clearQuery() {
            query.value = ""
        }

        fun open(entry: DownloadEntryUiModel) {
            val event =
                entry.destinationRoute?.let { DownloadLibraryEvent.Navigate(it) }
                    ?: createPlaySongEvent(entry)
                    ?: return
            eventChannel.trySend(event)
        }

        private fun createPlaySongEvent(entry: DownloadEntryUiModel): DownloadLibraryEvent.PlaySong? {
            val selectedMetadata = entry.playbackMetadata ?: return null
            val downloadedSongQueue = currentDownloadedSongQueue()
            val startIndex = downloadedSongQueue.indexOfFirst { metadata -> metadata.id == selectedMetadata.id }

            return if (startIndex >= 0) {
                DownloadLibraryEvent.PlaySong(
                    metadata = selectedMetadata,
                    queue = downloadedSongQueue,
                    startIndex = startIndex,
                )
            } else {
                DownloadLibraryEvent.PlaySong(
                    metadata = selectedMetadata,
                    queue = ImmutableList.of(selectedMetadata),
                    startIndex = 0,
                )
            }
        }

        private fun currentDownloadedSongQueue(): ImmutableList<MediaMetadata> {
            val state = screenState.value as? DownloadLibraryScreenState.Success ?: return ImmutableList.of()
            if (state.selectedTab != DownloadLibraryTab.DOWNLOADED) return ImmutableList.of()

            val metadata =
                state.library.downloadedSections
                    .firstOrNull { section -> section.mediaType == DownloadMediaType.SONG }
                    ?.entries
                    .orEmpty()
                    .mapNotNull { entry -> entry.playbackMetadata }
            return ImmutableList.copyOf(metadata)
        }

        fun pause(entry: DownloadEntryUiModel) = runAction(entry.id) { manageDownloads.pause(entry.songIds) }

        fun resume(entry: DownloadEntryUiModel) = runAction(entry.id) { manageDownloads.resume(entry.songIds) }

        fun remove(entry: DownloadEntryUiModel) = runAction(entry.id) { manageDownloads.remove(entry.songIds) }

        fun pause(section: DownloadSectionUiModel) = runAction("section:${section.mediaType}") { manageDownloads.pause(section.songIds) }

        fun resume(section: DownloadSectionUiModel) = runAction("section:${section.mediaType}") { manageDownloads.resume(section.songIds) }

        fun remove(section: DownloadSectionUiModel) = runAction("section:${section.mediaType}") { manageDownloads.remove(section.songIds) }

        fun pauseRestoredQueue() = runRestoredQueueAction { manageDownloads.pauseRestoredQueue() }

        fun resumeRestoredQueue() = runRestoredQueueAction { manageDownloads.resumeRestoredQueue() }

        private fun runRestoredQueueAction(action: suspend () -> Unit) {
            actionJobs.remove(RESTORED_QUEUE_ACTION_KEY)?.cancel()
            // Stays on the main thread: resuming starts the download service in the foreground.
            val job =
                viewModelScope.launch {
                    try {
                        action()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                        eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                    }
                }
            actionJobs[RESTORED_QUEUE_ACTION_KEY] = job
            job.invokeOnCompletion { actionJobs.remove(RESTORED_QUEUE_ACTION_KEY, job) }
        }

        fun requestRemove(entry: DownloadEntryUiModel) {
            pendingRemoval.value = DownloadRemovalConfirmation.Entry(entry)
        }

        fun requestRemove(section: DownloadSectionUiModel) {
            pendingRemoval.value = DownloadRemovalConfirmation.Section(section)
        }

        fun dismissRemoveConfirmation() {
            pendingRemoval.value = null
        }

        fun confirmRemove() {
            val confirmation = pendingRemoval.value ?: return
            pendingRemoval.value = null
            when (confirmation) {
                is DownloadRemovalConfirmation.Entry -> remove(confirmation.entry)
                is DownloadRemovalConfirmation.Section -> remove(confirmation.section)
                is DownloadRemovalConfirmation.Selection -> {
                    selectedEntryIds.value = emptySet()
                    val songIds = confirmation.entries.flatMap(DownloadEntryUiModel::songIds).distinct()
                    runAction(SELECTION_ACTION_KEY) { manageDownloads.remove(songIds) }
                }
            }
        }

        private fun runAction(
            key: String,
            action: () -> Unit,
        ) {
            actionJobs.remove(key)?.cancel()
            val job =
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching(action)
                        .onFailure {
                            eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                        }
                }
            actionJobs[key] = job
            job.invokeOnCompletion { actionJobs.remove(key, job) }
        }

        private sealed interface DownloadLibraryResult {
            data class Data(
                val library: DownloadLibraryUiModel,
            ) : DownloadLibraryResult

            data object Failure : DownloadLibraryResult
        }

        private data class ViewInputs(
            val query: String,
            val isSearchActive: Boolean,
            val pendingRemoval: DownloadRemovalConfirmation?,
            val sortChain: List<StoredSongSortKey>,
            val selectedEntryIds: Set<String>,
        )

        /**
         * Sorts the Downloaded tab's entries (and their grouped children) by the chained criteria;
         * the In progress tab keeps queue order.
         */
        private fun DownloadLibraryUiModel.sortedBy(chain: List<StoredSongSortKey>): DownloadLibraryUiModel {
            val comparator =
                chain.toComparator(
                    criterion = { type -> entryComparator(type) },
                    tieBreak = compareBy<DownloadEntryUiModel, String>(String.CASE_INSENSITIVE_ORDER) { it.title },
                )

            return copy(
                downloadedSections =
                    downloadedSections.map { section ->
                        section.copy(
                            entries =
                                section.entries
                                    .sortedWith(comparator)
                                    .map { entry ->
                                        if (entry.children.isEmpty()) {
                                            entry
                                        } else {
                                            entry.copy(children = entry.children.sortedWith(comparator))
                                        }
                                    },
                        )
                    },
            )
        }

        private fun DownloadLibraryUiModel.filteredBy(query: String): DownloadLibraryUiModel {
            val normalizedQuery = query.trim()
            if (normalizedQuery.isEmpty()) return this

            fun List<DownloadSectionUiModel>.filteredSections(): List<DownloadSectionUiModel> =
                mapNotNull { section ->
                    section.entries
                        .filter { entry ->
                            entry.title.contains(normalizedQuery, ignoreCase = true) ||
                                entry.supportingText.orEmpty().contains(normalizedQuery, ignoreCase = true)
                        }.takeIf { it.isNotEmpty() }
                        ?.let { entries -> section.copy(entries = entries) }
                }

            return copy(
                downloadedSections = downloadedSections.filteredSections(),
                progressSections = progressSections.filteredSections(),
            )
        }

        private fun entryComparator(type: StoredSongSortType): Comparator<DownloadEntryUiModel> =
            when (type) {
                StoredSongSortType.DATE_ADDED -> compareBy<DownloadEntryUiModel> { it.downloadedAtMs }
                StoredSongSortType.NAME ->
                    compareBy<DownloadEntryUiModel, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
                StoredSongSortType.ARTIST ->
                    compareBy<DownloadEntryUiModel, String>(String.CASE_INSENSITIVE_ORDER) { it.supportingText.orEmpty() }
                StoredSongSortType.PLAY_COUNT -> compareBy<DownloadEntryUiModel> { it.playCount }
                StoredSongSortType.PLAY_TIME -> compareBy<DownloadEntryUiModel> { it.playTimeMs }
                StoredSongSortType.AVERAGE_PLAYED ->
                    compareBy<DownloadEntryUiModel> { it.averagePlayedFraction ?: NotPlayedSortValue }
                StoredSongSortType.SIZE -> compareBy<DownloadEntryUiModel> { it.sizeBytes }
                StoredSongSortType.DURATION -> compareBy<DownloadEntryUiModel> { it.totalDurationSeconds }
                StoredSongSortType.BITRATE -> compareBy<DownloadEntryUiModel> { it.bitrate }
            }

        private companion object {
            const val PROGRESS_TAB_ARGUMENT = "progress"
            const val RESTORED_QUEUE_ACTION_KEY = "restored_queue"
            const val SELECTION_ACTION_KEY = "selection"
        }
    }
