/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.offline.Download
import com.google.common.collect.ImmutableList
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.aicontentfilter.FilterAiContentUseCase
import moe.rukamori.archivetune.aicontentfilter.LoadAiContentFilterPolicyUseCase
import moe.rukamori.archivetune.aicontentfilter.ObserveAiContentFilterUseCase
import moe.rukamori.archivetune.auth.SwitchSavedYouTubeAccountUseCase
import moe.rukamori.archivetune.constants.AccountChannelHandleKey
import moe.rukamori.archivetune.constants.AccountEmailKey
import moe.rukamori.archivetune.constants.AccountNameKey
import moe.rukamori.archivetune.constants.DataSyncIdKey
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.constants.HomeSectionCatalogKey
import moe.rukamori.archivetune.constants.HomeSectionDescriptor
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.InnerTubeCookieKey
import moe.rukamori.archivetune.constants.LibraryShortcut
import moe.rukamori.archivetune.constants.MyTopFilter
import moe.rukamori.archivetune.constants.SongSortType
import moe.rukamori.archivetune.constants.serializeHomeSectionCatalog
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.constants.QuickPicksKey
import moe.rukamori.archivetune.constants.SpeedDialSongIdsKey
import moe.rukamori.archivetune.constants.YtmSyncKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.*
import moe.rukamori.archivetune.extensions.filterBlockedArtists
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.home.HomeAction
import moe.rukamori.archivetune.home.HomeContentSnapshotKey
import moe.rukamori.archivetune.home.HomeEvent
import moe.rukamori.archivetune.home.HomePresentationPreferences
import moe.rukamori.archivetune.home.HomeScreenState
import moe.rukamori.archivetune.home.HomeSnapshotSection
import moe.rukamori.archivetune.home.HomeUiState
import moe.rukamori.archivetune.home.LoadPersonalizedQuickPicksUseCase
import moe.rukamori.archivetune.home.ObserveHomePresentationPreferencesUseCase
import moe.rukamori.archivetune.home.homeContentSnapshot
import moe.rukamori.archivetune.home.reservedHomeSectionTitles
import moe.rukamori.archivetune.home.serializeHomeContentSnapshot
import moe.rukamori.archivetune.home.topMixesSnapshotSection
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.AccountChannel
import moe.rukamori.archivetune.innertube.models.EpisodeItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.PodcastItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.innertube.models.filterExplicit
import moe.rukamori.archivetune.innertube.models.filterVideo
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.innertube.utils.completed
import moe.rukamori.archivetune.innertube.utils.hasYouTubeLoginCookie
import moe.rukamori.archivetune.library.ObserveLibraryTopMixesUseCase
import moe.rukamori.archivetune.models.SimilarRecommendation
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.podcast.PodcastPlaybackRequest
import moe.rukamori.archivetune.utils.SavedAccount
import moe.rukamori.archivetune.utils.SpeedDialPinType
import moe.rukamori.archivetune.utils.SyncUtils
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.distinctAccountPlaylists
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.parseSpeedDialPins
import moe.rukamori.archivetune.utils.reportException
import moe.rukamori.archivetune.utils.toPlaybackAuthState
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

/** How long Home has to stay empty before Android Auto is told that it has no shelves. */
private const val EMPTY_HOME_SETTLE_MILLIS = 5_000L

/** SQLite's limit on bound variables: id lists are queried in chunks of this size. */
private const val SONGS_BY_ID_BATCH_SIZE = 900

sealed interface AccountChannelsState {
    data object Loading : AccountChannelsState

    data class Success(
        val channels: AccountChannelCollection,
    ) : AccountChannelsState

    data object Empty : AccountChannelsState

    data class Error(
        val message: String,
    ) : AccountChannelsState
}

@Immutable
data class AccountChannelCollection(
    val items: List<AccountChannelUiModel>,
)

@Immutable
data class AccountChannelUiModel(
    val name: String,
    val byline: String,
    val channelHandle: String,
    val thumbnailUrl: String?,
    val dataSyncId: String,
    val isSelected: Boolean,
)

private data class HomeLocalContent(
    val quickPicks: List<Song>,
    val speedDialItems: List<LocalItem>,
    val forgottenFavorites: List<Song>,
    val keepListening: List<LocalItem>,
)

private data class HomeRemoteContent(
    val homePage: HomePage?,
    val remoteQuickPicks: HomePage.Section?,
    val similarRecommendations: List<SimilarRecommendation>,
    val accountPlaylists: List<PlaylistItem>,
    val accountName: String,
    val accountImageUrl: String?,
)

private data class HomeContent(
    val local: HomeLocalContent,
    val remote: HomeRemoteContent,
    val selectedChip: HomePage.Chip?,
) {
    val hasContent: Boolean
        get() =
            local.quickPicks.isNotEmpty() ||
                local.speedDialItems.isNotEmpty() ||
                local.forgottenFavorites.isNotEmpty() ||
                local.keepListening.isNotEmpty() ||
                remote.remoteQuickPicks?.items?.isNotEmpty() == true ||
                remote.similarRecommendations.isNotEmpty() ||
                remote.accountPlaylists.isNotEmpty() ||
                remote.homePage?.sections?.any { it.items.isNotEmpty() } == true
}

private data class HomeStateInputs(
    val content: HomeContent,
    val preferences: HomePresentationPreferences,
    val isLoading: Boolean,
    val isInitialLoadComplete: Boolean,
    val loadError: Int?,
) {
    fun toScreenState(
        isRefreshing: Boolean,
        isLoadingMore: Boolean,
    ): HomeScreenState {
        if (!isInitialLoadComplete) {
            return HomeScreenState.Loading
        }

        if (!content.hasContent) {
            if (loadError != null) {
                return HomeScreenState.Error(loadError)
            }
            if (isLoading) {
                return HomeScreenState.Loading
            }
            return HomeScreenState.Empty
        }

        return HomeScreenState.Success(
            HomeUiState(
                quickPicks = ImmutableList.copyOf(content.local.quickPicks),
                speedDialItems = ImmutableList.copyOf(content.local.speedDialItems),
                forgottenFavorites = ImmutableList.copyOf(content.local.forgottenFavorites),
                keepListening = ImmutableList.copyOf(content.local.keepListening),
                similarRecommendations = ImmutableList.copyOf(content.remote.similarRecommendations),
                accountPlaylists = ImmutableList.copyOf(content.remote.accountPlaylists),
                homePage = content.remote.homePage,
                remoteQuickPicks = content.remote.remoteQuickPicks,
                selectedChip = content.selectedChip,
                accountName = content.remote.accountName,
                accountImageUrl = content.remote.accountImageUrl,
                quickPicksDisplayMode = preferences.quickPicksDisplayMode,
                quickPicksMode = preferences.quickPicksMode,
                showCategoryChips = preferences.showCategoryChips,
                showTonalBackdrop = preferences.showTonalBackdrop,
                isRefreshing = isRefreshing,
                isLoadingMore = isLoadingMore,
            ),
        )
    }
}

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val syncUtils: SyncUtils,
        private val switchSavedYouTubeAccount: SwitchSavedYouTubeAccountUseCase,
        observeHomePresentationPreferences: ObserveHomePresentationPreferencesUseCase,
        observeAiContentFilter: ObserveAiContentFilterUseCase,
        private val loadAiContentFilterPolicy: LoadAiContentFilterPolicyUseCase,
        private val filterAiContent: FilterAiContentUseCase,
        private val loadPersonalizedQuickPicksUseCase: LoadPersonalizedQuickPicksUseCase,
        private val downloadUtil: DownloadUtil,
        private val observeLibraryTopMixes: ObserveLibraryTopMixesUseCase,
    ) : ViewModel() {
        private val isRefreshing = MutableStateFlow(false)
        private val isLoading = MutableStateFlow(false)
        private val isInitialLoadComplete = MutableStateFlow(false)
        private val loadError = MutableStateFlow<Int?>(null)
        private val isLoadingMore = MutableStateFlow(false)
        private val homeLoadMutex = Mutex()

        private val quickPicksMode =
            context.dataStore.data
                .map {
                    it[QuickPicksKey].toEnum(QuickPicks.QUICK_PICKS)
                }.distinctUntilChanged()

        private val quickPicks = MutableStateFlow<List<Song>?>(null)
        private val speedDialItems = MutableStateFlow<List<LocalItem>>(emptyList())
        private val forgottenFavorites = MutableStateFlow<List<Song>?>(null)
        private val keepListening = MutableStateFlow<List<LocalItem>?>(null)
        private val similarRecommendations = MutableStateFlow<List<SimilarRecommendation>?>(null)
        private val accountPlaylists = MutableStateFlow<List<PlaylistItem>?>(null)
        private val homePage = MutableStateFlow<HomePage?>(null)
        private val remoteQuickPicks = MutableStateFlow<HomePage.Section?>(null)
        private val selectedChip = MutableStateFlow<HomePage.Chip?>(null)
        private val previousHomePage = MutableStateFlow<HomePage?>(null)
        private val previousRemoteQuickPicks = MutableStateFlow<HomePage.Section?>(null)
        private val accountRefreshGeneration = AtomicLong(0L)

        private val _allLocalItems = MutableStateFlow<List<LocalItem>>(emptyList())
        val allLocalItems: StateFlow<List<LocalItem>> = _allLocalItems.asStateFlow()
        private val _allYtItems = MutableStateFlow<List<YTItem>>(emptyList())
        val allYtItems: StateFlow<List<YTItem>> = _allYtItems.asStateFlow()
        private val eventChannel = Channel<HomeEvent>(Channel.BUFFERED)
        val events = eventChannel.receiveAsFlow()

        /**
         * Last Home feed scroll position, held here because this view model outlives the Home
         * composable: when the NavHost's saveable state restoration misses (state torn down, or the
         * restored index clamped against a not-yet-populated list), the screen falls back to this.
         */
        var homeScrollIndex: Int = 0
        var homeScrollOffset: Int = 0

        /** Key of the first visible feed item, so the position survives shelves shifting in the list. */
        var homeScrollKey: Any? = null

        private val _accountName = MutableStateFlow("")
        val accountName: StateFlow<String> = _accountName.asStateFlow()
        private val _accountImageUrl = MutableStateFlow<String?>(null)
        val accountImageUrl: StateFlow<String?> = _accountImageUrl.asStateFlow()
        private val _accountChannelsState = MutableStateFlow<AccountChannelsState>(AccountChannelsState.Empty)
        val accountChannelsState: StateFlow<AccountChannelsState> = _accountChannelsState.asStateFlow()

        private val presentationPreferences = observeHomePresentationPreferences()
        private val aiContentFilterSettings =
            observeAiContentFilter()
                .map { (settings, _) -> settings }
                .distinctUntilChanged()

        private val localContent =
            combine(
                quickPicks,
                speedDialItems,
                forgottenFavorites,
                keepListening,
            ) { quickPicks, speedDialItems, forgottenFavorites, keepListening ->
                HomeLocalContent(
                    quickPicks = quickPicks.orEmpty(),
                    speedDialItems = speedDialItems,
                    forgottenFavorites = forgottenFavorites.orEmpty(),
                    keepListening = keepListening.orEmpty(),
                )
            }

        private val remoteContent =
            combine(
                homePage,
                remoteQuickPicks,
                similarRecommendations,
                accountPlaylists,
                accountName,
            ) { homePage, remoteQuickPicks, similarRecommendations, accountPlaylists, accountName ->
                HomeRemoteContent(
                    homePage = homePage,
                    remoteQuickPicks = remoteQuickPicks,
                    similarRecommendations = similarRecommendations.orEmpty(),
                    accountPlaylists = accountPlaylists.orEmpty(),
                    accountName = accountName,
                    accountImageUrl = null,
                )
            }.combine(accountImageUrl) { content, accountImageUrl ->
                content.copy(accountImageUrl = accountImageUrl)
            }

        private val homeContent =
            combine(
                localContent,
                remoteContent,
                selectedChip,
            ) { localContent, remoteContent, selectedChip ->
                HomeContent(
                    local = localContent,
                    remote = remoteContent,
                    selectedChip = selectedChip,
                )
            }

        val screenState: StateFlow<HomeScreenState> =
            combine(
                homeContent,
                presentationPreferences,
                isLoading,
                isInitialLoadComplete,
                loadError,
            ) { content, preferences, isLoading, isInitialLoadComplete, loadError ->
                HomeStateInputs(
                    content = content,
                    preferences = preferences,
                    isLoading = isLoading,
                    isInitialLoadComplete = isInitialLoadComplete,
                    loadError = loadError,
                )
            }.combine(
                combine(isRefreshing, isLoadingMore) { isRefreshing, isLoadingMore ->
                    isRefreshing to isLoadingMore
                },
            ) { inputs, loadingState ->
                inputs.toScreenState(
                    isRefreshing = loadingState.first,
                    isLoadingMore = loadingState.second,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = HomeScreenState.Loading,
            )

        private var previousLoginState: Boolean? = null
        private var chipLoadJob: Job? = null

        private fun HomePage.extractQuickPicks(): Pair<HomePage, HomePage.Section?> {
            val quickPicksIndex =
                sections.indexOfFirst { section ->
                    section.title.equals(context.getString(R.string.quick_picks), ignoreCase = true) ||
                        section.title.contains("quick pick", ignoreCase = true)
                }
            if (quickPicksIndex < 0) return this to null

            return copy(sections = sections.toMutableList().apply { removeAt(quickPicksIndex) }) to sections[quickPicksIndex]
        }

        private suspend fun loadPersonalizedQuickPicks(): Boolean {
            if (quickPicksMode.first() != QuickPicks.QUICK_PICKS) return false
            val excludedSongIds = remoteQuickPicks.value?.items.orEmpty().mapTo(mutableSetOf(), YTItem::id)
            val songs =
                loadPersonalizedQuickPicksUseCase(excludedSongIds).getOrElse { throwable ->
                    if (throwable is CancellationException) throw throwable
                    reportException(throwable)
                    return false
                }
            if (songs.isEmpty()) return false

            remoteQuickPicks.value =
                HomePage.Section(
                    title = "",
                    label = null,
                    thumbnail = null,
                    endpoint = null,
                    items = songs,
                    numItemsPerColumn = 4,
                )
            return true
        }

        private fun List<Song>.toQuickPickSample(): List<Song> =
            filter { song -> !song.song.isPodcast && song.artists.none { it.blockedAt != null } }
                .distinctBy { it.id }
                .shuffled()
                .take(20)

        private fun List<Song>.hasSameSongIdsAs(other: List<Song>): Boolean {
            if (size != other.size) return false

            val ids = HashSet<String>(size)
            for (song in this) {
                ids += song.id
            }
            for (song in other) {
                if (!ids.remove(song.id)) return false
            }
            return ids.isEmpty()
        }

        private fun Flow<List<Song>>.distinctUntilSongIdsChanged(): Flow<List<Song>> =
            distinctUntilChanged { old, new -> old.hasSameSongIdsAs(new) }

        private fun updateAllLocalItems() {
            _allLocalItems.value =
                (quickPicks.value.orEmpty() + forgottenFavorites.value.orEmpty() + keepListening.value.orEmpty())
                    .filter { it is Song || it is Album }
        }

        /**
         * Mirrors the rendered feed into [HomeContentSnapshotKey] for the surfaces that cannot run
         * it themselves — the Android Auto browse tree and its layout editor.
         *
         * Only a fully loaded feed is published: writing while shelves are still arriving would
         * briefly tell the car that shelves the phone is about to draw do not exist, and a car
         * reading it at that moment would cache the gap.
         */
        /**
         * The app's library collections as the car sees them in "From your library": virtual
         * playlists the Android Auto tree resolves itself (see `MediaLibrarySessionCallback`).
         */
        /**
         * The enabled Library shortcuts in their configured order (Settings > Library items), then
         * every saved playlist of the library, so the car's shelf lists the whole library and stays
         * current when a shortcut is toggled or a playlist is added without waiting for a feed refresh.
         */
        private fun libraryCollectionSnapshotItems(): Flow<List<moe.rukamori.archivetune.home.HomeSnapshotItem>> {
            val likedMoreSongsOffered =
                combine(
                    context.dataStore.data
                        .map { it[moe.rukamori.archivetune.constants.LikedMoreSongsKey] == true }
                        .distinctUntilChanged(),
                    database.likedMoreSongsCount().distinctUntilChanged(),
                ) { enabled, count ->
                    moe.rukamori.archivetune.constants.isLikedMoreSongsOffered(enabled, count)
                }.distinctUntilChanged()
            val shortcuts =
                combine(context.dataStore.data, likedMoreSongsOffered) { preferences, offered ->
                    moe.rukamori.archivetune.constants.visibleLibraryShortcuts(
                        orderPreference = preferences[moe.rukamori.archivetune.constants.LibraryShortcutOrderKey],
                        hidden = preferences[moe.rukamori.archivetune.constants.LibraryShortcutHiddenKey].orEmpty(),
                        likedMoreSongsOffered = offered,
                    )
                }.distinctUntilChanged()
            val likedMoreAccountPlaylistId =
                context.dataStore.data
                    .map { it[moe.rukamori.archivetune.constants.LikedMorePlaylistBrowseIdKey] }
                    .distinctUntilChanged()
            val playlists =
                combine(
                    database.playlists(moe.rukamori.archivetune.constants.PlaylistSortType.CUSTOM, descending = false),
                    likedMoreSongsOffered,
                    likedMoreAccountPlaylistId,
                ) { list, offered, likedMoreBrowseId ->
                    list
                        .filter { playlist ->
                            // The account copy of "Liked more songs" goes with the Library item.
                            offered ||
                                !moe.rukamori.archivetune.constants.isLikedMoreAccountPlaylist(
                                    playlist.playlist.browseId,
                                    likedMoreBrowseId,
                                )
                        }.map { Triple(it.id, it.playlist.name, it.thumbnails.firstOrNull()) }
                }.distinctUntilChanged()
            return combine(shortcuts, playlists) { visibleShortcuts, savedPlaylists ->
                fun collection(
                    id: String,
                    titleRes: Int,
                ) = moe.rukamori.archivetune.home.HomeSnapshotItem(
                    type = moe.rukamori.archivetune.home.HomeSnapshotItemType.LOCAL_PLAYLIST,
                    id = id,
                    title = context.getString(titleRes),
                )
                buildList {
                    visibleShortcuts.forEach { shortcut ->
                        when (shortcut) {
                            moe.rukamori.archivetune.constants.LibraryShortcut.LIKED ->
                                add(collection(PlaylistEntity.LIKED_PLAYLIST_ID, R.string.liked_songs))
                            moe.rukamori.archivetune.constants.LibraryShortcut.LIKED_MORE ->
                                add(collection(PlaylistEntity.LIKED_MORE_PLAYLIST_ID, R.string.liked_more_songs))
                            moe.rukamori.archivetune.constants.LibraryShortcut.DOWNLOADED ->
                                add(collection(PlaylistEntity.DOWNLOADED_PLAYLIST_ID, R.string.downloaded_songs))
                            moe.rukamori.archivetune.constants.LibraryShortcut.CACHED ->
                                add(collection(PlaylistEntity.CACHED_PLAYLIST_ID, R.string.cached_songs))
                            moe.rukamori.archivetune.constants.LibraryShortcut.LOCAL ->
                                add(collection(PlaylistEntity.LOCAL_FILES_PLAYLIST_ID, R.string.local_songs))
                            // "Top songs" is a ranking computed on the Library page; the car tree has no
                            // playlist for it.
                            moe.rukamori.archivetune.constants.LibraryShortcut.MY_TOP -> Unit
                        }
                    }
                    savedPlaylists.forEach { (id, name, thumbnail) ->
                        add(
                            moe.rukamori.archivetune.home.HomeSnapshotItem(
                                type = moe.rukamori.archivetune.home.HomeSnapshotItemType.LOCAL_PLAYLIST,
                                id = id,
                                title = name,
                                thumbnailUrl = thumbnail,
                            ),
                        )
                    }
                }
            }
        }

        /**
         * The songs of the given Library items, in that order and without duplicates. Playing the
         * expanded "From your library" shelf queues them along with the shelf's playlists.
         */
        suspend fun libraryShortcutSongs(
            shortcuts: List<LibraryShortcut>,
            topSize: Int,
        ): List<androidx.media3.common.MediaItem> =
            withContext(Dispatchers.IO) {
                shortcuts
                    .flatMap { shortcut ->
                        try {
                            when (shortcut) {
                                LibraryShortcut.LIKED ->
                                    database.likedSongs(SongSortType.CREATE_DATE, descending = true).first()

                                LibraryShortcut.LIKED_MORE ->
                                    database.likedMoreSongs(SongSortType.CREATE_DATE, descending = true).first()

                                LibraryShortcut.DOWNLOADED -> {
                                    val downloadedIds =
                                        downloadUtil.downloads.value
                                            .filterValues { it.state == Download.STATE_COMPLETED }
                                            .keys
                                            .toList()
                                    songsByIds(downloadedIds)
                                }

                                LibraryShortcut.CACHED -> cachedOnlySongs()

                                LibraryShortcut.LOCAL -> database.localSongs().first()

                                LibraryShortcut.MY_TOP ->
                                    database
                                        .mostPlayedSongs(MyTopFilter.ALL_TIME.toTimeMillis(), limit = topSize)
                                        .first()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "Could not read the songs of library item %s", shortcut)
                            emptyList()
                        }
                    }.distinctBy { it.id }
                    .map { it.toMediaItem() }
            }

        private suspend fun songsByIds(ids: List<String>): List<Song> =
            ids.chunked(SONGS_BY_ID_BATCH_SIZE).flatMap { chunk -> database.getSongsByIds(chunk) }

        /** Songs held only in the playback cache, as the Cached songs screen lists them. */
        private suspend fun cachedOnlySongs(): List<Song> {
            val playerCacheIds = runCatching { downloadUtil.playerCache.keys.toSet() }.getOrDefault(emptySet())
            val downloadCacheIds = runCatching { downloadUtil.downloadCache.keys.toSet() }.getOrDefault(emptySet())
            val cacheOnlyIds = (playerCacheIds - downloadCacheIds).map(String::trim).filter(String::isNotBlank)
            if (cacheOnlyIds.isEmpty()) return emptyList()
            return songsByIds(cacheOnlyIds).filter { song ->
                val contentLength = song.format?.contentLength ?: return@filter false
                runCatching { downloadUtil.playerCache.isCached(song.id, 0, contentLength) }.getOrDefault(false)
            }
        }

        /**
         * Records what Home currently draws, for Android Auto to replay.
         *
         * An empty Home is recorded as well, as a snapshot without shelves. Leaving the previous
         * snapshot in place then (or none at all) made the car list shelves the phone does not have,
         * for example after logging out. While Home is loading or failed to load, nothing is known
         * about its shelves and the last record stays.
         */
        @OptIn(FlowPreview::class)
        private fun publishHomeContentSnapshot() {
            viewModelScope.launch(Dispatchers.IO) {
                val quickPicksLabel = context.getString(R.string.quick_picks)
                val reservedTitles = reservedHomeSectionTitles { res -> context.getString(res) }
                val drawnHome =
                    screenState
                        .transform<HomeScreenState, HomeUiState?> { state ->
                            if (state is HomeScreenState.Success) {
                                if (!state.uiState.isRefreshing) emit(state.uiState)
                            } else if (state is HomeScreenState.Empty) {
                                emit(null)
                            }
                        }
                        // Home is briefly empty between the end of a load and the arrival of shelves
                        // that load after it; only an empty Home that lasts is recorded.
                        .debounce { uiState -> if (uiState == null) EMPTY_HOME_SETTLE_MILLIS else 0L }
                val topMixes =
                    observeLibraryTopMixes().catch { throwable ->
                        if (throwable is CancellationException) throw throwable
                        reportException(throwable)
                        emit(emptyList())
                    }
                combine(drawnHome, libraryCollectionSnapshotItems(), topMixes) { uiState, libraryCollections, mixes ->
                    if (uiState == null) {
                        emptyList<HomeSnapshotSection>()
                    } else {
                        // Home lists "Top mixes for you" first, and only while there are mixes.
                        listOfNotNull(topMixesSnapshotSection(mixes)) +
                            homeContentSnapshot(
                                uiState = uiState,
                                quickPicksLabel = quickPicksLabel,
                                reservedTitles = reservedTitles,
                                libraryCollections = libraryCollections,
                            )
                    }
                }.distinctUntilChanged()
                    .collect { snapshot ->
                        runCatching {
                            val serialized = serializeHomeContentSnapshot(snapshot)
                            // The catalog keeps listing the shelves of the Home feed only, as before:
                            // Home adds "Top mixes for you" to them itself, and an empty catalog
                            // reads back as the built-in shelves.
                            val feedSections = snapshot.filterNot { it.key == HomeSectionKeys.LIBRARY_TOP_MIXES }
                            context.dataStore.edit { preferences ->
                                if (preferences[HomeContentSnapshotKey] != serialized) {
                                    preferences[HomeContentSnapshotKey] = serialized
                                }
                                if (feedSections.isNotEmpty()) {
                                    preferences[HomeSectionCatalogKey] =
                                        serializeHomeSectionCatalog(
                                            feedSections.map { HomeSectionDescriptor(it.key, it.title) },
                                        )
                                }
                            }
                        }.onFailure(::reportException)
                    }
            }
        }

        private fun updateAllYtItems() {
            _allYtItems.value =
                similarRecommendations.value?.flatMap { it.items }.orEmpty() +
                    remoteQuickPicks.value?.items.orEmpty() +
                    homePage.value?.sections?.flatMap { it.items }.orEmpty()
        }

        private suspend fun quickPicksWithFallback(primary: List<Song>): List<Song> {
            val primaryPicks = primary.toQuickPickSample()
            if (primaryPicks.isNotEmpty()) return primaryPicks

            val recentPicks = database.recentSongs(limit = 60).first().toQuickPickSample()
            if (recentPicks.isNotEmpty()) return recentPicks

            return database.allSongs().first().toQuickPickSample()
        }

        private fun lastListenQuickPicksFlow(): Flow<List<Song>> =
            database
                .lastEventSongId()
                .distinctUntilChanged()
                .flatMapLatest { lastSongId ->
                    flow {
                        if (!lastSongId.isNullOrBlank() && database.hasRelatedSongs(lastSongId)) {
                            val relatedSongs = database.getRelatedSongs(lastSongId).first().toQuickPickSample()
                            if (relatedSongs.isNotEmpty()) {
                                emit(relatedSongs)
                                return@flow
                            }
                        }

                        emitAll(
                            database
                                .quickPicks()
                                .distinctUntilSongIdsChanged()
                                .map { songs -> quickPicksWithFallback(songs) },
                        )
                    }
                }

        private fun observeQuickPicks() {
            viewModelScope.launch(Dispatchers.IO) {
                quickPicksMode
                    .flatMapLatest { mode ->
                        when (mode) {
                            QuickPicks.QUICK_PICKS -> {
                                flowOf<List<Song>?>(null)
                            }

                            QuickPicks.LAST_LISTEN -> {
                                lastListenQuickPicksFlow()
                            }

                            QuickPicks.DONT_SHOW -> {
                                flowOf(null)
                            }
                        }
                    }.catch { throwable ->
                        reportException(throwable)
                        emit(quickPicksWithFallback(emptyList()))
                    }.collect { picks ->
                        quickPicks.value = picks
                        updateAllLocalItems()
                    }
            }
        }

        private suspend fun refreshQuickPicks() {
            val picks =
                when (quickPicksMode.first()) {
                    QuickPicks.QUICK_PICKS -> {
                        null
                    }

                    QuickPicks.LAST_LISTEN -> {
                        lastListenQuickPicksFlow().first()
                    }

                    QuickPicks.DONT_SHOW -> {
                        null
                    }
                }
            quickPicks.value = picks
            updateAllLocalItems()
        }

        /**
         * @param rawPins the stored pins. The preference observer passes the value it just received:
         * reading it back through `dataStore.get` returns PreferenceStore's cached copy, which a
         * separate collector updates and which can still hold the value from before the change, so
         * a newly pinned item stayed missing until the next full Home reload.
         */
        private suspend fun loadSpeedDialItems(rawPins: String = context.dataStore.get(SpeedDialSongIdsKey, "")) {
            val pins = parseSpeedDialPins(rawPins)
            if (pins.isEmpty()) {
                speedDialItems.value = emptyList()
                return
            }
            val songIds = pins.filter { it.type == SpeedDialPinType.SONG }.map { it.id }
            val albumIds = pins.filter { it.type == SpeedDialPinType.ALBUM }.map { it.id }
            val artistIds = pins.filter { it.type == SpeedDialPinType.ARTIST }.map { it.id }
            val playlistIds = pins.filter { it.type == SpeedDialPinType.PLAYLIST }.map { it.id }

            val songsById = database.getSongsByIds(songIds).associateBy { it.id }
            val albumsById = albumIds.mapNotNull { id -> database.album(id).first() }.associateBy { it.id }
            val artistsById = artistIds.mapNotNull { id -> database.artist(id).first() }.associateBy { it.id }
            val playlistsById = playlistIds.mapNotNull { id -> database.getPlaylistById(id) }.associateBy { it.id }

            speedDialItems.value =
                pins
                    .mapNotNull { pin ->
                        when (pin.type.value) {
                            SpeedDialPinType.SONG.value -> songsById[pin.id]
                            SpeedDialPinType.ALBUM.value -> albumsById[pin.id]
                            SpeedDialPinType.ARTIST.value -> artistsById[pin.id]
                            SpeedDialPinType.PLAYLIST.value -> playlistsById[pin.id]
                            else -> null
                        }
                    }.filter { item ->
                        when (item) {
                            is Song -> item.artists.none { it.blockedAt != null }
                            is Album -> item.artists.none { it.blockedAt != null }
                            is Artist -> item.artist.blockedAt == null
                            else -> true
                        }
                    }
        }

        private suspend fun load() {
            homeLoadMutex.withLock {
                loadInternal()
            }
        }

        private suspend fun loadInternal() {
            isLoading.value = true
            loadError.value = null

            try {
                val aiContentFilterPolicy = loadAiContentFilterPolicy()
                supervisorScope {
                    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                    val hideVideo = context.dataStore.get(HideVideoKey, false)
                    val blockedArtistIds = database.getBlockedArtistIds().toSet()
                    val fromTimeStamp = System.currentTimeMillis() - 86400000 * 7 * 2

                    launch { loadSpeedDialItems() }
                    val personalizedQuickPicks = async { loadPersonalizedQuickPicks() }
                    launch {
                        forgottenFavorites.value =
                            database
                                .forgottenFavorites()
                                .first()
                                .filter { song -> !song.song.isPodcast && song.artists.none { it.blockedAt != null } }
                                .shuffled()
                                .take(20)
                    }

                    launch {
                        val keepListeningSongs =
                            database
                                .mostPlayedSongs(fromTimeStamp, limit = 15, offset = 5)
                                .first()
                                .filter { song -> !song.song.isPodcast && song.artists.none { it.blockedAt != null } }
                                .shuffled()
                                .take(10)
                        val keepListeningAlbums =
                            database
                                .mostPlayedAlbums(fromTimeStamp, limit = 8, offset = 2)
                                .first()
                                .filter { it.album.thumbnailUrl != null && it.artists.none { artist -> artist.blockedAt != null } }
                                .shuffled()
                                .take(5)
                        val keepListeningArtists =
                            database
                                .mostPlayedMusicArtists(fromTimeStamp)
                                .first()
                                .filter {
                                    it.artist.blockedAt == null &&
                                        it.artist.isYouTubeArtist &&
                                        it.artist.thumbnailUrl != null
                                }.shuffled()
                                .take(5)
                        keepListening.value = (keepListeningSongs + keepListeningAlbums + keepListeningArtists).shuffled()
                    }

                    launch {
                        val page =
                            YouTube.home().getOrElse { throwable ->
                                reportException(throwable)
                                loadError.value = R.string.error_unknown
                                return@launch
                            }
                        val filteredPage =
                            page.copy(
                                chips = page.chips,
                                sections =
                                    page.sections.map { section ->
                                        section.copy(
                                            items =
                                                filterAiContent(
                                                    section.items
                                                        .filterExplicit(hideExplicit)
                                                        .filterVideo(hideVideo)
                                                        .filterBlockedArtists(blockedArtistIds),
                                                    aiContentFilterPolicy,
                                                ),
                                        )
                                    },
                            )
                        val (pageWithoutQuickPicks, remoteQuickPicksFallback) = filteredPage.extractQuickPicks()
                        if (
                            quickPicksMode.first() == QuickPicks.QUICK_PICKS &&
                            !personalizedQuickPicks.await()
                        ) {
                            remoteQuickPicksFallback?.takeIf { it.items.isNotEmpty() }?.let { fallback ->
                                remoteQuickPicks.value = fallback
                            }
                        }
                        homePage.value = pageWithoutQuickPicks
                    }
                }

                updateAllLocalItems()

                viewModelScope.launch(Dispatchers.IO) {
                    loadSimilarRecommendations()
                }

                updateAllYtItems()

                isInitialLoadComplete.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportException(e)
                loadError.value = R.string.error_unknown
            } finally {
                isInitialLoadComplete.value = true
                isLoading.value = false
            }
        }

        private suspend fun loadSimilarRecommendations() {
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            val blockedArtistIds = database.getBlockedArtistIds().toSet()
            val aiContentFilterPolicy = loadAiContentFilterPolicy()
            val fromTimeStamp = System.currentTimeMillis() - 86400000 * 7 * 2

            val artistRecommendations =
                database
                    .mostPlayedMusicArtists(fromTimeStamp, limit = 10)
                    .first()
                    .filter { it.artist.blockedAt == null && it.artist.isYouTubeArtist }
                    .shuffled()
                    .take(3)
                    .mapNotNull {
                        val items = mutableListOf<YTItem>()
                        YouTube.artist(it.id).onSuccess { page ->
                            items +=
                                page.sections
                                    .getOrNull(page.sections.size - 2)
                                    ?.items
                                    .orEmpty()
                            items +=
                                page.sections
                                    .lastOrNull()
                                    ?.items
                                    .orEmpty()
                        }
                        SimilarRecommendation(
                            title = it,
                            items =
                                filterAiContent(
                                    items
                                        .filterExplicit(hideExplicit)
                                        .filterVideo(hideVideo)
                                        .filterBlockedArtists(blockedArtistIds),
                                    aiContentFilterPolicy,
                                ).shuffled()
                                    .ifEmpty { return@mapNotNull null },
                        )
                    }

            val songRecommendations =
                database
                    .mostPlayedSongs(fromTimeStamp, limit = 10)
                    .first()
                    .filter { !it.song.isPodcast && it.album != null }
                    .shuffled()
                    .take(2)
                    .mapNotNull { song ->
                        val endpoint =
                            YouTube.next(WatchEndpoint(videoId = song.id)).getOrNull()?.relatedEndpoint
                                ?: return@mapNotNull null
                        val page = YouTube.related(endpoint).getOrNull() ?: return@mapNotNull null
                        SimilarRecommendation(
                            title = song,
                            items =
                                filterAiContent(
                                    (
                                        page.songs.shuffled().take(8) +
                                            page.albums.shuffled().take(4) +
                                            page.artists.shuffled().take(4) +
                                            page.playlists.shuffled().take(4)
                                    ).filterExplicit(hideExplicit)
                                        .filterVideo(hideVideo)
                                        .filterBlockedArtists(blockedArtistIds),
                                    aiContentFilterPolicy,
                                ).shuffled()
                                    .ifEmpty { return@mapNotNull null },
                        )
                    }

            similarRecommendations.value = (artistRecommendations + songRecommendations).shuffled()

            updateAllYtItems()
        }

        private fun clearAccountData() {
            accountRefreshGeneration.incrementAndGet()
            _accountName.value = ""
            _accountImageUrl.value = null
            accountPlaylists.value = null
            _accountChannelsState.value = AccountChannelsState.Empty
        }

        private fun beginAccountRefresh(): Long = accountRefreshGeneration.incrementAndGet()

        private fun isCurrentAccountRefresh(refreshGeneration: Long): Boolean =
            accountRefreshGeneration.get() == refreshGeneration

        private fun prepareYouTubeAccount(cookie: String): Boolean =
            try {
                YouTube.cookie = cookie
                true
            } catch (e: Exception) {
                Timber.e(e, "Failed to set YouTube cookie")
                false
            }

        private suspend fun refreshAccountIdentity(refreshGeneration: Long) {
            if (!isCurrentAccountRefresh(refreshGeneration)) return
            _accountName.value = ""
            _accountImageUrl.value = null
            _accountChannelsState.value = AccountChannelsState.Loading

            try {
                YouTube
                    .accountInfo()
                    .onSuccess { info ->
                        if (!isCurrentAccountRefresh(refreshGeneration)) return@onSuccess
                        _accountName.value = info.name
                        _accountImageUrl.value = info.thumbnailUrl
                    }.onFailure { error ->
                        Timber.w(error, "Failed to fetch account info")
                    }

                YouTube
                    .accountChannels()
                    .onSuccess { channels ->
                        if (!isCurrentAccountRefresh(refreshGeneration)) return@onSuccess
                        _accountChannelsState.value = channels
                            .map { it.toUiModel() }
                            .takeIf { it.size > 1 }
                            ?.let { AccountChannelsState.Success(AccountChannelCollection(it)) }
                            ?: AccountChannelsState.Empty
                    }.onFailure { error ->
                        Timber.w(error, "Failed to fetch account channels")
                        reportException(error)
                        if (isCurrentAccountRefresh(refreshGeneration)) {
                            _accountChannelsState.value = AccountChannelsState.Error(error.message.orEmpty())
                        }
                    }
            } catch (e: CancellationException) {
                if (isCurrentAccountRefresh(refreshGeneration)) {
                    _accountChannelsState.value = AccountChannelsState.Empty
                }
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Exception fetching account info")
                reportException(e)
                if (isCurrentAccountRefresh(refreshGeneration)) {
                    _accountChannelsState.value = AccountChannelsState.Error(e.message.orEmpty())
                }
            }
        }

        private fun AccountChannel.toUiModel(): AccountChannelUiModel =
            AccountChannelUiModel(
                name = name,
                byline = byline.orEmpty(),
                channelHandle = channelHandle.orEmpty(),
                thumbnailUrl = thumbnailUrl,
                dataSyncId = dataSyncId,
                isSelected = isSelected,
            )

        private suspend fun refreshAccountPlaylistsInternal(refreshGeneration: Long) {
            try {
                YouTube
                    .library("FEmusic_liked_playlists")
                    .completed()
                    .onSuccess {
                        if (!isCurrentAccountRefresh(refreshGeneration)) return@onSuccess
                        val lists =
                            it.items
                                .filterIsInstance<PlaylistItem>()
                                .filterNot { playlist -> playlist.id == "SE" }
                                // One tile per playlist id (the account can list the same playlist
                                // under both id forms); distinct playlists sharing a name are all kept.
                                .distinctAccountPlaylists()
                        accountPlaylists.value = lists
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        Timber.w(error, "Failed to fetch account playlists")
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Exception fetching account playlists")
            }
        }

        private fun loadMoreYouTubeItems(continuation: String?) {
            if (continuation == null || isLoadingMore.value) return
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)

            viewModelScope.launch(Dispatchers.IO) {
                isLoadingMore.value = true
                try {
                    val blockedArtistIds = database.getBlockedArtistIds().toSet()
                    val aiContentFilterPolicy = loadAiContentFilterPolicy()
                    val nextSections = YouTube.home(continuation).getOrNull() ?: return@launch
                    val mergedSections = homePage.value?.sections.orEmpty() + nextSections.sections
                    val mergedPage =
                        nextSections.copy(
                            chips = homePage.value?.chips,
                            sections =
                                mergedSections.map { section ->
                                    section.copy(
                                        items =
                                            filterAiContent(
                                                section.items
                                                    .filterExplicit(hideExplicit)
                                                    .filterVideo(hideVideo)
                                                    .filterBlockedArtists(blockedArtistIds),
                                                aiContentFilterPolicy,
                                            ),
                                    )
                                },
                        )
                    val (pageWithoutQuickPicks, _) = mergedPage.extractQuickPicks()
                    homePage.value = pageWithoutQuickPicks
                    updateAllYtItems()
                } finally {
                    isLoadingMore.value = false
                }
            }
        }

        private fun toggleChip(chip: HomePage.Chip?) {
            chipLoadJob?.cancel()
            if (chip == null || chip == selectedChip.value && previousHomePage.value != null) {
                homePage.value = previousHomePage.value
                remoteQuickPicks.value = previousRemoteQuickPicks.value
                previousHomePage.value = null
                previousRemoteQuickPicks.value = null
                selectedChip.value = null
                updateAllYtItems()
                return
            }

            if (selectedChip.value == null) {
                previousHomePage.value = homePage.value
                previousRemoteQuickPicks.value = remoteQuickPicks.value
            }

            chipLoadJob =
                viewModelScope.launch(Dispatchers.IO) {
                    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
                    val hideVideo = context.dataStore.get(HideVideoKey, false)
                    val blockedArtistIds = database.getBlockedArtistIds().toSet()
                    val aiContentFilterPolicy = loadAiContentFilterPolicy()
                    val nextSections =
                        YouTube.home(params = chip?.endpoint?.params).getOrElse { throwable ->
                            if (throwable is CancellationException) throw throwable
                            reportException(throwable)
                            return@launch
                        }
                    val filteredPage =
                        nextSections.copy(
                            chips = homePage.value?.chips,
                            sections =
                                nextSections.sections.map { section ->
                                    section.copy(
                                        items =
                                            filterAiContent(
                                                section.items
                                                    .filterExplicit(hideExplicit)
                                                    .filterVideo(hideVideo)
                                                    .filterBlockedArtists(blockedArtistIds),
                                                aiContentFilterPolicy,
                                            ),
                                    )
                                },
                        )
                    val (pageWithoutQuickPicks, selectedQuickPicks) = filteredPage.extractQuickPicks()
                    remoteQuickPicks.value = selectedQuickPicks?.takeIf { it.items.isNotEmpty() }
                    homePage.value = pageWithoutQuickPicks
                    selectedChip.value = chip
                    updateAllYtItems()
                }
        }

        private fun openRemoteItem(itemId: String) {
            when (val item = _allYtItems.value.firstOrNull { it.id == itemId }) {
                is PodcastItem -> eventChannel.trySend(HomeEvent.OpenPodcast(item.browseId))
                is EpisodeItem -> {
                    eventChannel.trySend(
                        HomeEvent.PlayPodcastEpisode(
                            PodcastPlaybackRequest(
                                title = item.podcast?.name ?: item.title,
                                items = ImmutableList.of(item.toMediaMetadata()),
                                startIndex = 0,
                            ),
                        ),
                    )
                }

                else -> Unit
            }
        }

        fun onAction(action: HomeAction) {
            when (action) {
                HomeAction.Refresh -> refresh()
                is HomeAction.SelectChip -> toggleChip(action.chip)
                is HomeAction.LoadMore -> loadMoreYouTubeItems(action.continuation)
                is HomeAction.OpenRemoteItem -> openRemoteItem(action.itemId)
            }
        }

        private fun refresh() {
            if (isRefreshing.value) return
            viewModelScope.launch(Dispatchers.IO) {
                isRefreshing.value = true
                try {
                    supervisorScope {
                        launch { load() }
                        launch { refreshQuickPicks() }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                } finally {
                    isRefreshing.value = false
                }
            }
        }

        fun switchToAccount(
            account: SavedAccount,
            forceSyncOnSwitch: Boolean,
        ) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    beginAccountRefresh()
                    val authState = switchSavedYouTubeAccount(account).getOrThrow()

                    if (forceSyncOnSwitch && account.ytmSync && authState.hasLoginCookie) {
                        syncUtils.clearRemoteLibraryState()
                        syncUtils.performFullSync(authoritative = true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Error switching account")
                    reportException(e)
                }
            }
        }

        fun switchToAccountChannel(
            channel: AccountChannelUiModel,
            forceSyncOnSwitch: Boolean,
        ) {
            if (channel.dataSyncId.isBlank()) return

            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val refreshGeneration = beginAccountRefresh()
                    _accountChannelsState.value = AccountChannelsState.Loading

                    context.dataStore.edit { preferences ->
                        preferences[DataSyncIdKey] = channel.dataSyncId
                        preferences[AccountNameKey] = channel.name
                        preferences[AccountChannelHandleKey] = channel.channelHandle
                        if (channel.byline.contains("@")) {
                            preferences[AccountEmailKey] = channel.byline
                        }
                    }

                    val authState =
                        context.dataStore.data
                            .first()
                            .toPlaybackAuthState()
                    YouTube.authState = authState

                    supervisorScope {
                        launch { refreshAccountIdentity(refreshGeneration) }
                        launch { refreshAccountPlaylistsInternal(refreshGeneration) }
                    }

                    if (forceSyncOnSwitch && context.dataStore.get(YtmSyncKey, true) && authState.hasLoginCookie) {
                        syncUtils.clearRemoteLibraryState()
                        syncUtils.performFullSync(authoritative = true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Error switching account channel")
                    reportException(e)
                    _accountChannelsState.value = AccountChannelsState.Error(e.message.orEmpty())
                }
            }
        }

        init {
            observeQuickPicks()

            publishHomeContentSnapshot()

            viewModelScope.launch(Dispatchers.IO) {
                load()
            }

            viewModelScope.launch(Dispatchers.IO) {
                aiContentFilterSettings
                    .drop(1)
                    .collectLatest {
                        isLoading.filter { loading -> !loading }.first()
                        load()
                    }
            }

            viewModelScope.launch(Dispatchers.IO) {
                context.dataStore.data
                    .map { it[SpeedDialSongIdsKey].orEmpty() }
                    .distinctUntilChanged()
                    .collectLatest { rawPins ->
                        loadSpeedDialItems(rawPins)
                    }
            }

            viewModelScope.launch(Dispatchers.IO) {
                kotlinx.coroutines.delay(3000)

                syncUtils.cleanupDuplicatePlaylists()
            }

            viewModelScope.launch(Dispatchers.IO) {
                context.dataStore.data
                    .map { it[InnerTubeCookieKey] }
                    .distinctUntilChanged()
                    .collect { cookie ->
                        try {
                            val isLoggedIn = hasYouTubeLoginCookie(cookie)
                            val loginTransition = previousLoginState == false && isLoggedIn
                            previousLoginState = isLoggedIn

                            if (isLoggedIn && cookie != null && cookie.isNotEmpty()) {
                                if (!prepareYouTubeAccount(cookie)) {
                                    syncUtils.clearRemoteLibraryState()
                                    clearAccountData()
                                    return@collect
                                }

                                // The library is fetched on sign-in, and also whenever no sync has
                                // completed yet for the signed-in account: this view model may be
                                // created only after the sign-in, and an earlier attempt may have
                                // been offline or interrupted. It is started before the home feed
                                // loads so that a slow or failing feed cannot hold it back.
                                if (loginTransition || syncUtils.isFullSyncDue()) {
                                    launch {
                                        try {
                                            if (context.dataStore.get(YtmSyncKey, true)) {
                                                syncUtils.performFullSync()
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Timber.e(e, "Error during login-triggered sync")
                                            reportException(e)
                                        }
                                    }
                                }

                                load()

                                val refreshGeneration = beginAccountRefresh()
                                supervisorScope {
                                    kotlinx.coroutines.delay(100)
                                    launch { refreshAccountIdentity(refreshGeneration) }
                                    launch { refreshAccountPlaylistsInternal(refreshGeneration) }
                                }
                            } else {
                                syncUtils.clearRemoteLibraryState()
                                clearAccountData()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.e(e, "Error processing cookie change")
                            clearAccountData()
                        }
                    }
            }
        }
    }
