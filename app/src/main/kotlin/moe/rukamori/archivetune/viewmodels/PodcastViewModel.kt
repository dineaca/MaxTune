/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.common.collect.ImmutableList
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.podcast.LoadPodcastContinuationUseCase
import moe.rukamori.archivetune.podcast.LoadPodcastUseCase
import moe.rukamori.archivetune.podcast.PodcastAction
import moe.rukamori.archivetune.podcast.PodcastEvent
import moe.rukamori.archivetune.podcast.PodcastPlaybackRequest
import moe.rukamori.archivetune.podcast.PodcastRepository
import moe.rukamori.archivetune.podcast.PodcastScreenState
import moe.rukamori.archivetune.podcast.PodcastUiState
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject

@HiltViewModel
class PodcastViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val loadPodcast: LoadPodcastUseCase,
        private val loadPodcastContinuation: LoadPodcastContinuationUseCase,
        private val podcastRepository: PodcastRepository,
    ) : ViewModel() {
        private val browseId = Uri.decode(savedStateHandle.get<String>("browseId").orEmpty()).trim()
        private val _screenState = MutableStateFlow<PodcastScreenState>(PodcastScreenState.Loading)
        val screenState = _screenState.asStateFlow()
        private val eventChannel = Channel<PodcastEvent>(Channel.BUFFERED)
        val events = eventChannel.receiveAsFlow()
        private var continuation: String? = null
        private var loadJob: Job? = null
        private var paginationJob: Job? = null
        private var saveJob: Job? = null

        init {
            load()
        }

        fun onAction(action: PodcastAction) {
            when (action) {
                PodcastAction.Retry -> load()
                PodcastAction.LoadMore -> loadMore()
                PodcastAction.PlayAll -> playAll()
                PodcastAction.ToggleSaved -> toggleSaved()
                is PodcastAction.PlayEpisode -> playEpisode(action.episodeId)
            }
        }

        /**
         * Saves or removes the show in the YouTube Music library. The button flips immediately and
         * is rolled back with a message when YouTube rejects the change (e.g. while logged out).
         */
        private fun toggleSaved() {
            if (saveJob?.isActive == true) return
            val current = _screenState.value as? PodcastScreenState.Success ?: return
            val playlistId = current.uiState.playlistId ?: return
            val target = !current.uiState.isSaved
            updateSuccess { it.copy(isSaved = target, isSavingChange = true) }
            saveJob =
                viewModelScope.launch {
                    podcastRepository
                        .setSaved(playlistId, target)
                        .onSuccess { updateSuccess { it.copy(isSavingChange = false) } }
                        .onFailure { throwable ->
                            reportException(throwable)
                            updateSuccess { it.copy(isSaved = !target, isSavingChange = false) }
                            eventChannel.send(PodcastEvent.ShowMessage(R.string.error_unknown))
                        }
                }
        }

        private inline fun updateSuccess(transform: (PodcastUiState) -> PodcastUiState) {
            val latest = _screenState.value as? PodcastScreenState.Success ?: return
            _screenState.value = latest.copy(uiState = transform(latest.uiState))
        }

        private fun load() {
            paginationJob?.cancel()
            loadJob?.cancel()
            _screenState.value = PodcastScreenState.Loading
            loadJob =
                viewModelScope.launch {
                    loadPodcast(browseId)
                        .onSuccess { result ->
                            continuation = result.continuation
                            _screenState.value =
                                if (result.uiState.episodes.isEmpty()) {
                                    PodcastScreenState.Empty
                                } else {
                                    PodcastScreenState.Success(result.uiState)
                                }
                        }.onFailure { throwable ->
                            continuation = null
                            reportException(throwable)
                            _screenState.value = PodcastScreenState.Error(R.string.error_unknown)
                        }
                }
        }

        private fun loadMore() {
            if (paginationJob?.isActive == true) return
            val current = _screenState.value as? PodcastScreenState.Success ?: return
            val nextContinuation = continuation?.takeIf(String::isNotBlank) ?: return
            _screenState.value = current.copy(uiState = current.uiState.copy(isLoadingMore = true))
            paginationJob =
                viewModelScope.launch {
                    try {
                        loadPodcastContinuation(
                            continuation = nextContinuation,
                            podcastTitle = current.uiState.title,
                            podcastBrowseId = current.uiState.browseId,
                        ).onSuccess { result ->
                            val latest = _screenState.value as? PodcastScreenState.Success ?: return@onSuccess
                            val existingIds = latest.uiState.episodes.mapTo(HashSet()) { it.id }
                            val appended = result.episodes.filterNot { it.id in existingIds }
                            continuation = result.continuation
                            _screenState.value =
                                latest.copy(
                                    uiState =
                                        latest.uiState.copy(
                                            episodes = ImmutableList.copyOf(latest.uiState.episodes + appended),
                                            canLoadMore = !result.continuation.isNullOrBlank(),
                                        ),
                                )
                        }.onFailure { throwable ->
                            reportException(throwable)
                            eventChannel.send(PodcastEvent.ShowMessage(R.string.error_unknown))
                        }
                    } finally {
                        val latest = _screenState.value as? PodcastScreenState.Success
                        if (latest != null) {
                            _screenState.value = latest.copy(uiState = latest.uiState.copy(isLoadingMore = false))
                        }
                    }
                }
        }

        private fun playEpisode(episodeId: String) {
            val current = (_screenState.value as? PodcastScreenState.Success)?.uiState ?: return
            val startIndex = current.episodes.indexOfFirst { it.id == episodeId }
            if (startIndex < 0) return
            eventChannel.trySend(
                PodcastEvent.Play(
                    PodcastPlaybackRequest(
                        title = current.title,
                        items = ImmutableList.copyOf(current.episodes.map { it.playbackMetadata }),
                        startIndex = startIndex,
                    ),
                ),
            )
        }

        private fun playAll() {
            val current = (_screenState.value as? PodcastScreenState.Success)?.uiState ?: return
            if (current.episodes.isEmpty()) return
            eventChannel.trySend(
                PodcastEvent.Play(
                    PodcastPlaybackRequest(
                        title = current.title,
                        items = ImmutableList.copyOf(current.episodes.map { it.playbackMetadata }),
                        startIndex = 0,
                    ),
                ),
            )
        }
    }
