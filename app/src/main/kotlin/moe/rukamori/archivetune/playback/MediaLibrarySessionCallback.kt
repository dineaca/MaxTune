/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */


package moe.rukamori.archivetune.playback

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.offline.Download
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ServerResponseException
import io.ktor.http.HttpStatusCode
import moe.rukamori.archivetune.MainActivity
import moe.rukamori.archivetune.utils.YTPlayerUtils
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoCustomFolder
import moe.rukamori.archivetune.constants.AutoCustomFoldersKey
import moe.rukamori.archivetune.constants.AutoFolderChild
import moe.rukamori.archivetune.constants.AutoHomeChildHiddenKey
import moe.rukamori.archivetune.constants.AutoHomeChildOrderKey
import moe.rukamori.archivetune.constants.AutoItemKeys
import moe.rukamori.archivetune.constants.AutoShowPlayAllItemKey
import moe.rukamori.archivetune.constants.AutoTopLevelEntry
import moe.rukamori.archivetune.constants.deserializeAutoCustomFolders
import moe.rukamori.archivetune.constants.deserializeAutoHomeChildOrder
import moe.rukamori.archivetune.constants.orderedAutoHomeChildKeys
import moe.rukamori.archivetune.constants.isHomeShelfKey
import moe.rukamori.archivetune.constants.withCurrentHomeSections
import moe.rukamori.archivetune.constants.withHomeFolder
import moe.rukamori.archivetune.home.HomeContentSnapshotKey
import moe.rukamori.archivetune.constants.autoHomeRootKeys
import moe.rukamori.archivetune.constants.autoSimilarSections
import moe.rukamori.archivetune.constants.autoHomeSections
import moe.rukamori.archivetune.home.HomeSnapshotItem
import moe.rukamori.archivetune.home.HomeSnapshotItemType
import moe.rukamori.archivetune.home.HomeSnapshotSection
import moe.rukamori.archivetune.home.deserializeHomeContentSnapshot
import moe.rukamori.archivetune.home.homeSectionIconRes
import moe.rukamori.archivetune.home.homeSectionTitleRes
import moe.rukamori.archivetune.home.isDuplicateHomeShelfTitle
import moe.rukamori.archivetune.home.reservedHomeSectionTitles
import moe.rukamori.archivetune.home.loadHomeFeedContinuations
import moe.rukamori.archivetune.constants.HomeSectionCatalogKey
import moe.rukamori.archivetune.constants.HomeSectionDescriptor
import moe.rukamori.archivetune.constants.serializeHomeSectionCatalog
import moe.rukamori.archivetune.home.serializeHomeContentSnapshot
import moe.rukamori.archivetune.ui.screens.settings.autoTopLevelIconRes
import moe.rukamori.archivetune.ui.screens.settings.autoTopLevelTitleRes
import moe.rukamori.archivetune.constants.HideExplicitKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.LikedMorePlaylistBrowseIdKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.isLikedMoreAccountPlaylist
import moe.rukamori.archivetune.constants.isLikedMoreSongsOffered
import moe.rukamori.archivetune.constants.PermanentShuffleKey
import moe.rukamori.archivetune.constants.MediaSessionConstants
import moe.rukamori.archivetune.constants.MyTopFilter
import moe.rukamori.archivetune.constants.PlaylistSongSortType
import moe.rukamori.archivetune.constants.PlaylistSortType
import moe.rukamori.archivetune.constants.SongSortType
import moe.rukamori.archivetune.constants.SpeedDialSongIdsKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.PlaylistEntity
import moe.rukamori.archivetune.db.entities.PlaylistSong
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.innertube.models.filterExplicit
import moe.rukamori.archivetune.innertube.models.filterVideo
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.innertube.utils.completed
import moe.rukamori.archivetune.models.PersistQueue
import moe.rukamori.archivetune.playback.MusicService.Companion.PERSISTENT_QUEUE_FILE
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.distinctAccountPlaylists
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.isLocalMediaId
import moe.rukamori.archivetune.utils.likedMusicAwareSubtitle
import moe.rukamori.archivetune.utils.likedMusicAwareTitle
import moe.rukamori.archivetune.utils.SpeedDialPinType
import moe.rukamori.archivetune.utils.parseSpeedDialPins
import timber.log.Timber
import java.io.ObjectInputStream
import java.text.Collator
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.min

class MediaLibrarySessionCallback
    @Inject
    constructor(
        @ApplicationContext val context: Context,
        val database: MusicDatabase,
        val downloadUtil: DownloadUtil,
    ) : MediaLibrarySession.Callback {
        private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        private val pendingSearchJobs = ConcurrentHashMap<MediaSession.ControllerInfo, Job>()
        private val onlineSearchItemCache = ConcurrentHashMap<String, MediaItem>()
        private val browseItems = ConcurrentHashMap<String, MediaItem>()
        private val browseSongQueues = ConcurrentHashMap<String, List<MediaItem>>()
        private val activeAutoBrowsers = ConcurrentHashMap<MediaSession.ControllerInfo, MediaLibrarySession>()
        private val autoSubscriptions = ConcurrentHashMap<MediaSession.ControllerInfo, MutableSet<String>>()
        private var libraryChangesJob: Job? = null
        private var browseRefreshJob: Job? = null
        private val searchFailures = ConcurrentHashMap<Pair<MediaSession.ControllerInfo, String>, Throwable>()

        // Android Auto rebuilds the screen it shows when a subscribed browse node is reported as
        // changed, which scrolled its search results back to the top. The refresh is triggered by any
        // DataStore write or song-table write (play time, formats, history), so it fired over and over
        // while songs played from the results. These hold browse refreshes back while a car browser
        // shows search results and skip root refreshes whose content did not change.
        private val autoSearchActivityAt = ConcurrentHashMap<MediaSession.ControllerInfo, Long>()
        private val deferredBrowseRefreshes = ConcurrentHashMap<MediaSession.ControllerInfo, MutableSet<String>>()
        private val deferredBrowseFlushJobs = ConcurrentHashMap<MediaSession.ControllerInfo, Job>()
        private val deliveredRootSignatures = ConcurrentHashMap<MediaSession.ControllerInfo, Int>()
        private val deliveredRootChildIds = ConcurrentHashMap<MediaSession.ControllerInfo, Set<String>>()

        @Volatile
        private var cachedHomeSnapshot: Pair<String, List<HomeSnapshotSection>>? = null
        private val homePlaylistEndpoints = java.util.concurrent.ConcurrentHashMap<String, WatchEndpoint>()
        private val homeHydrationMutex = Mutex()
        @Volatile private var homeHydrationStarted = false
        var toggleLike: () -> Unit = {}
        var toggleStartRadio: () -> Unit = {}
        var toggleLibrary: () -> Unit = {}
        var toggleInfiniteQueue: () -> Unit = {}
        var toggleRepeatMode: () -> Unit = {}
        var onAndroidAutoConnected: () -> Unit = {}
        var onAndroidAutoDisconnected: () -> Unit = {}
        var onAutoControllerConnected: (MediaSession, MediaSession.ControllerInfo) -> Unit = { _, _ -> }
        var onAutoQueueStarted: (AutoQueueContext) -> Unit = {}

        /**
         * The player holding the real queue. While a car is connected the session publishes a view of
         * it that starts at the playing song, so reads of the whole queue go through this instead.
         */
        var sessionQueuePlayer: (() -> Player)? = null

        private val MediaSession.queuePlayer: Player
            get() = sessionQueuePlayer?.invoke() ?: player

        data class AutoQueueContext(val title: String?, val finite: Boolean)

        private suspend fun <T : Any> libraryError(
            error: Throwable,
            params: MediaLibraryService.LibraryParams? = null,
            session: MediaLibrarySession? = null,
            browser: MediaSession.ControllerInfo? = null,
        ): LibraryResult<T> {
            val sessionError = toSessionError(error)
            if (session != null && browser != null && sessionError.code != SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED) {
                withContext(Dispatchers.Main.immediate) { session.sendError(browser, sessionError) }
            }
            return LibraryResult.ofError(
                sessionError,
                params ?: MediaLibraryService.LibraryParams.Builder().build(),
            )
        }

        /**
         * Shows a short message in the car while the songs of a folder, its sub-folders and
         * playlists included, are collected for the queue, which can take a moment.
         *
         * The car has no other channel for app messages: a non-fatal session error only sets the
         * message on the platform playback state (it is cleared right away and playback is not
         * interrupted), and Android Auto shows it as a brief notice.
         */
        private suspend fun notifyFolderSongsLoading(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ) {
            val notice =
                SessionError(
                    SessionError.ERROR_UNKNOWN,
                    context.getString(R.string.auto_loading_folder_songs),
                )
            withContext(Dispatchers.Main.immediate) { mediaSession.sendError(controller, notice) }
        }

        private fun toSessionError(error: Throwable): SessionError {
            val causes = generateSequence(error) { it.cause }.take(16).toList()
            val authenticationRequired = causes.any {
                it is YTPlayerUtils.LoginRequiredForPlaybackException ||
                    (it is ClientRequestException && it.response.status == HttpStatusCode.Unauthorized)
            }
            val networkFailure = causes.any {
                it is java.io.IOException || it is HttpRequestTimeoutException || it is ServerResponseException
            }
            val code = when {
                authenticationRequired -> SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED
                networkFailure -> SessionError.ERROR_IO
                else -> SessionError.ERROR_UNKNOWN
            }
            val messageRes = when {
                authenticationRequired -> R.string.auto_error_sign_in
                networkFailure -> R.string.auto_error_network
                else -> R.string.auto_error_browse
            }
            val extras = Bundle().apply {
                putString(MediaConstants.EXTRAS_KEY_ERROR_RESOLUTION_ACTION_LABEL_COMPAT, context.getString(R.string.auto_open_on_phone))
                putParcelable(
                    MediaConstants.EXTRAS_KEY_ERROR_RESOLUTION_ACTION_INTENT_COMPAT,
                    PendingIntent.getActivity(
                        context,
                        0,
                        Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
            return SessionError(code, context.getString(messageRes), extras)
        }

        private data class AutoPlaylistSortOption(
            val sortType: PlaylistSongSortType,
            val descending: Boolean,
            @StringRes val titleRes: Int,
        )

        private fun browsableExtras(
            browsableHint: Int = CONTENT_STYLE_LIST_ITEM,
            playableHint: Int = CONTENT_STYLE_LIST_ITEM,
        ) = Bundle().apply {
            putBoolean(EXTRA_CONTENT_STYLE_SUPPORTED, true)
            putInt(EXTRA_CONTENT_STYLE_BROWSABLE_HINT, browsableHint)
            putInt(EXTRA_CONTENT_STYLE_PLAYABLE_HINT, playableHint)
        }

        /**
         * Applies the per-entry display style the user chose for one row.
         *
         * The browsable/playable hints describe a folder's children, so a single entry drawn as a
         * large artwork tile has to override it for itself; without this the "Tile" choice in the
         * layout editor never reaches the car.
         */
        private fun Bundle.withSingleItemStyle(tile: Boolean): Bundle =
            apply {
                putInt(
                    EXTRA_CONTENT_STYLE_SINGLE_ITEM_HINT,
                    if (tile) CONTENT_STYLE_GRID_ITEM else CONTENT_STYLE_LIST_ITEM,
                )
            }

        private fun playableExtras(playableHint: Int = CONTENT_STYLE_LIST_ITEM) =
            Bundle().apply {
                putBoolean(EXTRA_CONTENT_STYLE_SUPPORTED, true)
                putInt(EXTRA_CONTENT_STYLE_PLAYABLE_HINT, playableHint)
            }

        private fun List<MediaItem>.paged(
            page: Int,
            pageSize: Int,
        ): List<MediaItem> {
            if (page < 0 || pageSize <= 0) return this
            val from = page.toLong() * pageSize.toLong()
            if (from >= size) return emptyList()
            val to = min(from + pageSize, size.toLong()).toInt()
            return subList(from.toInt(), to)
        }

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            if (isAndroidAuto(controller) && session is MediaLibrarySession) {
                val hadAutoBrowser = activeAutoBrowsers.isNotEmpty()
                activeAutoBrowsers[controller] = session
                observeAutoLibraryChanges()
                // The first Auto browser connecting is the most reliable signal that playback is
                // moving to the car, so re-establish audio focus on the car route from here even if
                // CarConnection projection state has not reported yet.
                if (!hadAutoBrowser) onAndroidAutoConnected()
            }
            return MediaSession.ConnectionResult.accept(
                MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                    .buildUpon()
                    // Granted explicitly: the legacy browser bridge advertises search support from
                    // the commands granted here, and newer media3 defaults no longer include them.
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH)
                    .add(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT)
                    .add(MediaSessionConstants.CommandToggleLike)
                    .add(MediaSessionConstants.CommandToggleStartRadio)
                    .add(MediaSessionConstants.CommandToggleInfiniteQueue)
                    .add(MediaSessionConstants.CommandToggleLibrary)
                    .add(MediaSessionConstants.CommandToggleShuffle)
                    .add(MediaSessionConstants.CommandToggleRepeatMode)
                    .build(),
                MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            )
        }

        private fun isAndroidAuto(controller: MediaSession.ControllerInfo): Boolean =
            controller.packageName in ANDROID_AUTO_PACKAGES

        override fun onPostConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ) {
            super.onPostConnect(session, controller)
            // Android Auto gets its own playback-button layout, distinct from the media
            // notification layout published session-wide.
            if (isAndroidAuto(controller)) onAutoControllerConnected(session, controller)
        }

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            pendingSearchJobs.remove(controller)?.cancel()
            searchFailures.keys.removeAll { it.first == controller }
            autoSubscriptions.remove(controller)
            autoSearchActivityAt.remove(controller)
            deferredBrowseRefreshes.remove(controller)
            deferredBrowseFlushJobs.remove(controller)?.cancel()
            deliveredRootSignatures.remove(controller)
            deliveredRootChildIds.remove(controller)
            if (activeAutoBrowsers.remove(controller) != null && activeAutoBrowsers.isEmpty()) {
                libraryChangesJob?.cancel()
                libraryChangesJob = null
                browseRefreshJob?.cancel()
                browseSongQueues.clear()
                browseItems.clear()
                onlineSearchItemCache.clear()
                onAndroidAutoDisconnected()
            }
            super.onDisconnected(session, controller)
        }

        override fun onSubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            if (isAndroidAuto(browser)) {
                autoSubscriptions.getOrPut(browser) { ConcurrentHashMap.newKeySet() }.add(parentId)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onUnsubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
        ): ListenableFuture<LibraryResult<Void>> {
            autoSubscriptions[browser]?.remove(parentId)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        private fun observeAutoLibraryChanges() {
            if (libraryChangesJob != null) return
            libraryChangesJob = scope.launch {
                launch(Dispatchers.IO) {
                    context.dataStore.data.distinctUntilChanged().drop(1).collect { scheduleBrowseRefresh() }
                }
                launch(Dispatchers.IO) {
                    database.allSongs().drop(1).collect { scheduleBrowseRefresh() }
                }
                launch(Dispatchers.IO) {
                    database.playlists(PlaylistSortType.CUSTOM, false).drop(1).collect { scheduleBrowseRefresh() }
                }
                launch {
                    downloadUtil.downloads.map { downloads -> downloads.mapValues { it.value.state } }
                        .distinctUntilChanged().drop(1).collect { scheduleBrowseRefresh() }
                }
            }
        }

        private fun scheduleBrowseRefresh() {
            if (browseRefreshJob?.isActive == true) return
            browseRefreshJob = scope.launch {
                delay(300)
                browseItems.clear()
                for ((browser, session) in activeAutoBrowsers) {
                    val parentIds = autoSubscriptions[browser].orEmpty().toList()
                    if (parentIds.isEmpty()) continue
                    if (isShowingAutoSearch(browser)) {
                        deferBrowseRefresh(browser, parentIds)
                    } else {
                        notifyBrowseParents(session, browser, parentIds)
                    }
                }
            }.also { job -> job.invokeOnCompletion { if (browseRefreshJob === job) browseRefreshJob = null } }
        }

        private suspend fun notifyBrowseParents(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentIds: List<String>,
        ) {
            for (parentId in parentIds) {
                val isRoot = (autoFolderItemRedirect(parentId) ?: parentId) == MusicService.ROOT
                // Root only lists the configured folders; re-announcing it unchanged makes the car
                // rebuild its whole browse UI, so it is announced only when its content differs.
                if (isRoot && !rootChildrenChanged(session, browser)) continue
                try {
                    session.notifyChildrenChanged(browser, parentId, Int.MAX_VALUE, null)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Timber.w(error, "Failed to refresh Android Auto browser")
                }
            }
        }

        private suspend fun rootChildrenChanged(
            session: MediaSession,
            browser: MediaSession.ControllerInfo,
        ): Boolean {
            val delivered = deliveredRootSignatures[browser] ?: return true
            val current =
                try {
                    withContext(Dispatchers.IO) { rootChildren(session).browseSignature() }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    Timber.tag(TAG).w(error, "Failed to compare Android Auto root children")
                    return true
                }
            return current != delivered
        }

        private suspend fun rootChildren(session: MediaSession): List<MediaItem> =
            withPlayAllItem(
                MusicService.ROOT,
                browseChildren(session, MusicService.ROOT),
                context.dataStore.get(AutoShowPlayAllItemKey, true),
            )

        /** What the car renders for a list: identity, labels, artwork, flags and style hints. */
        private fun List<MediaItem>.browseSignature(): Int =
            map { item ->
                val metadata = item.mediaMetadata
                listOf(
                    item.mediaId,
                    metadata.title?.toString(),
                    metadata.subtitle?.toString(),
                    metadata.artworkUri?.toString(),
                    metadata.isBrowsable,
                    metadata.isPlayable,
                    metadata.mediaType,
                    metadata.extras?.let { extras ->
                        extras.keySet().sorted().map { key ->
                            @Suppress("DEPRECATION")
                            key to extras.get(key)?.toString()
                        }
                    },
                )
            }.hashCode()

        /** Records what a car browser was last given for root, so unchanged refreshes can be skipped. */
        private fun recordDeliveredRoot(
            browser: MediaSession.ControllerInfo,
            items: List<MediaItem>,
        ) {
            deliveredRootSignatures[browser] = items.browseSignature()
            deliveredRootChildIds[browser] = items.mapTo(HashSet(items.size)) { it.mediaId }
        }

        private fun markAutoSearchActive(browser: MediaSession.ControllerInfo) {
            if (isAndroidAuto(browser)) autoSearchActivityAt[browser] = SystemClock.elapsedRealtime()
        }

        private fun isShowingAutoSearch(browser: MediaSession.ControllerInfo): Boolean {
            val since = autoSearchActivityAt[browser] ?: return false
            return SystemClock.elapsedRealtime() - since < AUTO_SEARCH_REFRESH_HOLD_MS
        }

        /**
         * Holds [parentIds] back until the car leaves its search results: when it browses root or a
         * top-level folder again, or once [AUTO_SEARCH_REFRESH_HOLD_MS] pass without search activity.
         */
        private fun deferBrowseRefresh(
            browser: MediaSession.ControllerInfo,
            parentIds: List<String>,
        ) {
            deferredBrowseRefreshes.getOrPut(browser) { ConcurrentHashMap.newKeySet() }.addAll(parentIds)
            if (deferredBrowseFlushJobs[browser]?.isActive == true) return
            deferredBrowseFlushJobs[browser] =
                scope.launch {
                    while (true) {
                        val since = autoSearchActivityAt[browser] ?: break
                        val remaining = since + AUTO_SEARCH_REFRESH_HOLD_MS - SystemClock.elapsedRealtime()
                        if (remaining <= 0L) break
                        delay(remaining)
                    }
                    deferredBrowseFlushJobs.remove(browser)
                    flushDeferredBrowseRefreshes(browser, excludedParentId = null)
                }
        }

        /** Called when a car browser browses root or a top-level folder: its search results are gone. */
        private fun endAutoSearch(
            browser: MediaSession.ControllerInfo,
            fetchedParentId: String,
        ) {
            scope.launch {
                val since = autoSearchActivityAt[browser] ?: return@launch
                // A top-level node still loading right after the search started (the car fills
                // its tabs lazily) is not the listener leaving the results.
                if (SystemClock.elapsedRealtime() - since < AUTO_SEARCH_END_GRACE_MS) return@launch
                if (!autoSearchActivityAt.remove(browser, since)) return@launch
                deferredBrowseFlushJobs.remove(browser)?.cancel()
                flushDeferredBrowseRefreshes(browser, excludedParentId = fetchedParentId)
            }
        }

        private suspend fun flushDeferredBrowseRefreshes(
            browser: MediaSession.ControllerInfo,
            excludedParentId: String?,
        ) {
            val pending = deferredBrowseRefreshes.remove(browser) ?: return
            val session = activeAutoBrowsers[browser] ?: return
            val subscribed = autoSubscriptions[browser].orEmpty()
            // The node being fetched right now is already current; announcing it again would only
            // make the car fetch it twice.
            val parentIds = pending.filter { it != excludedParentId && it in subscribed }
            if (parentIds.isNotEmpty()) notifyBrowseParents(session, browser, parentIds)
        }

        fun release() {
            activeAutoBrowsers.clear()
            autoSubscriptions.clear()
            autoSearchActivityAt.clear()
            deferredBrowseRefreshes.clear()
            deferredBrowseFlushJobs.clear()
            deliveredRootSignatures.clear()
            deliveredRootChildIds.clear()
            pendingSearchJobs.clear()
            searchFailures.clear()
            browseItems.clear()
            browseSongQueues.clear()
            onlineSearchItemCache.clear()
            scope.cancel()
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = onPlaybackResumption(mediaSession, controller, true)

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            scope.future {
                val player = mediaSession.queuePlayer
                val currentItems = List(player.mediaItemCount) { index -> player.getMediaItemAt(index) }
                val persistedItems =
                    withContext(Dispatchers.IO) {
                        readPersistentQueue()?.let { queue ->
                            PlaybackResumptionPlanner.PersistedItems(
                                items = queue.items.map { it.toMediaItem() },
                                mediaItemIndex = queue.mediaItemIndex,
                                positionMs = queue.position,
                            )
                        }
                    }
                val result =
                    PlaybackResumptionPlanner.resolve(
                        currentItems = currentItems,
                        currentIndex = player.currentMediaItemIndex,
                        currentPositionMs = player.currentPosition,
                        persistedItems = persistedItems,
                        isForPlayback = isForPlayback,
                    )
                MediaSession.MediaItemsWithStartPosition(
                    result.items,
                    result.startIndex,
                    result.startPositionMs,
                )
            }

        private fun readPersistentQueue(): PersistQueue? {
            val file = context.filesDir.resolve(PERSISTENT_QUEUE_FILE)
            if (!file.exists() || !file.isFile) return null
            return try {
                file.inputStream().use { fis ->
                    ObjectInputStream(fis).use { input ->
                        input.readObject() as? PersistQueue
                    }
                }
            } catch (e: Exception) {
                null
            }
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                MediaSessionConstants.ACTION_TOGGLE_LIKE -> {
                    toggleLike()
                }

                MediaSessionConstants.ACTION_TOGGLE_START_RADIO -> {
                    toggleStartRadio()
                }

                MediaSessionConstants.ACTION_TOGGLE_INFINITE_QUEUE -> toggleInfiniteQueue()

                MediaSessionConstants.ACTION_TOGGLE_LIBRARY -> {
                    toggleLibrary()
                }

                MediaSessionConstants.ACTION_TOGGLE_SHUFFLE -> {
                    session.player.shuffleModeEnabled =
                        !session.player.shuffleModeEnabled
                }

                MediaSessionConstants.ACTION_TOGGLE_REPEAT_MODE -> {
                    toggleRepeatMode()
                }
                else -> return super.onCustomCommand(session, controller, customCommand, args)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(
                LibraryResult.ofItem(
                    MediaItem
                        .Builder()
                        .setMediaId(MusicService.ROOT)
                        .setMediaMetadata(
                            MediaMetadata
                                .Builder()
                                .setIsPlayable(false)
                                .setIsBrowsable(true)
                                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                                // Android Auto uses the root artwork for the app tile. Keep this
                                // tied to the manifest icon so icon-pack changes are reflected in
                                // the car instead of exposing a hard-coded browse icon.
                                .setArtworkUri(drawableUri(context.applicationInfo.icon))
                                .setExtras(browsableExtras())
                                .build(),
                        ).build(),
                    // Our own content-style extras, not the browser's root hints echoed back: the
                    // legacy bridge reads search support out of the params it receives here.
                    MediaLibraryService.LibraryParams
                        .Builder()
                        .setExtras(browsableExtras())
                        .build(),
                ),
            )

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> =
            Futures.immediateFuture(LibraryResult.ofVoid(params)).also {
                val q = query.trim()
                markAutoSearchActive(browser)
                pendingSearchJobs.remove(browser)?.cancel()
                pendingSearchJobs[browser] =
                    scope.launch(Dispatchers.IO) {
                        if (q.isBlank()) {
                            searchFailures.remove(browser to query)
                            withContext(Dispatchers.Main) {
                                session.notifySearchResultChanged(browser, query, 0, params)
                            }
                            return@launch
                        }
                        try {
                            val localCount =
                                searchOfflineSongs(q, previewSize = 25).count +
                                    database.searchArtistsCount(q) +
                                    database.searchAlbumsCount(q) +
                                    database.searchPlaylistsCount(q)
                            val onlineCount = searchOnlineSongsStrict(q, previewSize = 25).size
                            searchFailures.remove(browser to query)
                            withContext(Dispatchers.Main) {
                                session.notifySearchResultChanged(browser, query, localCount + onlineCount, params)
                            }
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (error: Throwable) {
                            searchFailures[browser to query] = error
                            withContext(Dispatchers.Main) {
                                session.sendError(browser, toSessionError(error))
                                session.notifySearchResultChanged(browser, query, 0, params)
                            }
                        }
                    }
            }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            scope.future(Dispatchers.IO) {
                val q = query.trim()
                markAutoSearchActive(browser)
                val safePage = page.coerceAtLeast(0)
                val safePageSize = pageSize.coerceIn(1, 50)
                if (q.isBlank()) {
                    return@future LibraryResult.ofItemList(emptyList(), params)
                }

                searchFailures[browser to query]?.let { error ->
                    return@future libraryError<ImmutableList<MediaItem>>(error, params)
                }

                try {
                    // A car that keeps paging can push `page` high enough to overflow the product,
                    // which turns into a negative size and an IllegalArgumentException.
                    val fromLong = safePage.toLong() * safePageSize
                    if (fromLong > Int.MAX_VALUE - safePageSize) {
                        return@future LibraryResult.ofItemList(emptyList(), params)
                    }
                    val requested = fromLong.toInt() + safePageSize
                    val items = ArrayList<MediaItem>(min(requested, 200))

                    val offlineSongs = searchOfflineSongs(q, previewSize = requested)
                    val existingSongIds =
                    offlineSongs.items
                        .mapTo(HashSet(offlineSongs.items.size * 2), ::searchSongIdentity)
                    val onlineSongs =
                        searchOnlineSongsStrict(q, previewSize = requested).filter { onlineItem ->
                        existingSongIds.add(searchSongIdentity(onlineItem))
                    }
                    onlineSongs.forEach { onlineSearchItemCache[it.mediaId] = it }
                    items +=
                    interleaveMediaItems(
                        first = offlineSongs.items,
                        second = onlineSongs,
                    ).take(requested)

                    if (items.size < requested) {
                    val remaining = requested - items.size

                    val artists = database.searchArtists(q, previewSize = remaining).first()
                    items +=
                        artists.map { artist ->
                            browsableMediaItem(
                                "${MusicService.ARTIST}/${artist.id}",
                                artist.title,
                                context.resources.getQuantityString(
                                    R.plurals.n_song,
                                    artist.songCount,
                                    artist.songCount,
                                ),
                                artist.thumbnailUrl?.toUri(),
                                MediaMetadata.MEDIA_TYPE_ARTIST,
                            )
                        }
                }

                    if (items.size < requested) {
                    val remaining = requested - items.size

                    val albums = database.searchAlbums(q, previewSize = remaining).first()
                    items +=
                        albums.map { album ->
                            browsableMediaItem(
                                "${MusicService.ALBUM}/${album.id}",
                                album.title,
                                album.artists.joinToString { it.name },
                                album.thumbnailUrl?.toUri(),
                                MediaMetadata.MEDIA_TYPE_ALBUM,
                            )
                        }
                }

                    if (items.size < requested) {
                    val remaining = requested - items.size

                    val playlists = database.searchPlaylists(q, previewSize = remaining).first()
                    items +=
                        playlists.map { playlist ->
                            browsableMediaItem(
                                "${MusicService.PLAYLIST}/${playlist.id}",
                                playlist.title,
                                context.resources.getQuantityString(
                                    R.plurals.n_song,
                                    playlist.songCount,
                                    playlist.songCount,
                                ),
                                playlist.thumbnails.firstOrNull()?.toUri(),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            )
                        }
                }

                    val from = safePage * safePageSize
                    if (from >= items.size) return@future LibraryResult.ofItemList(emptyList(), params)
                    val to = min(from + safePageSize, items.size)

                    searchFailures.remove(browser to query)
                    // Songs, artists, albums and playlists arrive in one flat list, so without a
                    // group title the car shows an unlabelled run of mixed result types.
                    LibraryResult.ofItemList(
                        items.subList(from, to).map { item ->
                            val groupTitle =
                                context.getString(
                                    when (item.mediaMetadata.mediaType) {
                                        MediaMetadata.MEDIA_TYPE_ARTIST -> R.string.artists
                                        MediaMetadata.MEDIA_TYPE_ALBUM -> R.string.albums
                                        MediaMetadata.MEDIA_TYPE_PLAYLIST -> R.string.playlists
                                        else -> R.string.songs
                                    },
                                )
                            item
                                .buildUpon()
                                .setMediaMetadata(
                                    item.mediaMetadata
                                        .buildUpon()
                                        .setExtras(
                                            Bundle(item.mediaMetadata.extras ?: Bundle.EMPTY).apply {
                                                putString(
                                                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE,
                                                    groupTitle,
                                                )
                                            },
                                        ).build(),
                                ).build()
                        },
                        params,
                    )
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    val searchKey = browser to query
                    searchFailures[searchKey] = error
                    // Without an expiry a transient network failure is remembered until the car
                    // disconnects, so repeating the same search keeps returning the stale error.
                    scope.launch {
                        delay(SEARCH_FAILURE_RETENTION_MILLIS)
                        searchFailures.remove(searchKey, error)
                    }
                    libraryError(error, params, session, browser)
                }
            }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            scope.future(Dispatchers.IO) {
                try {
                    // A folder entry is published under its destination's media ID, so only a tree
                    // cached by the car before that change still arrives folder-scoped.
                    val resolvedParentId = autoFolderItemRedirect(parentId) ?: parentId
                    if (resolvedParentId == MusicService.ROOT && isAndroidAuto(browser)) {
                        hydrateHomeForAuto()
                    }
                    val showPlayAll = context.dataStore.get(AutoShowPlayAllItemKey, true)
                    val items = withPlayAllItem(resolvedParentId, browseChildren(session, resolvedParentId), showPlayAll)
                    if (isAndroidAuto(browser)) {
                        // Root or a top-level folder means the car is browsing again, not showing
                        // search results (opening an artist or album from the results is neither).
                        val isTopLevel =
                            resolvedParentId == MusicService.ROOT ||
                                resolvedParentId in deliveredRootChildIds[browser].orEmpty()
                        if (resolvedParentId == MusicService.ROOT) recordDeliveredRoot(browser, items)
                        if (isTopLevel) endAutoSearch(browser, parentId)
                    }
                    LibraryResult.ofItemList(items.paged(page, pageSize), params)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    libraryError(error, params, session, browser)
                }
            }

        /**
         * The children of one browse node, exactly as the tree defines them.
         *
         * Shared by [onGetChildren] and by the recursive "Play all" collection, which walks the same
         * tree the car shows so that playing a folder queues exactly what the folder lists.
         */
        private suspend fun browseChildren(
            session: MediaSession,
            resolvedParentId: String,
        ): List<MediaItem> =
                    when (resolvedParentId) {
                        MusicService.ROOT -> {
                            configuredAutoFolders().map { folder ->
                                browsableMediaItem(
                                    autoFolderId(folder.id),
                                    autoFolderTitle(folder),
                                    null,
                                    autoArtworkUri(folder.id)
                                        ?: drawableUri(
                                            if (folder.isHome) R.drawable.home_filled else R.drawable.snippet_folder,
                                        ),
                                    MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                                    tile = folder.tile,
                                )
                            }.ifEmpty { listOf(
                                browsableMediaItem(
                                    MusicService.HOME,
                                    context.getString(R.string.home),
                                    null,
                                    drawableUri(R.drawable.home_filled),
                                    MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                                ),
                                queueMediaItem(
                                    MusicService.QUICK_PICKS,
                                    context.getString(R.string.quick_picks),
                                    null,
                                    drawableUri(R.drawable.playlist_play),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                queueMediaItem(
                                    MusicService.RECENT,
                                    context.getString(R.string.history),
                                    null,
                                    drawableUri(R.drawable.history),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                queueMediaItem(
                                    MusicService.LIKED,
                                    context.getString(R.string.liked_songs),
                                    null,
                                    drawableUri(R.drawable.favorite),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                queueMediaItem(
                                    MusicService.DOWNLOADED,
                                    context.getString(R.string.downloaded_songs),
                                    null,
                                    drawableUri(R.drawable.download),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                queueMediaItem(
                                    MusicService.SONG,
                                    context.getString(R.string.songs),
                                    null,
                                    drawableUri(R.drawable.music_note),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                    browsable = false,
                                ),
                                browsableMediaItem(
                                    MusicService.ARTIST,
                                    context.getString(R.string.artists),
                                    null,
                                    drawableUri(R.drawable.artist),
                                    MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
                                ),
                                browsableMediaItem(
                                    MusicService.ALBUM,
                                    context.getString(R.string.albums),
                                    null,
                                    drawableUri(R.drawable.album),
                                    MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
                                ),
                                browsableMediaItem(
                                    MusicService.PLAYLIST,
                                    context.getString(R.string.playlists),
                                    null,
                                    drawableUri(R.drawable.queue_music),
                                    MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                                ),
                            ) }
                        }

                        MusicService.HOME -> {
                            autoHomeRootKeys(homeSnapshot().map { it.key }).map { key ->
                                val shelf = homeSnapshotSection(key)
                                val songOnly = shelf != null && shelf.children.isEmpty() &&
                                    (key != HomeSectionKeys.SIMILAR_RECOMMENDATIONS || homeSnapshot().autoSimilarSections().isEmpty()) &&
                                    shelf.items.isNotEmpty() && shelf.items.all { it.type.isSong }
                                val fallbackSongOnly = shelf == null && key in setOf(
                                    HomeSectionKeys.QUICK_PICKS,
                                    HomeSectionKeys.FORGOTTEN_FAVORITES,
                                    HomeSectionKeys.KEEP_LISTENING,
                                    HomeSectionKeys.AUTO_SUGGESTED_SONGS,
                                )
                                val id = "${MusicService.HOME_SHELF}/${AutoMediaId.encode(key)}"
                                if (songOnly || fallbackSongOnly) {
                                    queueMediaItem(id, shelf?.let(::homeShelfTitle) ?: autoItemTitle(key), null,
                                        drawableUri(homeSectionIconRes(key)), browsable = false)
                                } else {
                                    browsableMediaItem(id, shelf?.let(::homeShelfTitle) ?: autoItemTitle(key),
                                        null, drawableUri(homeSectionIconRes(key)), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                                }
                            }.ifEmpty {
                                // These stand in only until Home has recorded its shelves. A recorded
                                // Home without shelves is empty on the phone and stays empty here.
                                if (isHomeSnapshotReported()) emptyList<MediaItem>() else listOf(
                                queueMediaItem(
                                    MusicService.HOME_QUICK_PICKS,
                                    context.getString(R.string.quick_picks),
                                    null,
                                    drawableUri(R.drawable.playlist_play),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                queueMediaItem(
                                    MusicService.HOME_FORGOTTEN_FAVORITES,
                                    context.getString(R.string.forgotten_favorites),
                                    null,
                                    drawableUri(R.drawable.favorite),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                queueMediaItem(
                                    MusicService.HOME_KEEP_LISTENING,
                                    context.getString(R.string.keep_listening),
                                    null,
                                    drawableUri(R.drawable.history),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                queueMediaItem(
                                    MusicService.HOME_SUGGESTED_SONGS,
                                    context.getString(R.string.android_auto_suggested_songs),
                                    null,
                                    drawableUri(R.drawable.music_note),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                browsableMediaItem(
                                    MusicService.HOME_MIXES_AND_RADIOS,
                                    context.getString(R.string.android_auto_mixes_and_radios),
                                    null,
                                    drawableUri(R.drawable.radio),
                                    MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                                ),
                                )
                            }
                        }

                        MusicService.HOME_QUICK_PICKS -> {
                            database
                                .quickPicks()
                                .first()
                                .shuffled()
                                .take(AUTO_BROWSE_LIMIT)
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.HOME_FORGOTTEN_FAVORITES -> {
                            database
                                .forgottenFavorites()
                                .first()
                                .shuffled()
                                .take(AUTO_BROWSE_LIMIT)
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.HOME_KEEP_LISTENING -> {
                            homeKeepListeningSongs()
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.HOME_SUGGESTED_SONGS -> {
                            homeSuggestedSongs()
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.HOME_MIXES_AND_RADIOS -> {
                            homeMixesAndRadios()
                        }

                        MusicService.HOME_SPEED_DIAL -> {
                            speedDialChildren(resolvedParentId)
                        }

                        MusicService.HOME_ACCOUNT_PLAYLISTS -> {
                            accountPlaylistItems()
                        }

                        MusicService.HOME_SIMILAR_RECOMMENDATIONS -> {
                            homeShelfChildren("${MusicService.HOME_SHELF}/${AutoMediaId.encode(HomeSectionKeys.SIMILAR_RECOMMENDATIONS)}")
                                .ifEmpty { similarRecommendationSongs().map { it.toMediaItem(resolvedParentId) } }
                        }

                        MusicService.CACHED -> {
                            cachedOnlySongs().map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.LOCAL -> {
                            localFileSongs().map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.TOP -> {
                            topSongs().map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.QUICK_PICKS -> {
                            database
                                .quickPicks()
                                .first()
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.RECENT -> {
                            database
                                .recentSongs(AUTO_BROWSE_LIMIT)
                                .first()
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.LIKED -> {
                            database
                                .likedSongs(
                                    SongSortType.CREATE_DATE,
                                    descending = true,
                                ).first()
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.DOWNLOADED -> {
                            downloadedSongs()
                                .first()
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.SONG -> {
                            database
                                .songsByCreateDateAsc()
                                .first()
                                .map { it.toMediaItem(resolvedParentId) }
                        }

                        MusicService.ARTIST -> {
                            database.artistsByCreateDateAsc().first().map { artist ->
                                // An artist holds only songs, so selecting one plays them.
                                queueMediaItem(
                                    "${MusicService.ARTIST}/${artist.id}",
                                    artist.artist.name,
                                    context.resources.getQuantityString(
                                        R.plurals.n_song,
                                        artist.songCount,
                                        artist.songCount,
                                    ),
                                    artist.artist.thumbnailUrl?.toUri(),
                                    MediaMetadata.MEDIA_TYPE_ARTIST,
                                    browsable = false,
                                )
                            }
                        }

                        MusicService.ALBUM -> {
                            database.albumsByCreateDateAsc().first().map { album ->
                                queueMediaItem(
                                    "${MusicService.ALBUM}/${album.id}",
                                    album.album.title,
                                    album.artists.joinToString {
                                        it.name
                                    },
                                    album.album.thumbnailUrl?.toUri(),
                                    MediaMetadata.MEDIA_TYPE_ALBUM,
                                    browsable = false,
                                )
                            }
                        }

                        MusicService.PLAYLIST -> {
                            val likedSongCount = database.likedSongsCount().first()
                            val downloadedSongCount = downloadUtil.downloads.value.size
                            val likedMoreSongCount = database.likedMoreSongsCount().first()
                            val likedMoreOffered =
                                isLikedMoreSongsOffered(
                                    settingEnabled = context.dataStore.get(LikedMoreSongsKey, false),
                                    songCount = likedMoreSongCount,
                                )
                            val likedMoreAccountPlaylistId = context.dataStore.get(LikedMorePlaylistBrowseIdKey, "")
                            buildList {
                                add(
                                    queueMediaItem(
                                        "${MusicService.PLAYLIST}/${PlaylistEntity.LIKED_PLAYLIST_ID}",
                                        context.getString(R.string.liked_songs),
                                        context.resources.getQuantityString(
                                            R.plurals.n_song,
                                            likedSongCount,
                                            likedSongCount,
                                        ),
                                        drawableUri(R.drawable.favorite),
                                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                        browsable = false,
                                    ),
                                )
                                if (likedMoreOffered) {
                                    add(
                                        queueMediaItem(
                                            "${MusicService.PLAYLIST}/${PlaylistEntity.LIKED_MORE_PLAYLIST_ID}",
                                            context.getString(R.string.liked_more_songs),
                                            context.resources.getQuantityString(
                                                R.plurals.n_song,
                                                likedMoreSongCount,
                                                likedMoreSongCount,
                                            ),
                                            drawableUri(R.drawable.favorite_add),
                                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                            browsable = false,
                                        ),
                                    )
                                }
                                add(
                                    queueMediaItem(
                                        "${MusicService.PLAYLIST}/${PlaylistEntity.DOWNLOADED_PLAYLIST_ID}",
                                        context.getString(R.string.downloaded_songs),
                                        context.resources.getQuantityString(
                                            R.plurals.n_song,
                                            downloadedSongCount,
                                            downloadedSongCount,
                                        ),
                                        drawableUri(R.drawable.download),
                                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                        browsable = false,
                                    ),
                                )
                            } +
                                database
                                    .playlists(PlaylistSortType.CUSTOM, descending = false)
                                    .first()
                                    .filter { playlist ->
                                        // The account copy of "Liked more songs" goes with the item above.
                                        likedMoreOffered ||
                                            !isLikedMoreAccountPlaylist(playlist.playlist.browseId, likedMoreAccountPlaylistId)
                                    }.map { playlist ->
                                    queueMediaItem(
                                        "${MusicService.PLAYLIST}/${playlist.id}",
                                        playlist.playlist.name,
                                        context.resources.getQuantityString(
                                            R.plurals.n_song,
                                            playlist.songCount,
                                            playlist.songCount,
                                        ),
                                        playlist.thumbnails.firstOrNull()?.toUri(),
                                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                        browsable = false,
                                    )
                                }
                        }

                        else -> {
                            when {
                                resolvedParentId.startsWith("$AUTO_FOLDER_PREFIX/") -> autoFolderChildren(resolvedParentId)
                                resolvedParentId.startsWith("${MusicService.HOME_SHELF}/") -> {
                                    homeShelfChildren(resolvedParentId)
                                        .ifEmpty { homeShelfFallbackChildren(resolvedParentId) }
                                }

                                resolvedParentId.startsWith("${MusicService.ONLINE_ALBUM}/") -> {
                                    onlineAlbumChildren(resolvedParentId)
                                }

                                resolvedParentId.startsWith("${MusicService.ONLINE_ARTIST}/") -> {
                                    onlineArtistChildren(resolvedParentId)
                                }

                                resolvedParentId.startsWith("${MusicService.HOME_REMOTE_SHELF}/") -> {
                                    homeRemoteShelfChildren(resolvedParentId)
                                }

                                resolvedParentId.startsWith("${MusicService.ARTIST}/") -> {
                                    database
                                        .artistSongsByCreateDateAsc(resolvedParentId.removePrefix("${MusicService.ARTIST}/"))
                                        .first()
                                        .map {
                                            it.toMediaItem(resolvedParentId)
                                        }
                                }

                                resolvedParentId.startsWith("${MusicService.ALBUM}/") -> {
                                    database
                                        .albumSongs(resolvedParentId.removePrefix("${MusicService.ALBUM}/"))
                                        .first()
                                        .map {
                                            it.toMediaItem(resolvedParentId)
                                        }
                                }

                                resolvedParentId.startsWith("${MusicService.PLAYLIST}/") -> {
                                    playlistChildren(
                                        session = session,
                                        parentId = resolvedParentId,
                                    )
                                }

                                resolvedParentId.startsWith("${MusicService.ONLINE_PLAYLIST}/") -> {
                                    onlinePlaylistChildren(resolvedParentId)
                                }

                                else -> {
                                    emptyList()
                                }
                            }
                        }
                    }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            scope.future(Dispatchers.IO) {
                // See onGetChildren: only a stale car-side tree still uses folder-scoped item IDs.
                val resolvedMediaId = autoFolderItemRedirect(mediaId) ?: mediaId
                when {
                    resolvedMediaId == MusicService.ROOT -> {
                        LibraryResult.ofItem(
                            MediaItem
                                .Builder()
                                .setMediaId(MusicService.ROOT)
                                .setMediaMetadata(
                                    MediaMetadata
                                        .Builder()
                                        .setIsPlayable(false)
                                        .setIsBrowsable(true)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                                        .setExtras(browsableExtras())
                                        .build(),
                                ).build(),
                            null,
                        )
                    }

                    resolvedMediaId.pathSegments().lastOrNull() == AUTO_ACTION_PLAY_ALL -> {
                        LibraryResult.ofItem(playAllMediaItem(resolvedMediaId.substringBeforeLast('/')), null)
                    }

                    resolvedMediaId.startsWith("$AUTO_FOLDER_PREFIX/") &&
                        resolvedMediaId.pathSegments().lastOrNull() in AUTO_FOLDER_ACTIONS -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                resolvedMediaId,
                                context.getString(R.string.play),
                                null,
                                drawableUri(R.drawable.play),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                browsable = false,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId.startsWith("$AUTO_FOLDER_PREFIX/") -> {
                        autoFolderItem(resolvedMediaId)?.let { LibraryResult.ofItem(it, null) }
                            ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }

                    resolvedMediaId == MusicService.HOME -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.HOME,
                                context.getString(R.string.home),
                                null,
                                drawableUri(R.drawable.home_filled),
                                MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_QUICK_PICKS -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.HOME_QUICK_PICKS,
                                context.getString(R.string.quick_picks),
                                null,
                                drawableUri(R.drawable.playlist_play),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_FORGOTTEN_FAVORITES -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.HOME_FORGOTTEN_FAVORITES,
                                context.getString(R.string.forgotten_favorites),
                                null,
                                drawableUri(R.drawable.favorite),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_KEEP_LISTENING -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.HOME_KEEP_LISTENING,
                                context.getString(R.string.keep_listening),
                                null,
                                drawableUri(R.drawable.history),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_SUGGESTED_SONGS -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.HOME_SUGGESTED_SONGS,
                                context.getString(R.string.android_auto_suggested_songs),
                                null,
                                drawableUri(R.drawable.music_note),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_MIXES_AND_RADIOS -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.HOME_MIXES_AND_RADIOS,
                                context.getString(R.string.android_auto_mixes_and_radios),
                                null,
                                drawableUri(R.drawable.radio),
                                MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.SONG -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.SONG,
                                context.getString(R.string.songs),
                                null,
                                drawableUri(R.drawable.music_note),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_SPEED_DIAL -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.HOME_SPEED_DIAL,
                                context.getString(R.string.speed_dial),
                                null,
                                drawableUri(R.drawable.trending_up),
                                MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_ACCOUNT_PLAYLISTS -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.HOME_ACCOUNT_PLAYLISTS,
                                context.getString(R.string.your_youtube_playlists),
                                null,
                                drawableUri(R.drawable.queue_music),
                                MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.HOME_SIMILAR_RECOMMENDATIONS -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.HOME_SIMILAR_RECOMMENDATIONS,
                                context.getString(R.string.home_section_similar_recommendations),
                                null,
                                drawableUri(R.drawable.artist),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.CACHED -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.CACHED,
                                context.getString(R.string.cached_playlist),
                                null,
                                drawableUri(R.drawable.cached),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.LOCAL -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.LOCAL,
                                context.getString(R.string.local_files),
                                null,
                                drawableUri(R.drawable.storage),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.TOP -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.TOP,
                                context.getString(R.string.my_top),
                                null,
                                drawableUri(R.drawable.trending_up),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId.startsWith("${MusicService.HOME_SHELF}/") -> {
                        val key = homeShelfKey(resolvedMediaId)
                        val section = key?.let(::homeSnapshotSection)
                        val itemId = AutoMediaId.songId(resolvedMediaId, index = 2)
                        when {
                            key == null -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)

                            itemId != null ->
                                section
                                    ?.items
                                    ?.firstOrNull { it.id == itemId }
                                    ?.let {
                                        LibraryResult.ofItem(
                                            it.toMediaItem(resolvedMediaId.substringBeforeLast('/')),
                                            null,
                                        )
                                    } ?: homeShelfFallbackChildren(resolvedMediaId.substringBeforeLast('/'))
                                        .firstOrNull { it.songIdentity(resolvedMediaId.substringBeforeLast('/')) == itemId }
                                        ?.let { LibraryResult.ofItem(it, null) }
                                        ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)

                            else ->
                                LibraryResult.ofItem(
                                    if (section != null && section.children.isEmpty() &&
                                        (key != HomeSectionKeys.SIMILAR_RECOMMENDATIONS || homeSnapshot().autoSimilarSections().isEmpty()) &&
                                        section.items.isNotEmpty() && section.items.all { it.type.isSong }
                                    ) {
                                        queueMediaItem(resolvedMediaId, homeShelfTitle(section), null,
                                            drawableUri(homeSectionIconRes(key)), browsable = false)
                                    } else {
                                        browsableMediaItem(resolvedMediaId,
                                            section?.let(::homeShelfTitle)
                                                ?: homeSectionTitleRes(key)?.let(context::getString)
                                                ?: HomeSectionKeys.remoteTitle(key),
                                            null, drawableUri(homeSectionIconRes(key)), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                                    },
                                    null,
                                )
                        }
                    }

                    resolvedMediaId.startsWith("${MusicService.ONLINE_ALBUM}/") ||
                        resolvedMediaId.startsWith("${MusicService.ONLINE_ARTIST}/") -> {
                        val songId = AutoMediaId.songId(resolvedMediaId, index = 2)
                        val parentId = resolvedMediaId.substringBeforeLast('/')
                        if (songId == null) {
                            LibraryResult.ofItem(
                                queueMediaItem(
                                    resolvedMediaId,
                                    context.getString(R.string.songs),
                                    null,
                                    drawableUri(R.drawable.music_note),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                                null,
                            )
                        } else {
                            onlineSearchItemCache[songId]
                                ?.buildUpon()
                                ?.setMediaId(resolvedMediaId)
                                ?.build()
                                ?.let { LibraryResult.ofItem(it, null) }
                                ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                        }
                    }

                    resolvedMediaId.startsWith("${MusicService.HOME_REMOTE_SHELF}/") -> {
                        val key = remoteShelfKey(resolvedMediaId)
                        val songId = resolvedMediaId.pathSegments().getOrNull(2)
                        when {
                            key == null -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                            songId == null ->
                                LibraryResult.ofItem(
                                    browsableMediaItem(
                                        resolvedMediaId,
                                        HomeSectionKeys.remoteTitle(key),
                                        null,
                                        drawableUri(R.drawable.list),
                                        MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                                    ),
                                    null,
                                )

                            else ->
                                homeRemoteShelfSongs(resolvedMediaId.substringBeforeLast('/'))
                                    .firstOrNull { it.id == songId }
                                    ?.let {
                                        LibraryResult.ofItem(
                                            it.toMediaItem(resolvedMediaId.substringBeforeLast('/')),
                                            null,
                                        )
                                    } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                        }
                    }

                    resolvedMediaId == MusicService.QUICK_PICKS -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.QUICK_PICKS,
                                context.getString(R.string.quick_picks),
                                null,
                                drawableUri(R.drawable.playlist_play),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.RECENT -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.RECENT,
                                context.getString(R.string.history),
                                null,
                                drawableUri(R.drawable.history),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.LIKED -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.LIKED,
                                context.getString(R.string.liked_songs),
                                null,
                                drawableUri(R.drawable.favorite),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.DOWNLOADED -> {
                        LibraryResult.ofItem(
                            queueMediaItem(
                                MusicService.DOWNLOADED,
                                context.getString(R.string.downloaded_songs),
                                null,
                                drawableUri(R.drawable.download),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.ARTIST -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.ARTIST,
                                context.getString(R.string.artists),
                                null,
                                drawableUri(R.drawable.artist),
                                MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.ALBUM -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.ALBUM,
                                context.getString(R.string.albums),
                                null,
                                drawableUri(R.drawable.album),
                                MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId == MusicService.PLAYLIST -> {
                        LibraryResult.ofItem(
                            browsableMediaItem(
                                MusicService.PLAYLIST,
                                context.getString(R.string.playlists),
                                null,
                                drawableUri(R.drawable.queue_music),
                                MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                            ),
                            null,
                        )
                    }

                    resolvedMediaId.startsWith("${MusicService.ONLINE_PLAYLIST}/") -> {
                        onlinePlaylistItem(resolvedMediaId)?.let {
                            LibraryResult.ofItem(it, null)
                        } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }

                    resolvedMediaId.isAutoQueueSongPath() -> {
                        autoQueueSongPathItem(resolvedMediaId)?.let {
                            LibraryResult.ofItem(it, null)
                        } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }

                    resolvedMediaId == MusicService.SONG -> {
                        LibraryResult.ofItem(
                            queueMediaItem(MusicService.SONG, context.getString(R.string.songs), null,
                                drawableUri(R.drawable.music_note), browsable = false), null,
                        )
                    }

                    resolvedMediaId.startsWith("${MusicService.SONG}/") -> {
                        database.song(resolvedMediaId.removePrefix("${MusicService.SONG}/")).first()?.let {
                            LibraryResult.ofItem(it.toMediaItem(MusicService.SONG), null)
                        } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }

                    resolvedMediaId.startsWith("${MusicService.ARTIST}/") -> {
                        database.artist(resolvedMediaId.removePrefix("${MusicService.ARTIST}/")).first()?.let { artist ->
                            LibraryResult.ofItem(
                                queueMediaItem(
                                    "${MusicService.ARTIST}/${artist.id}",
                                    artist.title,
                                    context.resources.getQuantityString(
                                        R.plurals.n_song,
                                        artist.songCount,
                                        artist.songCount,
                                    ),
                                    artist.thumbnailUrl?.toUri(),
                                    MediaMetadata.MEDIA_TYPE_ARTIST,
                                    browsable = false,
                                ),
                                null,
                            )
                        } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }

                    resolvedMediaId.startsWith("${MusicService.ALBUM}/") -> {
                        database.album(resolvedMediaId.removePrefix("${MusicService.ALBUM}/")).first()?.let { album ->
                            LibraryResult.ofItem(
                                queueMediaItem(
                                    "${MusicService.ALBUM}/${album.id}",
                                    album.title,
                                    album.artists.joinToString { it.name },
                                    album.thumbnailUrl?.toUri(),
                                    MediaMetadata.MEDIA_TYPE_ALBUM,
                                    browsable = false,
                                ),
                                null,
                            )
                        } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }

                    resolvedMediaId.startsWith("${MusicService.PLAYLIST}/") -> {
                        playlistItem(resolvedMediaId)?.let {
                            LibraryResult.ofItem(it, null)
                        } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }

                    else -> {
                        onlineSearchItemCache[resolvedMediaId]?.let {
                            LibraryResult.ofItem(it, null)
                        } ?: database.song(resolvedMediaId).first()?.toMediaItem()?.let {
                            LibraryResult.ofItem(it, null)
                        } ?: LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
                    }
                }
            }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            scope.future(Dispatchers.IO) {
                // Play from Android Auto
                // Playing a result keeps the search results open behind the player, so it counts as
                // search activity and keeps browse refreshes held back.
                if (isShowingAutoSearch(controller)) markAutoSearchActive(controller)
                val defaultResult =
                    MediaSession.MediaItemsWithStartPosition(emptyList(), startIndex, startPositionMs)
                val firstItem = mediaItems.firstOrNull() ?: return@future defaultResult
                val voiceQuery =
                    firstItem.requestMetadata.searchQuery
                        ?.trim()
                        .orEmpty()
                val voiceRequest = VoiceSearchRequest.from(voiceQuery, firstItem.requestMetadata.extras)
                if (!voiceRequest.isResume) {
                    val voiceExtras = firstItem.requestMetadata.extras
                    val searchQueue =
                        try {
                            resolveVoiceMediaItems(voiceQuery, extras = voiceExtras)
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (error: Throwable) {
                            // Already archived by the resolver. Returning an empty queue reads as
                            // "nothing found" in the car; a failed future reads as a broken app.
                            emptyList()
                        }
                    if (searchQueue.isNotEmpty()) {
                        val queueName =
                            VoiceSearchQuery.from(voiceQuery, voiceExtras).queueName()
                                ?: voiceRequest.name
                        withContext(Dispatchers.Main.immediate) {
                            onAutoQueueStarted(AutoQueueContext(queueName, finite = true))
                        }
                        return@future MediaSession.MediaItemsWithStartPosition(
                            searchQueue,
                            0,
                            startPositionMs,
                        )
                    }
                    // A spoken request that matched nothing must not fall through to the browse
                    // path below, where an unrecognised media ID would clear the queue instead.
                    return@future defaultResult
                } else if (firstItem.requestMetadata.searchQuery != null) {
                    return@future onPlaybackResumption(mediaSession, controller).await()
                }
                // A folder entry carries its destination's media ID, so only a stale tree cached by
                // the car still asks to play a folder-scoped one.
                val resolvedMediaId = autoFolderItemRedirect(firstItem.mediaId) ?: firstItem.mediaId
                if (resolvedMediaId.pathSegments().lastOrNull() == AUTO_ACTION_PLAY_ALL) {
                    // "Play" row of a folder that mixes songs with sub-folders or playlists: queue
                    // every song it holds, sub-items included, in the order listed, from the first.
                    // With "Permanent shuffle" on, the collected songs are shuffled instead, like
                    // every queue started in the app.
                    notifyFolderSongsLoading(mediaSession, controller)
                    val songs =
                        collectPlayAllSongs(mediaSession, resolvedMediaId.substringBeforeLast('/'))
                            .let { if (permanentShuffleEnabled()) it.shuffled() else it }
                    if (songs.isEmpty()) return@future defaultResult
                    withContext(Dispatchers.Main.immediate) {
                        // The queue is already in play order; a player shuffle on top would make
                        // the car's queue differ from what plays.
                        mediaSession.player.shuffleModeEnabled = false
                    }
                    return@future MediaSession.MediaItemsWithStartPosition(songs, 0, 0L)
                }
                val path = resolvedMediaId.split("/").filter { it.isNotBlank() }
                when (path.firstOrNull()) {
                    AUTO_FOLDER_PREFIX -> {
                        // Shuffle every song held by a custom folder or sub-folder, including nested items.
                        val action = path.lastOrNull()
                        if (action !in AUTO_FOLDER_ACTIONS) return@future defaultResult
                        val folderId = path.getOrNull(1) ?: return@future defaultResult
                        // auto_folder/<folderId>/<action>
                        //   or auto_folder/<folderId>/<subId>/<action>
                        val subId = if (path.size >= 4) path.getOrNull(2) else null
                        // "Shuffle" always shuffles; "Play" keeps the listed order unless
                        // "Permanent shuffle" is on.
                        val shuffle = action == AUTO_FOLDER_ACTION_SHUFFLE || permanentShuffleEnabled()
                        notifyFolderSongsLoading(mediaSession, controller)
                        val songs =
                            autoFolderSongs(folderId, subId)
                                .let { if (shuffle) it.shuffled() else it }
                        if (songs.isEmpty()) return@future defaultResult
                        withContext(Dispatchers.Main.immediate) {
                            // The queue is already randomized; a second player shuffle would make
                            // Android Auto's displayed order differ from the actual play order.
                            mediaSession.player.shuffleModeEnabled = false
                        }
                        MediaSession.MediaItemsWithStartPosition(
                            songs.map { it.toMediaItem() },
                            0,
                            startPositionMs,
                        )
                    }

                    MusicService.HOME_QUICK_PICKS -> {
                        val songs =
                            database
                                .quickPicks()
                                .first()
                                .shuffled()
                                .take(AUTO_BROWSE_LIMIT)
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.HOME_FORGOTTEN_FAVORITES -> {
                        val songs =
                            database
                                .forgottenFavorites()
                                .first()
                                .shuffled()
                                .take(AUTO_BROWSE_LIMIT)
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.HOME_KEEP_LISTENING -> {
                        val songs = homeKeepListeningSongs()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.HOME_SUGGESTED_SONGS -> {
                        val songs = homeSuggestedSongs().map { it.toMediaItem() }
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.HOME_SIMILAR_RECOMMENDATIONS -> {
                        val songs = similarRecommendationSongs().map { it.toMediaItem() }
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.HOME_SPEED_DIAL -> {
                        val songs = speedDialSongs()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.HOME_SHELF -> {
                        val shelfId = path.getOrNull(1) ?: return@future defaultResult
                        val parentId = "${MusicService.HOME_SHELF}/$shelfId"
                        val songs =
                            homeShelfSongs(parentId)
                                .ifEmpty { homeShelfFallbackSongs(parentId) }
                        val selectedId = AutoMediaId.songId(resolvedMediaId, index = 2)
                        MediaSession.MediaItemsWithStartPosition(
                            songs,
                            selectedId?.let { id ->
                                songs
                                    .indexOfFirst { it.songIdentity(parentId) == id }
                                    .takeIf { it >= 0 }
                            } ?: 0,
                            startPositionMs,
                        )
                    }

                    MusicService.ONLINE_ALBUM, MusicService.ONLINE_ARTIST -> {
                        val browseId = path.getOrNull(1) ?: return@future defaultResult
                        val parentId = "${path.first()}/$browseId"
                        val songs =
                            if (path.first() == MusicService.ONLINE_ALBUM) {
                                onlineAlbumSongs(parentId)
                            } else {
                                onlineArtistSongs(parentId)
                            }.map { it.toMediaItem() }
                        songs.toMediaItemsWithStartPosition(
                            AutoMediaId.songId(resolvedMediaId, index = 2),
                            startPositionMs,
                        )
                    }

                    MusicService.HOME_REMOTE_SHELF -> {
                        val shelfId = path.getOrNull(1) ?: return@future defaultResult
                        val songs =
                            homeRemoteShelfSongs("${MusicService.HOME_REMOTE_SHELF}/$shelfId")
                                .map { it.toMediaItem() }
                        songs.toMediaItemsWithStartPosition(path.getOrNull(2), startPositionMs)
                    }

                    MusicService.CACHED -> {
                        val songs = cachedOnlySongs()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.LOCAL -> {
                        val songs = localFileSongs()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.TOP -> {
                        val songs = topSongs()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.QUICK_PICKS -> {
                        val songs = database.quickPicks().first()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.RECENT -> {
                        val songs = database.recentSongs(AUTO_BROWSE_LIMIT).first()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.LIKED -> {
                        val songs =
                            database
                                .likedSongs(
                                    SongSortType.CREATE_DATE,
                                    descending = true,
                                ).first()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.DOWNLOADED -> {
                        val songs = downloadedSongs().first()
                        songs.toMediaItemsWithStartPosition(path.getOrNull(1), startPositionMs)
                    }

                    MusicService.SONG -> {
                        val songId = path.getOrNull(1)
                        val allSongs = database.songsByCreateDateAsc().first()
                        MediaSession.MediaItemsWithStartPosition(
                            allSongs.map { it.toMediaItem() },
                            allSongs.indexOfFirst { it.id == songId }.takeIf { it != -1 } ?: 0,
                            startPositionMs,
                        )
                    }

                    MusicService.ARTIST -> {
                        // Without a song the artist itself was selected: play all of it from the top.
                        val songId = path.getOrNull(2)
                        val artistId = path.getOrNull(1)?.let(AutoMediaId::decode) ?: return@future defaultResult
                        val songs =
                            database.artistSongsByCreateDateAsc(artistId).first()
                                .let { if (songId == null && permanentShuffleEnabled()) it.shuffled() else it }
                        MediaSession.MediaItemsWithStartPosition(
                            songs.map { it.toMediaItem() },
                            songs.indexOfFirst { it.id == songId }.takeIf { it != -1 } ?: 0,
                            startPositionMs,
                        )
                    }

                    MusicService.ALBUM -> {
                        val songId = path.getOrNull(2)
                        val albumId = path.getOrNull(1)?.let(AutoMediaId::decode) ?: return@future defaultResult
                        val albumWithSongs =
                            database.albumWithSongs(albumId).first() ?: return@future defaultResult
                        val albumSongs =
                            albumWithSongs.songs
                                .let { if (songId == null && permanentShuffleEnabled()) it.shuffled() else it }
                        MediaSession.MediaItemsWithStartPosition(
                            albumSongs.map { it.toMediaItem() },
                            albumSongs.indexOfFirst { it.id == songId }.takeIf { it != -1 }
                                ?: 0,
                            startPositionMs,
                        )
                    }

                    MusicService.PLAYLIST -> {
                        val playlistId = path.getOrNull(1) ?: return@future defaultResult
                        val action = path.getOrNull(2)
                        if (action == PLAYLIST_ACTION_ADD_CURRENT_SONG) {
                            addCurrentSongToPlaylist(mediaSession, playlistId)
                            return@future mediaSession.currentMediaItemsWithStartPosition()
                        }
                        val sortOption =
                            if (action == PLAYLIST_ACTION_SORT) {
                                playlistSortOption(
                                    sortType = path.getOrNull(3),
                                    order = path.getOrNull(4),
                                )
                            } else {
                                null
                            }
                        val selectedSongId =
                            when {
                                sortOption != null -> path.getOrNull(5)
                                action == PLAYLIST_ACTION_SHUFFLE -> path.getOrNull(3)
                                else -> path.getOrNull(2)
                            }
                        // Selecting the playlist itself (no song picked) follows "Permanent shuffle".
                        val shuffle =
                            action == PLAYLIST_ACTION_SHUFFLE ||
                                (selectedSongId == null && sortOption == null && permanentShuffleEnabled())
                        val songs =
                            playlistSongs(
                                playlistId = playlistId,
                                sortOption = sortOption,
                            ).let { songs ->
                                if (shuffle) songs.shuffled() else songs
                            }
                        if (shuffle) {
                            withContext(Dispatchers.Main.immediate) {
                                mediaSession.player.shuffleModeEnabled = false
                            }
                        }
                        MediaSession.MediaItemsWithStartPosition(
                            songs.map { it.toMediaItem() },
                            selectedSongId?.let { songId ->
                                songs.indexOfFirst { it.id == songId }.takeIf { it != -1 }
                            } ?: 0,
                            startPositionMs,
                        )
                    }

                    MusicService.ONLINE_PLAYLIST -> {
                        val playlistId = path.getOrNull(1) ?: return@future defaultResult
                        val action = path.getOrNull(2)
                        val selectedSongId =
                            if (action == PLAYLIST_ACTION_SHUFFLE) path.getOrNull(3) else path.getOrNull(2)
                        // Selecting the playlist itself (no song picked) follows "Permanent shuffle".
                        val shuffle =
                            action == PLAYLIST_ACTION_SHUFFLE ||
                                (selectedSongId == null && permanentShuffleEnabled())
                        val songs =
                            onlinePlaylistSongs(playlistId).let { songs ->
                                if (shuffle) songs.shuffled() else songs
                            }
                        if (shuffle) {
                            withContext(Dispatchers.Main.immediate) {
                                mediaSession.player.shuffleModeEnabled = false
                            }
                        }
                        val mediaItems = songs.map { it.toMediaItem() }
                        MediaSession.MediaItemsWithStartPosition(
                            mediaItems,
                            selectedSongId?.let { songId ->
                                mediaItems.indexOfFirst { it.mediaId == songId }.takeIf { it != -1 }
                            } ?: 0,
                            startPositionMs,
                        )
                    }

                    else -> {
                        val directMediaId = firstItem.mediaId.trim()
                        if (directMediaId.isNotBlank() && !directMediaId.contains("/")) {
                            val selectedItem = onlineSearchItemCache[directMediaId] ?: firstItem
                            return@future MediaSession.MediaItemsWithStartPosition(
                                listOf(selectedItem),
                                0,
                                startPositionMs,
                            )
                        }

                        val query =
                            firstItem.requestMetadata.searchQuery
                                ?.trim()
                                .orEmpty()
                        if (query.isBlank()) return@future defaultResult

                        val matchedSongs = database.searchSongs(query, previewSize = 50).first()
                        val songId = matchedSongs.firstOrNull()?.id ?: return@future defaultResult
                        val allSongs = database.songsByCreateDateAsc().first()
                        MediaSession.MediaItemsWithStartPosition(
                            allSongs.map { it.toMediaItem() },
                            allSongs.indexOfFirst { it.id == songId }.takeIf { it != -1 } ?: 0,
                            startPositionMs,
                        )
                    }
                }
            }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            scope.future(Dispatchers.IO) {
                try {
                    mediaItems
                        .flatMap { item ->
                            val query =
                                item.requestMetadata.searchQuery
                                    ?.trim()
                                    .orEmpty()
                            when {
                                !VoiceSearchRequest.from(query, item.requestMetadata.extras).isResume ->
                                    resolveVoiceMediaItems(query, extras = item.requestMetadata.extras)
                                        .ifEmpty { listOf(item) }

                                item.requestMetadata.searchQuery != null ->
                                    onPlaybackResumption(mediaSession, controller).await().mediaItems

                                // Browsed category items only carry a browse path, so they are
                                // hydrated with the playable configuration before reaching the player.
                                item.mediaId.isAutoQueueSongPath() ->
                                    listOf(autoQueueSongPathItem(item.mediaId) ?: item)

                                else -> listOf(item)
                            }
                        }.toMutableList()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    Timber.tag(TAG).e(error, "Failed to resolve media items to add")
                    mediaItems
                }
            }

        private suspend fun autoQueueSongPathItem(mediaId: String): MediaItem? {
            val path = mediaId.pathSegments()
            val root = path.getOrNull(0) ?: return null
            val songId = path.getOrNull(1) ?: return null
            val parentId = mediaId.substringBeforeLast('/')
            return if (root == MusicService.HOME_SUGGESTED_SONGS) {
                onlineSearchItemCache[songId]
                    ?.buildUpon()
                    ?.setMediaId(mediaId)
                    ?.build()
                    ?: homeSuggestedSongs()
                        .firstOrNull { it.id == songId }
                        ?.toMediaItem(parentId)
            } else {
                database.song(songId).first()?.toMediaItem(parentId)
            }
        }

        private fun String.isAutoQueueSongPath(): Boolean {
            val root = pathSegments().firstOrNull() ?: return false
            return root in AUTO_QUEUE_SONG_ROOTS && contains("/")
        }

        private suspend fun playlistChildren(
            session: MediaSession,
            parentId: String,
        ): List<MediaItem> {
            val path = parentId.pathSegments()
            val playlistId = path.getOrNull(1) ?: return emptyList()
            return when (path.getOrNull(2)) {
                null -> {
                    val actionItems =
                        buildList {
                            add(
                                queueMediaItem(
                                    "$parentId/$PLAYLIST_ACTION_SHUFFLE",
                                    context.getString(R.string.shuffle),
                                    null,
                                    drawableUri(R.drawable.shuffle),
                                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                ),
                            )
                            add(
                                browsableMediaItem(
                                    "$parentId/$PLAYLIST_ACTION_SORT",
                                    context.getString(R.string.android_auto_sort_playlist),
                                    null,
                                    drawableUri(R.drawable.list),
                                    MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                                ),
                            )
                            val playlist = database.getPlaylistById(playlistId)
                            val playlistEntity = playlist?.playlist
                            val currentSongId =
                                withContext(Dispatchers.Main.immediate) {
                                    session.player.currentMediaItem
                                        ?.mediaId
                                        ?.trim()
                                }?.takeIf(String::isNotBlank)
                            val canAddCurrentSong =
                                playlistEntity != null &&
                                    playlistEntity.isEditable &&
                                    currentSongId != null &&
                                    database.checkInPlaylist(playlistId, currentSongId) == 0 &&
                                    (playlistEntity.browseId == null || !currentSongId.isLocalMediaId())
                            if (canAddCurrentSong) {
                                add(
                                    queueMediaItem(
                                        "$parentId/$PLAYLIST_ACTION_ADD_CURRENT_SONG",
                                        context.getString(R.string.add_current_song),
                                        playlistEntity?.name,
                                        drawableUri(R.drawable.playlist_add),
                                        MediaMetadata.MEDIA_TYPE_MUSIC,
                                    ),
                                )
                            }
                        }
                    actionItems + playlistSongs(playlistId).map { it.toMediaItem(parentId) }
                }

                PLAYLIST_ACTION_SORT -> {
                    if (path.size == 3) {
                        PLAYLIST_SORT_OPTIONS.map { option ->
                            queueMediaItem(
                                playlistSortPath(playlistId, option),
                                playlistSortTitle(option),
                                null,
                                drawableUri(R.drawable.list),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            )
                        }
                    } else {
                        val sortOption =
                            playlistSortOption(path.getOrNull(3), path.getOrNull(4))
                                ?: return emptyList()
                        playlistSongs(playlistId, sortOption).map { it.toMediaItem(parentId) }
                    }
                }

                PLAYLIST_ACTION_SHUFFLE -> {
                    playlistSongs(playlistId).shuffled().map { it.toMediaItem(parentId) }
                }

                else -> {
                    emptyList()
                }
            }
        }

        private suspend fun playlistItem(mediaId: String): MediaItem? {
            val path = mediaId.pathSegments()
            val playlistId = path.getOrNull(1) ?: return null
            return when (path.getOrNull(2)) {
                null -> {
                    playlistHeaderItem(playlistId)
                }

                PLAYLIST_ACTION_SHUFFLE -> {
                    if (path.size == 3) {
                        queueMediaItem(
                            mediaId,
                            context.getString(R.string.shuffle),
                            playlistHeaderItem(playlistId)?.mediaMetadata?.title?.toString(),
                            drawableUri(R.drawable.shuffle),
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        )
                    } else {
                        path.getOrNull(3)?.let { songId ->
                            database.song(songId).first()?.toMediaItem(mediaId.substringBeforeLast('/'))
                        }
                    }
                }

                PLAYLIST_ACTION_ADD_CURRENT_SONG -> {
                    queueMediaItem(
                        mediaId,
                        context.getString(R.string.add_current_song),
                        playlistHeaderItem(playlistId)?.mediaMetadata?.title?.toString(),
                        drawableUri(R.drawable.playlist_add),
                        MediaMetadata.MEDIA_TYPE_MUSIC,
                    )
                }

                PLAYLIST_ACTION_SORT -> {
                    if (path.size == 3) {
                        browsableMediaItem(
                            mediaId,
                            context.getString(R.string.android_auto_sort_playlist),
                            null,
                            drawableUri(R.drawable.list),
                            MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                        )
                    } else if (path.size > 5) {
                        path.getOrNull(5)?.let { songId ->
                            database.song(songId).first()?.toMediaItem(mediaId.substringBeforeLast('/'))
                        }
                    } else {
                        playlistSortOption(path.getOrNull(3), path.getOrNull(4))?.let { option ->
                            queueMediaItem(
                                mediaId,
                                playlistSortTitle(option),
                                playlistHeaderItem(playlistId)?.mediaMetadata?.title?.toString(),
                                drawableUri(R.drawable.list),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            )
                        }
                    }
                }

                else -> {
                    val songId =
                        if (path.getOrNull(2) == PLAYLIST_ACTION_SORT) {
                            path.getOrNull(5)
                        } else {
                            path.getOrNull(2)
                        } ?: return null
                    database.song(songId).first()?.toMediaItem(mediaId.substringBeforeLast('/'))
                }
            }
        }

        private suspend fun playlistHeaderItem(playlistId: String): MediaItem? =
            when (playlistId) {
                PlaylistEntity.LIKED_PLAYLIST_ID -> {
                    val count = database.likedSongsCount().first()
                    queueMediaItem(
                        "${MusicService.PLAYLIST}/$playlistId",
                        context.getString(R.string.liked_songs),
                        context.resources.getQuantityString(R.plurals.n_song, count, count),
                        drawableUri(R.drawable.favorite),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )
                }

                PlaylistEntity.LIKED_MORE_PLAYLIST_ID -> {
                    val count = database.likedMoreSongsCount().first()
                    queueMediaItem(
                        "${MusicService.PLAYLIST}/$playlistId",
                        context.getString(R.string.liked_more_songs),
                        context.resources.getQuantityString(R.plurals.n_song, count, count),
                        drawableUri(R.drawable.favorite_add),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )
                }

                PlaylistEntity.DOWNLOADED_PLAYLIST_ID -> {
                    val count = downloadUtil.downloads.value.size
                    queueMediaItem(
                        "${MusicService.PLAYLIST}/$playlistId",
                        context.getString(R.string.downloaded_songs),
                        context.resources.getQuantityString(R.plurals.n_song, count, count),
                        drawableUri(R.drawable.download),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )
                }

                PlaylistEntity.CACHED_PLAYLIST_ID -> {
                    val count = cachedOnlySongs().size
                    queueMediaItem(
                        "${MusicService.PLAYLIST}/$playlistId",
                        context.getString(R.string.cached_songs),
                        context.resources.getQuantityString(R.plurals.n_song, count, count),
                        drawableUri(R.drawable.cached),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )
                }

                PlaylistEntity.LOCAL_FILES_PLAYLIST_ID -> {
                    val count = localFileSongs().size
                    queueMediaItem(
                        "${MusicService.PLAYLIST}/$playlistId",
                        context.getString(R.string.local_songs),
                        context.resources.getQuantityString(R.plurals.n_song, count, count),
                        drawableUri(R.drawable.storage),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )
                }

                else -> {
                    database.playlist(playlistId).first()?.let { playlist ->
                        queueMediaItem(
                            "${MusicService.PLAYLIST}/${playlist.id}",
                            playlist.title,
                            context.resources.getQuantityString(
                                R.plurals.n_song,
                                playlist.songCount,
                                playlist.songCount,
                            ),
                            playlist.thumbnails.firstOrNull()?.toUri(),
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            browsable = false,
                        )
                    }
                }
            }

        private suspend fun playlistSongs(
            playlistId: String,
            sortOption: AutoPlaylistSortOption? = null,
        ): List<Song> =
            when (playlistId) {
                PlaylistEntity.LIKED_PLAYLIST_ID -> {
                    val songSortType = sortOption?.sortType?.toSongSortType() ?: SongSortType.CREATE_DATE
                    database
                        .likedSongs(
                            songSortType,
                            descending = sortOption?.descending ?: true,
                        ).first()
                }

                PlaylistEntity.LIKED_MORE_PLAYLIST_ID -> {
                    val songSortType = sortOption?.sortType?.toSongSortType() ?: SongSortType.CREATE_DATE
                    database
                        .likedMoreSongs(
                            songSortType,
                            descending = sortOption?.descending ?: true,
                        ).first()
                }

                PlaylistEntity.DOWNLOADED_PLAYLIST_ID -> {
                    sortDownloadedSongs(downloadedSongs().first(), sortOption)
                }

                // Reached from the "From your library" Home shelf, which lists these collections.
                PlaylistEntity.CACHED_PLAYLIST_ID -> cachedOnlySongs()

                PlaylistEntity.LOCAL_FILES_PLAYLIST_ID -> localFileSongs()

                else -> {
                    database
                        .playlistSongs(playlistId)
                        .first()
                        .sortedPlaylistSongs(sortOption)
                        .map { it.song }
                }
            }

        private fun sortDownloadedSongs(
            songs: List<Song>,
            sortOption: AutoPlaylistSortOption?,
        ): List<Song> {
            val option = sortOption ?: return songs
            val sorted =
                when (option.sortType) {
                    PlaylistSongSortType.CUSTOM,
                    PlaylistSongSortType.CREATE_DATE,
                    -> {
                        songs.sortedBy { it.song.dateDownload ?: it.song.inLibrary ?: LocalDateTime.MIN }
                    }

                    PlaylistSongSortType.NAME -> {
                        songs.sortedWith(songTitleComparator())
                    }

                    PlaylistSongSortType.ARTIST -> {
                        songs.sortedWith(songArtistComparator())
                    }

                    PlaylistSongSortType.PLAY_TIME -> {
                        songs.sortedBy { it.song.totalPlayTime }
                    }
                }
            return if (option.descending && option.sortType != PlaylistSongSortType.CUSTOM) {
                sorted.asReversed()
            } else {
                sorted
            }
        }

        private fun List<PlaylistSong>.sortedPlaylistSongs(sortOption: AutoPlaylistSortOption?): List<PlaylistSong> {
            val option = sortOption ?: return sortedWith(compareBy({ it.map.position }, { it.map.id }))
            val sorted =
                when (option.sortType) {
                    PlaylistSongSortType.CUSTOM -> {
                        sortedWith(compareBy({ it.map.position }, { it.map.id }))
                    }

                    PlaylistSongSortType.CREATE_DATE -> {
                        sortedWith(compareBy({ it.map.id }, { it.map.position }))
                    }

                    PlaylistSongSortType.NAME -> {
                        sortedWith(compareBy(songTitleCollator()) { it.song.song.title })
                    }

                    PlaylistSongSortType.ARTIST -> {
                        sortedWith(
                            compareBy(songTitleCollator()) { playlistSong ->
                                playlistSong.song.artists.joinToString("") { artist -> artist.name }
                            },
                        )
                    }

                    PlaylistSongSortType.PLAY_TIME -> {
                        sortedBy { it.song.song.totalPlayTime }
                    }
                }
            return if (option.descending && option.sortType != PlaylistSongSortType.CUSTOM) {
                sorted.asReversed()
            } else {
                sorted
            }
        }

        private suspend fun homeKeepListeningSongs(): List<Song> {
            val fromTimestamp = System.currentTimeMillis() - HOME_RECENT_WINDOW_MS
            return database
                .mostPlayedSongs(fromTimestamp, limit = AUTO_BROWSE_LIMIT, offset = 0)
                .first()
                .ifEmpty { database.recentSongs(AUTO_BROWSE_LIMIT).first() }
        }

        private suspend fun homeSuggestedSongs(): List<SongItem> {
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            return YouTube
                .home()
                .getOrNull()
                ?.sections
                .orEmpty()
                .flatMap { it.items }
                .filterExplicit(hideExplicit)
                .filterVideo(hideVideo)
                .filterIsInstance<SongItem>()
                .distinctBy { it.id }
                .take(AUTO_BROWSE_LIMIT)
                .onEach { onlineSearchItemCache[it.id] = it.toMediaItem() }
        }

        private suspend fun homeMixesAndRadios(): List<MediaItem> {
            val localPlaylists =
                database
                    .playlists(PlaylistSortType.LAST_UPDATED, descending = true)
                    .first()
                    .take(AUTO_HOME_PLAYLIST_LIMIT)
                    .map { playlist ->
                        queueMediaItem(
                            "${MusicService.PLAYLIST}/${playlist.id}",
                            playlist.playlist.name,
                            context.resources.getQuantityString(
                                R.plurals.n_song,
                                playlist.songCount,
                                playlist.songCount,
                            ),
                            playlist.thumbnails.firstOrNull()?.toUri(),
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            browsable = false,
                        )
                    }
            val onlinePlaylists = homeOnlinePlaylists()
            return localPlaylists + onlinePlaylists
        }

        private suspend fun homeOnlinePlaylists(): List<MediaItem> {
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            return YouTube
                .home()
                .getOrNull()
                ?.sections
                .orEmpty()
                .flatMap { it.items }
                .filterExplicit(hideExplicit)
                .filterVideo(hideVideo)
                .filterIsInstance<PlaylistItem>()
                .distinctBy { it.id }
                .take(AUTO_HOME_PLAYLIST_LIMIT)
                .map { playlist ->
                    queueMediaItem(
                        "${MusicService.ONLINE_PLAYLIST}/${playlist.id}",
                        onlinePlaylistTitle(playlist.id, playlist.title),
                        onlinePlaylistSubtitle(playlist.id, playlist.songCountText ?: playlist.author?.name),
                        playlist.thumbnail?.toUri(),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )
                }
        }

        /** An online playlist's title in the car: YouTube's "Liked Music" reads as "Liked songs". */
        private fun onlinePlaylistTitle(
            id: String,
            title: String,
        ): String = likedMusicAwareTitle(id, title, context.getString(R.string.liked_songs))

        /** An online playlist's subtitle in the car, without the liked-songs "Auto playlist" tag. */
        private fun onlinePlaylistSubtitle(
            id: String,
            subtitle: String?,
        ): String? = likedMusicAwareSubtitle(id, subtitle)

        /**
         * Parses the stored snapshot at most once per version of it.
         *
         * Every browse request resolves the folder tree, which needs the snapshot, and re-parsing a
         * feed's worth of JSON per request is work the car pays for as latency.
         */
        private fun homeSnapshot(): List<HomeSnapshotSection> {
            val raw = context.dataStore.get(HomeContentSnapshotKey, "")
            cachedHomeSnapshot?.takeIf { it.first == raw }?.let { return it.second }
            val parsed = deserializeHomeContentSnapshot(raw)
            cachedHomeSnapshot = raw to parsed
            return parsed
        }

        /**
         * Whether Home has recorded its shelves. A recorded snapshot without shelves is an empty
         * Home, which is different from Home never having been opened.
         */
        private fun isHomeSnapshotReported(): Boolean =
            context.dataStore.get(HomeContentSnapshotKey, "").isNotBlank()

        private suspend fun hydrateHomeForAuto() {
            // A phone snapshot is authoritative, including its mixed shelves and recommendation groups,
            // and including an empty one: the car must not fill a Home that the phone shows empty.
            if (homeHydrationStarted || isHomeSnapshotReported()) return
            homeHydrationMutex.withLock {
                if (homeHydrationStarted || isHomeSnapshotReported()) return
                runCatching {
                    val page = YouTube.home().getOrThrow()
                    val complete = loadHomeFeedContinuations(page) { continuation ->
                        YouTube.home(continuation).getOrElse { error ->
                            if (error is CancellationException) throw error
                            null
                        }
                    }
                    val quickPicksLabel = context.getString(R.string.quick_picks)
                    val reserved = reservedHomeSectionTitles(context::getString)
                    val remoteSections = complete.sections.filterNot {
                        isDuplicateHomeShelfTitle(it.title, quickPicksLabel, reserved)
                    }
                    val remoteKeys = HomeSectionKeys.remoteKeys(remoteSections.map { it.title })
                    val sections = remoteSections.mapIndexedNotNull { index, section ->
                        val items = section.items.mapNotNull { it.toSnapshotItemForAuto() }
                        items.takeIf { it.isNotEmpty() }?.let {
                            HomeSnapshotSection(remoteKeys[index], section.title, it)
                        }
                    }.toMutableList()
                    sections.addAll(0, homeSnapshot().filterNot {
                        HomeSectionKeys.isRemote(it.key) || it.key == HomeSectionKeys.QUICK_PICKS
                    })
                    val quickPicks = database.quickPicks().first().take(AUTO_BROWSE_LIMIT).map { song ->
                        HomeSnapshotItem(
                            HomeSnapshotItemType.LOCAL_SONG,
                            song.id,
                            song.title,
                            song.artists.joinToString { it.name },
                            song.thumbnailUrl,
                        )
                    }
                    if (quickPicks.isNotEmpty()) {
                        sections.add(0, HomeSnapshotSection(HomeSectionKeys.QUICK_PICKS, null, quickPicks))
                    }
                    if (sections.none { it.key == HomeSectionKeys.FORGOTTEN_FAVORITES }) {
                        val forgotten = database.forgottenFavorites().first().take(AUTO_BROWSE_LIMIT).map { song ->
                            HomeSnapshotItem(
                                HomeSnapshotItemType.LOCAL_SONG,
                                song.id,
                                song.title,
                                song.artists.joinToString { it.name },
                                song.thumbnailUrl,
                            )
                        }
                        if (forgotten.isNotEmpty()) {
                            sections.add(HomeSnapshotSection(HomeSectionKeys.FORGOTTEN_FAVORITES, null, forgotten))
                        }
                    }
                    if (sections.isNotEmpty()) context.dataStore.edit { preferences ->
                        // The phone may publish while the network request is in flight.
                        if (!preferences[HomeContentSnapshotKey].isNullOrBlank()) return@edit
                        preferences[HomeContentSnapshotKey] = serializeHomeContentSnapshot(sections)
                        preferences[HomeSectionCatalogKey] = serializeHomeSectionCatalog(
                            sections.map { HomeSectionDescriptor(it.key, it.title) },
                        )
                    }
                    cachedHomeSnapshot = null
                    homeHydrationStarted = true
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    Timber.tag(TAG).e(error, "Failed to hydrate Android Auto Home")
                }
            }
        }

        private fun moe.rukamori.archivetune.innertube.models.YTItem.toSnapshotItemForAuto(): HomeSnapshotItem? =
            when (this) {
                is SongItem -> HomeSnapshotItem(HomeSnapshotItemType.ONLINE_SONG, id, title, artists.joinToString { it.name }, thumbnail)
                is AlbumItem -> HomeSnapshotItem(HomeSnapshotItemType.ONLINE_ALBUM, browseId, title, artists?.joinToString { it.name }, thumbnail)
                is ArtistItem -> HomeSnapshotItem(HomeSnapshotItemType.ONLINE_ARTIST, id, title, subscriberCountText, thumbnail)
                is PlaylistItem -> {
                    playEndpoint?.let { homePlaylistEndpoints[id.removePrefix("VL")] = it }
                    HomeSnapshotItem(
                        HomeSnapshotItemType.ONLINE_PLAYLIST, id, title, songCountText ?: author?.name, thumbnail,
                        playEndpoint = playEndpoint,
                    )
                }
                else -> null
            }

        private fun homeShelfKey(mediaId: String): String? =
            if (mediaId.startsWith("${MusicService.HOME_SHELF}/")) {
                mediaId.pathSegments().getOrNull(1)?.let(AutoMediaId::decode)
            } else {
                null
            }

        private fun homeSnapshotSection(key: String): HomeSnapshotSection? =
            homeSnapshot().autoHomeSections().firstOrNull { it.key == key }

        private fun homeShelfTitle(section: HomeSnapshotSection): String =
            section.title?.takeIf(String::isNotBlank)
                ?: homeSectionTitleRes(section.key)?.let(context::getString)
                ?: HomeSectionKeys.remoteTitle(section.key)

        /**
         * Replays one Home shelf exactly as the phone drew it.
         *
         * Each entry is published under the media ID of the destination that can actually serve it,
         * so a row the car shows is always a row the car can open or play.
         */
        private fun homeShelfChildren(parentId: String): List<MediaItem> {
            val key = homeShelfKey(parentId) ?: return emptyList()
            val section = homeSnapshotSection(key)
            val subSections = if (key == HomeSectionKeys.SIMILAR_RECOMMENDATIONS) {
                homeSnapshot().autoSimilarSections()
            } else {
                section?.children.orEmpty()
            }
            // Feed order — sub-sections first, then this shelf's own items — each tagged with the
            // stable key the Settings shelf editor addresses it by, so the user's overrides map back.
            val entries: List<Pair<String, MediaItem>> =
                subSections.map { child ->
                    val childId = "${MusicService.HOME_SHELF}/${AutoMediaId.encode(child.key)}"
                    child.key to if (child.children.isEmpty() && child.items.isNotEmpty() && child.items.all { it.type.isSong }) {
                        queueMediaItem(childId, homeShelfTitle(child), null, child.items.firstOrNull()?.thumbnailUrl?.toUri(), browsable = false)
                    } else {
                        browsableMediaItem(childId, homeShelfTitle(child), null,
                            child.items.firstOrNull()?.thumbnailUrl?.toUri(), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    }
                } + section?.items.orEmpty().map { item ->
                    "${item.type}:${item.id}" to item.toMediaItem(parentId)
                }
            // Apply the per-child visibility and order chosen on the shelf's Settings screen. With no
            // overrides stored this is a no-op, so the car still replays the shelf in feed order.
            val hidden = context.dataStore.get(AutoHomeChildHiddenKey, emptySet<String>())
            val storedOrder =
                deserializeAutoHomeChildOrder(context.dataStore.get(AutoHomeChildOrderKey, ""))[key].orEmpty()
            val visible = entries.filterNot { it.first in hidden }
            val byKey = visible.associateBy({ it.first }, { it.second })
            return orderedAutoHomeChildKeys(storedOrder, visible.map { it.first }).mapNotNull(byKey::get)
        }

        private fun HomeSnapshotItem.toMediaItem(parentId: String): MediaItem {
            // The library collections added to "From your library" have no cover; use their icons.
            val artwork =
                thumbnailUrl?.toUri()
                    ?: when (id) {
                        PlaylistEntity.LIKED_PLAYLIST_ID -> drawableUri(R.drawable.favorite)
                        PlaylistEntity.LIKED_MORE_PLAYLIST_ID -> drawableUri(R.drawable.favorite_add)
                        PlaylistEntity.DOWNLOADED_PLAYLIST_ID -> drawableUri(R.drawable.download)
                        PlaylistEntity.CACHED_PLAYLIST_ID -> drawableUri(R.drawable.cached)
                        PlaylistEntity.LOCAL_FILES_PLAYLIST_ID -> drawableUri(R.drawable.storage)
                        else -> null
                    }
            return when (type) {
                HomeSnapshotItemType.LOCAL_SONG,
                HomeSnapshotItemType.ONLINE_SONG,
                ->
                    MediaItem
                        .Builder()
                        .setMediaId("$parentId/${AutoMediaId.encode(id)}")
                        .setMediaMetadata(
                            MediaMetadata
                                .Builder()
                                .setTitle(title)
                                .setSubtitle(subtitle)
                                .setArtist(subtitle)
                                .setArtworkUri(artwork)
                                .setIsPlayable(true)
                                .setIsBrowsable(false)
                                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                                .setExtras(playableExtras())
                                .build(),
                        ).build()

                // Albums, artists and playlists hold only songs, so selecting one plays it straight
                // away instead of opening a song list first.
                HomeSnapshotItemType.LOCAL_ALBUM ->
                    queueMediaItem(
                        "${MusicService.ALBUM}/${AutoMediaId.encode(id)}",
                        title,
                        subtitle,
                        artwork,
                        MediaMetadata.MEDIA_TYPE_ALBUM,
                        browsable = false,
                    )

                HomeSnapshotItemType.LOCAL_ARTIST ->
                    queueMediaItem(
                        "${MusicService.ARTIST}/${AutoMediaId.encode(id)}",
                        title,
                        subtitle,
                        artwork,
                        MediaMetadata.MEDIA_TYPE_ARTIST,
                        browsable = false,
                    )

                HomeSnapshotItemType.LOCAL_PLAYLIST ->
                    queueMediaItem(
                        "${MusicService.PLAYLIST}/${AutoMediaId.encode(id)}",
                        title,
                        subtitle,
                        artwork,
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )

                HomeSnapshotItemType.ONLINE_PLAYLIST ->
                    queueMediaItem(
                        "${MusicService.ONLINE_PLAYLIST}/${AutoMediaId.encode(id)}",
                        onlinePlaylistTitle(id, title),
                        onlinePlaylistSubtitle(id, subtitle),
                        artwork,
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )

                HomeSnapshotItemType.ONLINE_ALBUM ->
                    queueMediaItem(
                        "${MusicService.ONLINE_ALBUM}/${AutoMediaId.encode(id)}",
                        title,
                        subtitle,
                        artwork,
                        MediaMetadata.MEDIA_TYPE_ALBUM,
                        browsable = false,
                    )

                HomeSnapshotItemType.ONLINE_ARTIST ->
                    queueMediaItem(
                        "${MusicService.ONLINE_ARTIST}/${AutoMediaId.encode(id)}",
                        title,
                        subtitle,
                        artwork,
                        MediaMetadata.MEDIA_TYPE_ARTIST,
                        browsable = false,
                    )
            }
        }

        /**
         * The songs of one Home shelf, resolved for playback.
         *
         * A shelf can mix songs with albums, artists and playlists; only the songs form a queue, and
         * the rest are folders the car opens instead of playing.
         */
        private suspend fun homeShelfSongs(parentId: String): List<MediaItem> {
            val key = homeShelfKey(parentId) ?: return emptyList()
            val section = homeSnapshotSection(key) ?: return emptyList()
            return section.items
                .filter { it.type.isSong }
                .mapNotNull { item -> resolveSnapshotSong(item) }
        }

        /**
         * Turns a recorded song identity back into something playable.
         *
         * The library is tried first so a song that has since been downloaded plays from disk, and
         * the online lookup is only reached for feed songs that were never in the library.
         */
        private suspend fun resolveSnapshotSong(item: HomeSnapshotItem): MediaItem? {
            database.song(item.id).first()?.let { return it.toMediaItem() }
            onlineSearchItemCache[item.id]?.let { return it }
            if (item.type != HomeSnapshotItemType.ONLINE_SONG) return null
            // Nothing in the feed snapshot proves the stream still resolves, so a song that cannot be
            // rebuilt is dropped rather than queued as an item that fails on play.
            val songItem = YouTube.queue(listOf(item.id)).getOrElse { error ->
                if (error is CancellationException) throw error
                null
            }?.firstOrNull() ?: return null
            return songItem.toMediaItem().also { onlineSearchItemCache[item.id] = it }
        }

        /**
         * Serves a Home shelf before the phone feed has ever published one.
         *
         * A car can be connected on a fresh install without the Home tab having been opened, and an
         * empty folder there is indistinguishable from a broken one. This keeps the pre-snapshot
         * behaviour for that case only; once the feed reports, the snapshot takes over.
         */
        private suspend fun homeShelfFallbackChildren(parentId: String): List<MediaItem> {
            val key = homeShelfKey(parentId) ?: return emptyList()
            if (homeSnapshotSection(key) != null) return emptyList()
            return when (key) {
                HomeSectionKeys.QUICK_PICKS ->
                    database.quickPicks().first().take(AUTO_BROWSE_LIMIT).map { it.toMediaItem(parentId) }

                HomeSectionKeys.FORGOTTEN_FAVORITES ->
                    database.forgottenFavorites().first().take(AUTO_BROWSE_LIMIT).map { it.toMediaItem(parentId) }

                HomeSectionKeys.KEEP_LISTENING -> homeKeepListeningSongs().map { it.toMediaItem(parentId) }
                HomeSectionKeys.SPEED_DIAL -> speedDialChildren(parentId)
                HomeSectionKeys.ACCOUNT_PLAYLISTS -> accountPlaylistItems()
                HomeSectionKeys.SIMILAR_RECOMMENDATIONS ->
                    similarRecommendationSongs().map { it.toMediaItem(parentId) }

                HomeSectionKeys.AUTO_SUGGESTED_SONGS -> homeSuggestedSongs().map { it.toMediaItem(parentId) }
                // The mixes exist only in Home's snapshot. Without them the shelf has nothing of its
                // own; listing playlists here instead showed content the phone does not have there.
                HomeSectionKeys.LIBRARY_TOP_MIXES -> emptyList<MediaItem>()
                else -> {
                    val remoteParentId = "${MusicService.HOME_REMOTE_SHELF}/${Uri.encode(key)}"
                    homeRemoteShelfChildren(remoteParentId).map { item ->
                        if (item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC) {
                            item.buildUpon()
                                .setMediaId("$parentId/${item.mediaId.removePrefix("$remoteParentId/")}")
                                .build()
                        } else {
                            item
                        }
                    }
                }
            }.map { item ->
                // These fallback converters append raw IDs. Encode once here so a MediaStore URI
                // is one segment, matching snapshot rows, onGetItem and playback selection.
                if (item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC) {
                    item.buildUpon()
                        .setMediaId("$parentId/${AutoMediaId.encode(item.mediaId.removePrefix("$parentId/"))}")
                        .build()
                } else {
                    item
                }
            }
        }

        /**
         * The song id a queue entry stands for, whether it was built bare or under [parentId].
         *
         * Local songs are identified by a MediaStore URI, so the trailing path segment is not the id
         * and the prefix has to be stripped explicitly rather than by taking the last segment.
         */
        private fun MediaItem.songIdentity(parentId: String): String =
            if (mediaId.startsWith("$parentId/")) {
                AutoMediaId.decode(mediaId.removePrefix("$parentId/"))
            } else {
                mediaId
            }

        /** Playback counterpart of [homeShelfFallbackChildren], for the pre-snapshot case only. */
        private suspend fun homeShelfFallbackSongs(parentId: String): List<MediaItem> =
            homeShelfFallbackChildren(parentId).filter {
                it.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC
            }.mapNotNull { item ->
                resolveSnapshotSong(
                    HomeSnapshotItem(
                        HomeSnapshotItemType.ONLINE_SONG,
                        item.songIdentity(parentId),
                        item.mediaMetadata.title?.toString().orEmpty(),
                        item.mediaMetadata.subtitle?.toString(),
                        item.mediaMetadata.artworkUri?.toString(),
                    ),
                )
            }

        private suspend fun onlineAlbumSongs(mediaId: String): List<SongItem> {
            val browseId = AutoMediaId.songId(mediaId, index = 1) ?: return emptyList()
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            return YouTube
                .album(browseId)
                .getOrThrow()
                .songs
                .filterExplicit(hideExplicit)
                .filterVideo(hideVideo)
                .take(AUTO_BROWSE_LIMIT)
                .onEach { onlineSearchItemCache[it.id] = it.toMediaItem() }
        }

        private suspend fun onlineAlbumChildren(parentId: String): List<MediaItem> =
            onlineAlbumSongs(parentId).map { it.toMediaItem(parentId) }

        private suspend fun onlineArtistSongs(mediaId: String): List<SongItem> {
            val browseId = AutoMediaId.songId(mediaId, index = 1) ?: return emptyList()
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            return YouTube
                .artist(browseId)
                .getOrThrow()
                .sections
                .flatMap { it.items }
                .filterExplicit(hideExplicit)
                .filterVideo(hideVideo)
                .filterIsInstance<SongItem>()
                .distinctBy { it.id }
                .take(AUTO_BROWSE_LIMIT)
                .onEach { onlineSearchItemCache[it.id] = it.toMediaItem() }
        }

        private suspend fun onlineArtistChildren(parentId: String): List<MediaItem> =
            onlineArtistSongs(parentId).map { it.toMediaItem(parentId) }

        /**
         * Looks songs up by id without overflowing SQLite's bind-variable limit.
         *
         * `getSongsByIds` expands to one bind variable per id, and the playback cache accumulates an
         * entry for every song ever streamed, so passing it whole throws "too many SQL variables".
         * In a browse request that surfaces as a failed or empty folder rather than as a crash, which
         * is how the car's Cached songs list came up empty while the phone's did not.
         */
        private suspend fun songsByIds(ids: List<String>): List<Song> =
            ids.chunked(SQL_BATCH_SIZE).flatMap { chunk -> database.getSongsByIds(chunk) }

        /** Songs held in the playback cache only — what the Cached songs screen lists. */
        private suspend fun cachedOnlySongs(): List<Song> {
            val playerCacheIds = runCatching { downloadUtil.playerCache.keys.toSet() }.getOrDefault(emptySet())
            val downloadCacheIds = runCatching { downloadUtil.downloadCache.keys.toSet() }.getOrDefault(emptySet())
            val pureCacheIds =
                (playerCacheIds - downloadCacheIds)
                    .map(String::trim)
                    .filter(String::isNotBlank)
            if (pureCacheIds.isEmpty()) return emptyList()
            return songsByIds(pureCacheIds)
                .filter { song ->
                    val contentLength = song.format?.contentLength ?: return@filter false
                    runCatching { downloadUtil.playerCache.isCached(song.id, 0, contentLength) }
                        .getOrDefault(false)
                }.sortedByDescending { it.song.dateDownload ?: LocalDateTime.MIN }
                .take(AUTO_BROWSE_LIMIT)
        }

        private suspend fun localFileSongs(): List<Song> = database.localSongs().first().take(AUTO_BROWSE_LIMIT)

        private suspend fun topSongs(): List<Song> =
            database
                .mostPlayedSongs(MyTopFilter.ALL_TIME.toTimeMillis(), limit = AUTO_BROWSE_LIMIT)
                .first()

        /**
         * The pinned Speed dial entries, in the order the user pinned them.
         *
         * Songs are playable in place; an album, artist or playlist pin is a folder, because that is
         * what it is everywhere else in the app.
         */
        private suspend fun speedDialChildren(parentId: String): List<MediaItem> {
            val pins = parseSpeedDialPins(context.dataStore.get(SpeedDialSongIdsKey, ""))
            if (pins.isEmpty()) return emptyList()
            val songsById =
                database
                    .getSongsByIds(pins.filter { it.type == SpeedDialPinType.SONG }.map { it.id })
                    .associateBy { it.id }
            return pins.mapNotNull { pin ->
                when (pin.type) {
                    SpeedDialPinType.SONG -> songsById[pin.id]?.toMediaItem(parentId)

                    // Album, artist and playlist pins hold only songs: selecting one plays it.
                    SpeedDialPinType.ALBUM ->
                        database.album(pin.id).first()?.let { album ->
                            queueMediaItem(
                                "${MusicService.ALBUM}/${album.id}",
                                album.title,
                                album.artists.joinToString { it.name },
                                album.thumbnailUrl?.toUri(),
                                MediaMetadata.MEDIA_TYPE_ALBUM,
                                browsable = false,
                            )
                        }

                    SpeedDialPinType.ARTIST ->
                        database.artist(pin.id).first()?.let { artist ->
                            queueMediaItem(
                                "${MusicService.ARTIST}/${artist.id}",
                                artist.title,
                                context.resources.getQuantityString(
                                    R.plurals.n_song,
                                    artist.songCount,
                                    artist.songCount,
                                ),
                                artist.thumbnailUrl?.toUri(),
                                MediaMetadata.MEDIA_TYPE_ARTIST,
                                browsable = false,
                            )
                        }

                    SpeedDialPinType.PLAYLIST ->
                        database.getPlaylistById(pin.id)?.let { playlist ->
                            queueMediaItem(
                                "${MusicService.PLAYLIST}/${playlist.id}",
                                playlist.playlist.name,
                                context.resources.getQuantityString(
                                    R.plurals.n_song,
                                    playlist.songCount,
                                    playlist.songCount,
                                ),
                                playlist.thumbnails.firstOrNull()?.toUri(),
                                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                                browsable = false,
                            )
                        }
                }
            }
        }

        /** The song pins only, which is what a "play Speed dial" request can turn into a queue. */
        private suspend fun speedDialSongs(): List<Song> {
            val pins = parseSpeedDialPins(context.dataStore.get(SpeedDialSongIdsKey, ""))
            val songIds = pins.filter { it.type == SpeedDialPinType.SONG }.map { it.id }
            if (songIds.isEmpty()) return emptyList()
            val songsById = database.getSongsByIds(songIds).associateBy { it.id }
            return songIds.mapNotNull(songsById::get)
        }

        private suspend fun accountPlaylistItems(): List<MediaItem> =
            YouTube
                .library("FEmusic_liked_playlists")
                .completed()
                .getOrNull()
                ?.items
                .orEmpty()
                .filterIsInstance<PlaylistItem>()
                .filterNot { it.id == "SE" }
                .distinctAccountPlaylists()
                .take(AUTO_BROWSE_LIMIT)
                .map { playlist ->
                    queueMediaItem(
                        "${MusicService.ONLINE_PLAYLIST}/${playlist.id}",
                        onlinePlaylistTitle(playlist.id, playlist.title),
                        onlinePlaylistSubtitle(playlist.id, playlist.songCountText ?: playlist.author?.name),
                        playlist.thumbnail?.toUri(),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        // A playlist holds only songs, so selecting it plays it.
                        browsable = false,
                    )
                }

        /**
         * Songs similar to what has been played most, flattened into one list.
         *
         * The phone groups these per seed artist; a car browse row has no room for that nesting, so
         * the groups are merged and only songs are kept — an entry that cannot be played from the
         * car browse tree is a dead end at the wheel.
         */
        private suspend fun similarRecommendationSongs(): List<SongItem> {
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            val fromTimeStamp = System.currentTimeMillis() - HOME_RECENT_WINDOW_MS
            val seeds =
                database
                    .mostPlayedMusicArtists(fromTimeStamp, limit = 10)
                    .first()
                    .filter { it.artist.blockedAt == null && it.artist.isYouTubeArtist }
                    .take(AUTO_SIMILAR_SEED_LIMIT)
            return seeds
                .flatMap { artist ->
                    val page = YouTube.artist(artist.id).getOrNull() ?: return@flatMap emptyList()
                    page.sections.flatMap { it.items }
                }.filterExplicit(hideExplicit)
                .filterVideo(hideVideo)
                .filterIsInstance<SongItem>()
                .distinctBy { it.id }
                .take(AUTO_BROWSE_LIMIT)
                .onEach { onlineSearchItemCache[it.id] = it.toMediaItem() }
        }

        /**
         * Finds one YouTube Music home shelf by its persisted key.
         *
         * The key is the shelf title, so the feed has to be filtered exactly the way the Home screen
         * filters it before positional `#n` suffixes are assigned; a different filter resolves a
         * different shelf.
         */
        private suspend fun homeRemoteShelf(key: String): HomePage.Section? {
            val page = YouTube.home().getOrNull() ?: return null
            val quickPicksLabel = context.getString(R.string.quick_picks)
            val reservedTitles = reservedHomeSectionTitles { res -> context.getString(res) }
            val sections =
                page.sections.filterNot {
                    isDuplicateHomeShelfTitle(it.title, quickPicksLabel, reservedTitles)
                }
            val index =
                HomeSectionKeys
                    .remoteKeys(sections.map { it.title })
                    .indexOf(key)
                    .takeIf { it >= 0 } ?: return null
            return sections.getOrNull(index)
        }

        private fun remoteShelfKey(parentId: String): String? =
            parentId
                .pathSegments()
                .getOrNull(1)
                ?.let(Uri::decode)
                ?.takeIf { HomeSectionKeys.isRemote(it) }

        private suspend fun homeRemoteShelfChildren(parentId: String): List<MediaItem> {
            val key = remoteShelfKey(parentId) ?: return emptyList()
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            val items =
                homeRemoteShelf(key)
                    ?.items
                    .orEmpty()
                    .filterExplicit(hideExplicit)
                    .filterVideo(hideVideo)
            return items.mapNotNull { item ->
                when (item) {
                    is SongItem -> {
                        onlineSearchItemCache[item.id] = item.toMediaItem()
                        item.toMediaItem(parentId)
                    }

                    is PlaylistItem ->
                        queueMediaItem(
                            "${MusicService.ONLINE_PLAYLIST}/${item.id}",
                            onlinePlaylistTitle(item.id, item.title),
                            onlinePlaylistSubtitle(item.id, item.songCountText ?: item.author?.name),
                            item.thumbnail?.toUri(),
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                            browsable = false,
                        )

                    // Albums and artists have no online browse destination in the car tree, so
                    // offering them would only produce rows that open onto nothing.
                    else -> null
                }
            }.take(AUTO_BROWSE_LIMIT)
        }

        private suspend fun homeRemoteShelfSongs(parentId: String): List<SongItem> {
            val key = remoteShelfKey(parentId) ?: return emptyList()
            val hideExplicit = context.dataStore.get(HideExplicitKey, false)
            val hideVideo = context.dataStore.get(HideVideoKey, false)
            return homeRemoteShelf(key)
                ?.items
                .orEmpty()
                .filterExplicit(hideExplicit)
                .filterVideo(hideVideo)
                .filterIsInstance<SongItem>()
                .distinctBy { it.id }
                .take(AUTO_BROWSE_LIMIT)
                .onEach { onlineSearchItemCache[it.id] = it.toMediaItem() }
        }

        private suspend fun onlinePlaylistChildren(parentId: String): List<MediaItem> {
            val path = parentId.pathSegments()
            val playlistId = path.getOrNull(1) ?: return emptyList()
            return when (path.getOrNull(2)) {
                null -> {
                    listOf(
                        queueMediaItem(
                            "$parentId/$PLAYLIST_ACTION_SHUFFLE",
                            context.getString(R.string.shuffle),
                            null,
                            drawableUri(R.drawable.shuffle),
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        ),
                    ) + onlinePlaylistSongs(playlistId).map { it.toMediaItem(parentId) }
                }

                PLAYLIST_ACTION_SHUFFLE -> {
                    onlinePlaylistSongs(playlistId).map { it.toMediaItem(parentId) }
                }

                else -> {
                    emptyList()
                }
            }
        }

        private suspend fun onlinePlaylistItem(mediaId: String): MediaItem? {
            val path = mediaId.pathSegments()
            val playlistId = path.getOrNull(1) ?: return null
            return when (path.getOrNull(2)) {
                null -> {
                    val id = AutoMediaId.decode(playlistId).removePrefix("VL")
                    val snapshotItem = homeSnapshot().autoHomeSections().flatMap { it.items.asSequence() }
                        .firstOrNull { it.type == HomeSnapshotItemType.ONLINE_PLAYLIST && it.id.removePrefix("VL") == id }
                    val playlist = if (snapshotItem == null) YouTube.playlist(id).getOrNull()?.playlist else null
                    queueMediaItem(
                        "${MusicService.ONLINE_PLAYLIST}/$playlistId",
                        onlinePlaylistTitle(id, snapshotItem?.title ?: playlist?.title ?: id),
                        onlinePlaylistSubtitle(id, snapshotItem?.subtitle ?: playlist?.songCountText ?: playlist?.author?.name),
                        (snapshotItem?.thumbnailUrl ?: playlist?.thumbnail)?.toUri(),
                        MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        browsable = false,
                    )
                }

                PLAYLIST_ACTION_SHUFFLE -> {
                    if (path.size == 3) {
                        queueMediaItem(
                            mediaId,
                            context.getString(R.string.shuffle),
                            null,
                            drawableUri(R.drawable.shuffle),
                            MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        )
                    } else {
                        path.getOrNull(3)?.let { songId ->
                            onlinePlaylistSongItem(
                                playlistId = playlistId,
                                songId = songId,
                                parentId = mediaId.substringBeforeLast('/'),
                            )
                        }
                    }
                }

                else -> {
                    val songId = path.getOrNull(2) ?: return null
                    onlinePlaylistSongItem(
                        playlistId = playlistId,
                        songId = songId,
                        parentId = mediaId.substringBeforeLast('/'),
                    )
                }
            }
        }

        private suspend fun onlinePlaylistSongs(playlistId: String): List<SongItem> {
            val id = AutoMediaId.decode(playlistId).removePrefix("VL")
            val snapshotEndpoint = homeSnapshot().autoHomeSections()
                .flatMap { it.items.asSequence() }
                .firstOrNull {
                    it.type == HomeSnapshotItemType.ONLINE_PLAYLIST && it.id.removePrefix("VL") == id && it.playEndpoint != null
                }?.playEndpoint
            val page = YouTube.playlist(id).getOrElse { error ->
                if (error is CancellationException) throw error
                null
            }
            if (page?.songs.isNullOrEmpty() && snapshotEndpoint == null &&
                page?.playlist?.playEndpoint == null && homePlaylistEndpoints[id] == null
            ) {
                // Recover context for persisted snapshots written before endpoints were included.
                val home = YouTube.home().getOrElse { error ->
                    if (error is CancellationException) throw error
                    null
                }
                home?.sections?.flatMap { it.items }?.filterIsInstance<PlaylistItem>()?.forEach { playlist ->
                    playlist.playEndpoint?.let { homePlaylistEndpoints[playlist.id.removePrefix("VL")] = it }
                }
            }
            // Personalized mixes can expose a watch queue without a browsable playlist header.
            val songs = page?.songs?.takeIf { it.isNotEmpty() }
                ?: YouTube.next(
                    snapshotEndpoint ?: page?.playlist?.playEndpoint ?: homePlaylistEndpoints[id]
                        ?: WatchEndpoint(playlistId = id),
                    followAutomixPreview = false,
                ).getOrThrow().items
            return songs
                .filterExplicit(context.dataStore.get(HideExplicitKey, false))
                .filterVideo(context.dataStore.get(HideVideoKey, false))
                .distinctBy { it.id }
                .take(AUTO_BROWSE_LIMIT)
                .onEach { onlineSearchItemCache[it.id] = it.toMediaItem() }
        }

        private suspend fun onlinePlaylistSongItem(
            playlistId: String,
            songId: String,
            parentId: String,
        ): MediaItem? =
            onlineSearchItemCache[songId]
                ?.buildUpon()
                ?.setMediaId("$parentId/$songId")
                ?.build()
                ?: onlinePlaylistSongs(playlistId)
                    .firstOrNull { it.id == songId }
                    ?.toMediaItem(parentId)

        private suspend fun addCurrentSongToPlaylist(
            mediaSession: MediaSession,
            playlistId: String,
        ): Boolean {
            val currentItem =
                withContext(Dispatchers.Main.immediate) {
                    mediaSession.player.currentMediaItem
                } ?: return false
            val songId = currentItem.mediaId.trim().takeIf(String::isNotBlank) ?: return false
            return withContext(Dispatchers.IO) {
                val playlist = database.getPlaylistById(playlistId) ?: return@withContext false
                if (!playlist.playlist.isEditable) return@withContext false
                if (database.checkInPlaylist(playlistId, songId) > 0) return@withContext false
                val browseId = playlist.playlist.browseId
                val setVideoId =
                    if (browseId != null) {
                        if (songId.isLocalMediaId()) return@withContext false
                        YouTube.addToPlaylist(browseId, songId).getOrNull() ?: return@withContext false
                    } else {
                        null
                    }
                database.withTransaction {
                    if (getSongByIdBlocking(songId) == null) {
                        currentItem.metadata?.let { insert(it) } ?: return@withTransaction false
                    }
                    val latestPlaylist = getPlaylistByIdBlocking(playlistId) ?: return@withTransaction false
                    if (checkInPlaylist(playlistId, songId) > 0) return@withTransaction false
                    addSongEntriesToPlaylist(latestPlaylist, listOf(songId to setVideoId))
                    true
                }
            }
        }

        private suspend fun MediaSession.currentMediaItemsWithStartPosition(): MediaSession.MediaItemsWithStartPosition =
            withContext(Dispatchers.Main.immediate) {
                val player = queuePlayer
                MediaSession.MediaItemsWithStartPosition(
                    List(player.mediaItemCount) { index -> player.getMediaItemAt(index) },
                    player.currentMediaItemIndex.coerceAtLeast(0),
                    player.currentPosition,
                )
            }

        @JvmName("mediaItemsToMediaItemsWithStartPosition")
        private fun List<MediaItem>.toMediaItemsWithStartPosition(
            selectedMediaId: String?,
            startPositionMs: Long,
        ) = MediaSession.MediaItemsWithStartPosition(
            this,
            selectedMediaId?.let { mediaId ->
                indexOfFirst { it.mediaId == mediaId }.takeIf { it != -1 }
            } ?: 0,
            startPositionMs,
        )

        private fun SongItem.toMediaItem(path: String): MediaItem =
            toMediaItem()
                .buildUpon()
                .setMediaId("$path/$id")
                .build()

        private fun playlistSortPath(
            playlistId: String,
            option: AutoPlaylistSortOption,
        ) = "${MusicService.PLAYLIST}/$playlistId/$PLAYLIST_ACTION_SORT/${option.sortType.name}/${option.orderValue}"

        private fun playlistSortOption(
            sortType: String?,
            order: String?,
        ): AutoPlaylistSortOption? {
            val parsedSortType =
                sortType?.let {
                    runCatching { PlaylistSongSortType.valueOf(it) }.getOrNull()
                } ?: return null
            val descending =
                when (order) {
                    SORT_ORDER_ASC -> false
                    SORT_ORDER_DESC -> true
                    else -> return null
                }
            return PLAYLIST_SORT_OPTIONS.firstOrNull {
                it.sortType == parsedSortType && it.descending == descending
            }
        }

        private fun playlistSortTitle(option: AutoPlaylistSortOption): String =
            context.getString(
                R.string.android_auto_sort_option_format,
                context.getString(option.titleRes),
                context.getString(
                    if (option.descending) {
                        R.string.sort_order_descending
                    } else {
                        R.string.sort_order_ascending
                    },
                ),
            )

        private val AutoPlaylistSortOption.orderValue: String
            get() = if (descending) SORT_ORDER_DESC else SORT_ORDER_ASC

        private fun PlaylistSongSortType.toSongSortType(): SongSortType =
            when (this) {
                PlaylistSongSortType.CUSTOM,
                PlaylistSongSortType.CREATE_DATE,
                -> SongSortType.CREATE_DATE

                PlaylistSongSortType.NAME -> SongSortType.NAME

                PlaylistSongSortType.ARTIST -> SongSortType.ARTIST

                PlaylistSongSortType.PLAY_TIME -> SongSortType.PLAY_TIME
            }

        private fun songTitleComparator(): Comparator<Song> = compareBy(songTitleCollator()) { it.song.title }

        private fun songArtistComparator(): Comparator<Song> =
            compareBy(songTitleCollator()) { song ->
                song.artists.joinToString("") { artist -> artist.name }
            }

        private fun songTitleCollator(): Collator =
            Collator.getInstance(Locale.getDefault()).apply {
                strength = Collator.PRIMARY
            }

        private fun String.pathSegments(): List<String> = split("/").filter { it.isNotBlank() }

        private fun autoFolderId(id: String) = "$AUTO_FOLDER_PREFIX/$id"

        /**
         * The browse tree as configured, narrowed to the shelves the phone's Home feed currently
         * draws, so the car never offers a row the phone does not have.
         */
        private fun configuredAutoFolders(): List<AutoCustomFolder> =
            deserializeAutoCustomFolders(context.dataStore.get(AutoCustomFoldersKey, ""))
                .withHomeFolder(context.getString(R.string.home), context.getString(R.string.filter_library))
                .withCurrentHomeSections(
                    keys = homeSnapshot().autoHomeSections().map { it.key }.toList(),
                    rootKeys = autoHomeRootKeys(homeSnapshot().map { it.key }),
                    reported = isHomeSnapshotReported(),
                )
                .filter { !it.hidden && it.hasVisibleChildren }

        private suspend fun autoFolderChildren(parentId: String): List<MediaItem> {
            val path = parentId.pathSegments()
            val folder = configuredAutoFolders().firstOrNull { it.id == path.getOrNull(1) } ?: return emptyList()
            val children = if (path.size > 2) {
                (folder.children.firstOrNull { it is AutoFolderChild.SubFolder && it.id == path[2] } as? AutoFolderChild.SubFolder)
                    ?.items.orEmpty()
            } else {
                folder.children
            }
            val visibleChildren = children.filterNot { it.hidden }
            val childItems =
                visibleChildren.mapNotNull { child ->
                    when (child) {
                        is AutoFolderChild.SubFolder -> browsableMediaItem(
                            "$parentId/${child.id}", autoSubFolderTitle(child), null,
                            autoArtworkUri(child.id) ?: drawableUri(R.drawable.snippet_folder),
                            MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                            tile = child.tile,
                        )
                        is AutoFolderChild.Item -> autoItem(child)
                    }
                }
            // A folder that groups sub-folders or playlists (any song-yielding entry) gets a
            // "Play" row first, playing every song it holds, sub-folders included. The built-in
            // Home and Library folders are not collections to play as a whole, so their top level
            // lists its entries without that row.
            val hasPlayableContent =
                visibleChildren.any { child ->
                    when (child) {
                        is AutoFolderChild.Item -> isSongYieldingKey(child.key)
                        is AutoFolderChild.SubFolder -> child.items.any { !it.hidden && isSongYieldingKey(it.key) }
                    }
                }
            val isBuiltInFolderRoot =
                path.size == 2 && (folder.isHome || folder.id == AutoCustomFolder.LIBRARY_FOLDER_ID)
            if (!hasPlayableContent || isBuiltInFolderRoot) return childItems
            val playItem =
                queueMediaItem(
                    "$parentId/$AUTO_FOLDER_ACTION_PLAY",
                    context.getString(R.string.play),
                    null,
                    drawableUri(R.drawable.play),
                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    browsable = false,
                )
            return listOf(playItem) + childItems
        }

        /** The "Play" row that queues everything a browse node holds, sub-items included. */
        private fun playAllMediaItem(parentId: String): MediaItem =
            queueMediaItem(
                "$parentId/$AUTO_ACTION_PLAY_ALL",
                context.getString(R.string.play),
                null,
                drawableUri(R.drawable.play),
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
                browsable = false,
            )

        /** A row that triggers an action (play, shuffle, sort, add) rather than listing content. */
        private fun MediaItem.isAutoActionItem(): Boolean = mediaId.substringAfterLast('/') in AUTO_ACTION_SEGMENTS

        /** A single song row, as opposed to a folder, playlist, album or artist. */
        private fun MediaItem.isSongLeaf(): Boolean =
            mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_MUSIC && mediaMetadata.isBrowsable != true

        /**
         * Puts a "Play" row first in a node that does not hold only songs: one that lists
         * sub-folders, playlists, albums or artists, alone or mixed with songs.
         *
         * A node holding only songs needs no such row, since selecting it in its parent already
         * plays it. The root and the custom folders are left alone: the top-level folders are not
         * collections to play as a whole, and custom folders carry their own Play row.
         */
        private fun withPlayAllItem(
            parentId: String,
            children: List<MediaItem>,
            showPlayAll: Boolean = true,
        ): List<MediaItem> {
            if (!showPlayAll) return children
            if (parentId == MusicService.ROOT || parentId.startsWith("$AUTO_FOLDER_PREFIX/")) return children
            // A sort menu or a shuffled list is reached through an action and is not a collection.
            if (parentId.pathSegments().any { it in AUTO_ACTION_SEGMENTS }) return children
            val entries = children.filterNot { it.isAutoActionItem() }
            if (entries.none { !it.isSongLeaf() }) return children
            return listOf(playAllMediaItem(parentId)) + children
        }

        /**
         * Every song reachable from one browse node, in the order the car lists it: its own songs
         * and, depth-first, the songs of each sub-folder, playlist, album or artist it holds.
         *
         * The walk goes through [browseChildren], the same tree the car shows, so the queue matches
         * what the folder lists. It is bounded in depth, size and time so a large tree (Home with
         * its online playlists) still starts playing promptly; songs are de-duplicated.
         */
        private suspend fun collectPlayAllSongs(
            session: MediaSession,
            parentId: String,
        ): List<MediaItem> {
            val songIds = LinkedHashSet<String>()
            val visited = HashSet<String>()
            val deadline = System.currentTimeMillis() + AUTO_PLAY_ALL_TIME_BUDGET_MS

            suspend fun walk(
                nodeId: String,
                depth: Int,
            ) {
                if (songIds.size >= AUTO_PLAY_ALL_LIMIT || !visited.add(nodeId)) return
                if (depth > 0 && System.currentTimeMillis() > deadline) return
                val children =
                    try {
                        browseChildren(session, nodeId)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (error: Throwable) {
                        // One unreachable sub-item (e.g. an online playlist while offline) must not
                        // stop the rest of the folder from playing.
                        Timber.tag(TAG).w(error, "Play all: could not open %s", nodeId)
                        emptyList()
                    }
                for (child in children) {
                    if (songIds.size >= AUTO_PLAY_ALL_LIMIT) return
                    if (child.isAutoActionItem()) continue
                    if (child.isSongLeaf()) {
                        songIds += child.playAllSongId(nodeId)
                    } else if (depth < AUTO_PLAY_ALL_MAX_DEPTH) {
                        walk(child.mediaId, depth + 1)
                    }
                }
            }

            walk(parentId, 0)
            return resolvePlayAllSongs(songIds.toList())
        }

        /** The bare song id behind a song row, whichever node published it. */
        private fun MediaItem.playAllSongId(nodeId: String): String =
            if (mediaId.startsWith("$nodeId/")) {
                songIdentity(nodeId)
            } else {
                AutoMediaId.decode(mediaId.substringAfterLast('/'))
            }

        /**
         * Turns song ids into playable items, keeping their order. The library and the online
         * cache filled while browsing answer most of them; the rest are looked up online in
         * batches, and a song that cannot be resolved is dropped rather than queued broken.
         */
        private suspend fun resolvePlayAllSongs(ids: List<String>): List<MediaItem> {
            val resolved = HashMap<String, MediaItem>()
            songsByIds(ids).forEach { song -> resolved[song.id] = song.toMediaItem() }
            ids.forEach { id ->
                if (id !in resolved) onlineSearchItemCache[id]?.let { resolved[id] = it }
            }
            ids
                .filter { it !in resolved && !it.isLocalMediaId() }
                .chunked(AUTO_PLAY_ALL_LOOKUP_BATCH)
                .forEach { chunk ->
                    YouTube
                        .queue(chunk)
                        .getOrElse { error ->
                            if (error is CancellationException) throw error
                            null
                        }.orEmpty()
                        .forEach { songItem ->
                            val item = songItem.toMediaItem()
                            onlineSearchItemCache[songItem.id] = item
                            resolved[songItem.id] = item
                        }
                }
            return ids.mapNotNull(resolved::get)
        }

        /** Whether an auto-folder item key resolves to a concrete list of songs that can be shuffled. */
        private fun isSongYieldingKey(key: String): Boolean {
            if (AutoItemKeys.playlistId(key) != null) return true
            if (isHomeShelfKey(key)) {
                val section = homeSnapshotSection(key)
                return section?.items?.any { it.type.isSong || it.type == HomeSnapshotItemType.LOCAL_ALBUM ||
                    it.type == HomeSnapshotItemType.LOCAL_PLAYLIST } == true || section?.children?.isNotEmpty() == true ||
                    (key == HomeSectionKeys.SIMILAR_RECOMMENDATIONS && homeSnapshot().autoSimilarSections().isNotEmpty())
            }
            return when (AutoItemKeys.topLevelEntry(key)) {
                AutoTopLevelEntry.LIKED,
                AutoTopLevelEntry.LIKED_MORE,
                AutoTopLevelEntry.DOWNLOADED,
                AutoTopLevelEntry.CACHED,
                AutoTopLevelEntry.LOCAL,
                AutoTopLevelEntry.TOP,
                AutoTopLevelEntry.RECENT,
                AutoTopLevelEntry.QUICK_PICKS,
                AutoTopLevelEntry.SONG,
                -> true

                else -> false
            }
        }

        /** Collects, de-duplicated, every song under an auto-folder path, sub-folders included. */
        private suspend fun autoFolderSongs(
            folderId: String,
            subId: String?,
        ): List<Song> {
            val folder = configuredAutoFolders().firstOrNull { it.id == folderId } ?: return emptyList()
            val items: List<AutoFolderChild.Item> =
                if (subId != null) {
                    (folder.children.firstOrNull { it is AutoFolderChild.SubFolder && it.id == subId } as? AutoFolderChild.SubFolder)
                        ?.items
                        .orEmpty()
                        .filterNot { it.hidden }
                } else {
                    folder.children.filterNot { it.hidden }.flatMap { child ->
                        when (child) {
                            is AutoFolderChild.Item -> listOf(child)
                            is AutoFolderChild.SubFolder -> child.items.filterNot { it.hidden }
                        }
                    }
                }
            val collected = LinkedHashMap<String, Song>()
            items.forEach { item ->
                songsForAutoKey(item.key).forEach { song -> collected[song.id] = song }
            }
            return collected.values.toList()
        }

        /** Resolves one auto-folder item key to its concrete song list, or empty for browse-only keys. */
        private suspend fun songsForAutoKey(key: String): List<Song> {
            AutoItemKeys.playlistId(key)?.let { return playlistSongs(it) }
            if (isHomeShelfKey(key)) {
                val section = homeSnapshotSection(key)
                val sections = if (key == HomeSectionKeys.SIMILAR_RECOMMENDATIONS) {
                    listOfNotNull(section) + homeSnapshot().autoSimilarSections()
                } else {
                    listOfNotNull(section)
                }
                val hidden = context.dataStore.get(AutoHomeChildHiddenKey, emptySet<String>())
                fun allItems(shelf: HomeSnapshotSection): List<HomeSnapshotItem> =
                    if (shelf.key in hidden && shelf.key != key) {
                        emptyList()
                    } else {
                        shelf.items + shelf.children.flatMap(::allItems)
                    }
                val items = sections.flatMap(::allItems)
                val ids = items.filter { it.type.isSong }.map { it.id }
                val byId = songsByIds(ids).associateBy { it.id }
                return items.flatMap { item ->
                    if ("${item.type}:${item.id}" in hidden) return@flatMap emptyList()
                    when (item.type) {
                        HomeSnapshotItemType.LOCAL_ALBUM -> database.albumWithSongs(item.id).first()?.songs.orEmpty()
                        HomeSnapshotItemType.LOCAL_PLAYLIST -> playlistSongs(item.id)
                        else -> listOfNotNull(byId[item.id])
                    }
                }
            }
            return when (AutoItemKeys.topLevelEntry(key)) {
                AutoTopLevelEntry.LIKED ->
                    database.likedSongs(SongSortType.CREATE_DATE, descending = true).first()

                AutoTopLevelEntry.LIKED_MORE ->
                    database.likedMoreSongs(SongSortType.CREATE_DATE, descending = true).first()

                AutoTopLevelEntry.DOWNLOADED -> downloadedSongs().first()
                AutoTopLevelEntry.CACHED -> cachedOnlySongs()
                AutoTopLevelEntry.LOCAL -> localFileSongs()
                AutoTopLevelEntry.TOP -> topSongs()
                AutoTopLevelEntry.RECENT -> database.recentSongs(AUTO_BROWSE_LIMIT).first()
                AutoTopLevelEntry.QUICK_PICKS -> database.quickPicks().first()
                AutoTopLevelEntry.SONG -> database.songsByCreateDateAsc().first()
                else -> emptyList()
            }
        }

        private suspend fun autoFolderItem(mediaId: String): MediaItem? {
            val path = mediaId.pathSegments()
            val folder = configuredAutoFolders().firstOrNull { it.id == path.getOrNull(1) } ?: return null
            if (path.size == 2) {
                return browsableMediaItem(
                    mediaId,
                    autoFolderTitle(folder),
                    null,
                    autoArtworkUri(folder.id)
                        ?: drawableUri(if (folder.isHome) R.drawable.home_filled else R.drawable.snippet_folder),
                    MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                    tile = folder.tile,
                )
            }
            val child = folder.children.firstOrNull { it.id == path[2] } ?: return null
            return when (child) {
                is AutoFolderChild.SubFolder ->
                    if (path.size > 3) {
                        child.items.firstOrNull { it.id == path[3] }?.let { autoItem(it) }
                    } else {
                        browsableMediaItem(
                            mediaId,
                            autoSubFolderTitle(child),
                            null,
                            autoArtworkUri(child.id) ?: drawableUri(R.drawable.snippet_folder),
                            MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                            tile = child.tile,
                        )
                    }

                is AutoFolderChild.Item -> autoItem(child)
            }
        }

        /**
         * Resolves a legacy `auto_folder/…` media ID that points at an item rather than a folder.
         *
         * Items are published under the media ID of what they reference (see [autoItem]), so the car
         * reaches them through the ordinary browse roots. A car that cached an older tree can still
         * ask for the folder-scoped ID, and answering it with the real target keeps that working
         * instead of returning an empty folder.
         */
        private fun autoFolderItemRedirect(mediaId: String): String? {
            if (!mediaId.startsWith("$AUTO_FOLDER_PREFIX/")) return null
            val path = mediaId.pathSegments()
            if (path.size < 3) return null
            val folder = configuredAutoFolders().firstOrNull { it.id == path[1] } ?: return null
            val child = folder.children.firstOrNull { it.id == path[2] }
            val item =
                when {
                    child is AutoFolderChild.Item -> child
                    child is AutoFolderChild.SubFolder && path.size > 3 ->
                        child.items.firstOrNull { it.id == path[3] }

                    else -> null
                } ?: return null
            return autoItemTargetId(item.key)
        }

        /**
         * The browse media ID that an item key stands for.
         *
         * Every key the layout editor can place has to land here. A key without a target is dropped
         * from the browse tree without trace, which is how a configured entry silently goes missing
         * from the car.
         */
        private fun autoItemTargetId(key: String): String? {
            AutoItemKeys.topLevelEntry(key)?.let { entry ->
                return when (entry) {
                    AutoTopLevelEntry.HOME -> MusicService.HOME
                    AutoTopLevelEntry.QUICK_PICKS -> MusicService.QUICK_PICKS
                    AutoTopLevelEntry.RECENT -> MusicService.RECENT
                    AutoTopLevelEntry.LIKED -> MusicService.LIKED
                    // Same entry the Playlists folder lists, so it plays through the playlist path.
                    AutoTopLevelEntry.LIKED_MORE -> "${MusicService.PLAYLIST}/${PlaylistEntity.LIKED_MORE_PLAYLIST_ID}"
                    AutoTopLevelEntry.DOWNLOADED -> MusicService.DOWNLOADED
                    AutoTopLevelEntry.CACHED -> MusicService.CACHED
                    AutoTopLevelEntry.LOCAL -> MusicService.LOCAL
                    AutoTopLevelEntry.TOP -> MusicService.TOP
                    AutoTopLevelEntry.SONG -> MusicService.SONG
                    AutoTopLevelEntry.ARTIST -> MusicService.ARTIST
                    AutoTopLevelEntry.ALBUM -> MusicService.ALBUM
                    AutoTopLevelEntry.PLAYLIST -> MusicService.PLAYLIST
                }
            }
            AutoItemKeys.playlistId(key)?.let { return "${MusicService.PLAYLIST}/$it" }
            // Every Home shelf resolves to the same root: its contents are replayed from what the
            // phone feed drew, so the car cannot disagree with the phone about what a shelf holds.
            if (isHomeShelfKey(key)) {
                return "${MusicService.HOME_SHELF}/${AutoMediaId.encode(key)}"
            }
            return null
        }



        /**
         * Publishes a folder entry under the media ID of what it references, so selecting it runs
         * through the same browse and playback paths as the destination itself.
         */
        private suspend fun autoItem(child: AutoFolderChild.Item): MediaItem? {
            val key = child.key
            // "Liked more songs" is listed under the same rule as everywhere else in the app.
            if (AutoItemKeys.topLevelEntry(key) == AutoTopLevelEntry.LIKED_MORE &&
                !isLikedMoreSongsOffered(
                    settingEnabled = context.dataStore.get(LikedMoreSongsKey, false),
                    songCount = database.likedMoreSongsCount().first(),
                )
            ) {
                return null
            }
            val target = autoItemTargetId(key) ?: return null
            val playlist = AutoItemKeys.playlistId(key)?.let { database.getPlaylistById(it) }
            if (AutoItemKeys.playlistId(key) != null && playlist == null) return null
            val title =
                playlist?.playlist?.name
                    ?: homeSnapshotSection(key)?.let(::homeShelfTitle)
                    ?: autoItemTitle(key)
            val subtitle =
                playlist?.let {
                    context.resources.getQuantityString(R.plurals.n_song, it.songCount, it.songCount)
                }
            val artwork =
                autoArtworkUri(key)
                    ?: playlist?.thumbnails?.firstOrNull()?.toUri()
                    ?: drawableUri(autoItemIconRes(key))
            val shelf = homeShelfKey(target)?.let(::homeSnapshotSection)
            val songOnlyShelf = shelf != null &&
                shelf.children.isEmpty() &&
                (shelf.key != HomeSectionKeys.SIMILAR_RECOMMENDATIONS || homeSnapshot().autoSimilarSections().isEmpty()) &&
                shelf.items.isNotEmpty() && shelf.items.all { it.type.isSong }
            return if ((target in AUTO_BROWSABLE_ONLY_TARGETS && target != MusicService.SONG) ||
                target.startsWith("${MusicService.HOME_REMOTE_SHELF}/") ||
                target.startsWith("${MusicService.HOME_SHELF}/") && !songOnlyShelf
            ) {
                browsableMediaItem(
                    target,
                    title,
                    subtitle,
                    artwork,
                    MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                    tile = child.tile,
                )
            } else {
                queueMediaItem(
                    target,
                    title,
                    subtitle,
                    artwork,
                    MediaMetadata.MEDIA_TYPE_PLAYLIST,
                    tile = child.tile,
                    // Selecting a playlist (or a song-list shelf) plays it straight away rather than
                    // opening a song list first.
                    browsable = false,
                )
            }
        }

        private fun autoItemTitle(key: String): String {
            homeSectionTitleRes(key)?.let { return context.getString(it) }
            AutoItemKeys.topLevelEntry(key)?.let { return context.getString(autoTopLevelTitleRes(it)) }
            if (HomeSectionKeys.isRemote(key)) return HomeSectionKeys.remoteTitle(key)
            return key
        }

        @DrawableRes
        private fun autoItemIconRes(key: String): Int {
            AutoItemKeys.topLevelEntry(key)?.let { return autoTopLevelIconRes(it) }
            if (AutoItemKeys.playlistId(key) != null) return R.drawable.queue_music
            return homeSectionIconRes(key)
        }

        private fun autoArtworkUri(key: String): Uri? = AutoArtworkRepository.artworkUri(context, key)

        /** Matches the layout editor: Home and Library are named by the app, not by stored text. */
        private fun autoFolderTitle(folder: AutoCustomFolder): String =
            when {
                folder.isHome -> context.getString(R.string.home)
                folder.id == AutoCustomFolder.LIBRARY_FOLDER_ID -> context.getString(R.string.filter_library)
                else -> folder.title.ifBlank { context.getString(R.string.custom) }
            }

        private fun autoSubFolderTitle(subFolder: AutoFolderChild.SubFolder): String =
            subFolder.title.ifBlank { context.getString(R.string.custom) }

        /** "Permanent shuffle": every queue started from the car is shuffled, as in the app. */
        private fun permanentShuffleEnabled(): Boolean = context.dataStore.get(PermanentShuffleKey, false)

        private fun drawableUri(
            @DrawableRes id: Int,
        ) = Uri
            .Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.resources.getResourcePackageName(id))
            .appendPath(context.resources.getResourceTypeName(id))
            .appendPath(context.resources.getResourceEntryName(id))
            .build()

        private fun browsableMediaItem(
            id: String,
            title: String,
            subtitle: String?,
            iconUri: Uri?,
            mediaType: Int = MediaMetadata.MEDIA_TYPE_MUSIC,
            tile: Boolean = false,
        ) = MediaItem
            .Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata
                    .Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtist(subtitle)
                    .setArtworkUri(iconUri)
                    .setIsPlayable(false)
                    .setIsBrowsable(true)
                    .setMediaType(mediaType)
                    .setExtras(browsableExtras().withSingleItemStyle(tile))
                    .build(),
            ).build()

        private fun queueMediaItem(
            id: String,
            title: String,
            subtitle: String?,
            iconUri: Uri?,
            mediaType: Int = MediaMetadata.MEDIA_TYPE_PLAYLIST,
            tile: Boolean = false,
            browsable: Boolean = true,
        ) = MediaItem
            .Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata
                    .Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtist(subtitle)
                    .setArtworkUri(iconUri)
                    .setIsPlayable(true)
                    .setIsBrowsable(browsable)
                    .setMediaType(mediaType)
                    .setExtras(browsableExtras().withSingleItemStyle(tile))
                    .build(),
            ).build()

        private fun Song.toMediaItem(path: String) =
            MediaItem
                .Builder()
                .setMediaId("$path/$id")
                .setMediaMetadata(
                    MediaMetadata
                        .Builder()
                        .setTitle(song.title)
                        .setSubtitle(artists.joinToString { it.name })
                        .setArtist(artists.joinToString { it.name })
                        .setArtworkUri(song.thumbnailUrl?.toUri())
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                        .setExtras(playableExtras())
                        .build(),
                ).build()

        @JvmName("songsToMediaItemsWithStartPosition")
        private fun List<Song>.toMediaItemsWithStartPosition(
            selectedSongId: String?,
            startPositionMs: Long,
        ) = MediaSession.MediaItemsWithStartPosition(
            map { it.toMediaItem() },
            selectedSongId?.let { id ->
                indexOfFirst { it.id == id }.takeIf { it != -1 }
            } ?: 0,
            startPositionMs,
        )

        private fun downloadedSongs(): Flow<List<Song>> {
            val downloads = downloadUtil.downloads.value
            return database
                .allSongs()
                .flowOn(Dispatchers.IO)
                .map { songs ->
                    songs.filter {
                        downloads[it.id]?.state == Download.STATE_COMPLETED
                    }
                }.map { songs ->
                    songs
                        .map { it to downloads[it.id] }
                        .sortedBy { it.second?.updateTimeMs ?: 0L }
                        .map { it.first }
                }
        }

        private data class OfflineSongSearchResult(
            val items: List<MediaItem>,
            val count: Int,
        )

        private suspend fun searchOfflineSongs(
            query: String,
            previewSize: Int,
        ): OfflineSongSearchResult {
            if (query.isBlank() || previewSize <= 0) {
                return OfflineSongSearchResult(
                    items = emptyList(),
                    count = 0,
                )
            }

            val librarySongs = database.searchSongs(query, previewSize = previewSize).first()
            val libraryIds = librarySongs.mapTo(HashSet(librarySongs.size)) { it.id }
            val cachedOnlySongs = searchCachedOnlySongs(query, excludeIds = libraryIds)

            return OfflineSongSearchResult(
                items =
                    interleaveMediaItems(
                        first = librarySongs.map { it.toMediaItem(MusicService.SONG) },
                        second = cachedOnlySongs.take(previewSize).map { it.toMediaItem() },
                    ).take(previewSize),
                count = database.searchSongsCount(query) + cachedOnlySongs.size,
            )
        }

        private suspend fun searchCachedOnlySongs(
            query: String,
            excludeIds: Set<String> = emptySet(),
        ): List<Song> {
            val cachedIds = cachedSongIds()
            if (cachedIds.isEmpty()) return emptyList()

            val normalizedQuery = query.lowercase(Locale.getDefault())
            return songsByIds(cachedIds)
                .asSequence()
                .filter { it.song.inLibrary == null }
                .filterNot { it.id in excludeIds }
                .filter {
                    it.song.title
                        .lowercase(Locale.getDefault())
                        .contains(normalizedQuery)
                }.sortedBy { it.song.title.lowercase(Locale.getDefault()) }
                .toList()
        }

        private fun cachedSongIds(): List<String> {
            val completedDownloadIds =
                downloadUtil.downloads.value
                    .asSequence()
                    .filter { (_, download) -> download.state == Download.STATE_COMPLETED }
                    .map { (id, _) -> id }
            val downloadCacheIds =
                runCatching { downloadUtil.downloadCache.keys.asSequence() }
                    .getOrDefault(emptySequence())
            val playerCacheIds =
                runCatching { downloadUtil.playerCache.keys.asSequence() }
                    .getOrDefault(emptySequence())

            return sequenceOf(completedDownloadIds, downloadCacheIds, playerCacheIds)
                .flatten()
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
                .toList()
        }

        private fun interleaveMediaItems(
            first: List<MediaItem>,
            second: List<MediaItem>,
        ): List<MediaItem> {
            if (first.isEmpty()) return second
            if (second.isEmpty()) return first

            val merged = ArrayList<MediaItem>(first.size + second.size)
            val maxSize = maxOf(first.size, second.size)
            repeat(maxSize) { index ->
                first.getOrNull(index)?.let(merged::add)
                second.getOrNull(index)?.let(merged::add)
            }
            return merged
        }

        /**
         * Turns a spoken request into a playable queue.
         *
         * The assistant hands over the request already split into title / artist / album / playlist
         * plus the focus saying which of them was asked for, so that structure is used before
         * falling back to a plain text search of the whole utterance. Asking for an artist, album or
         * playlist that exists in the library is answered with that entity's own songs rather than
         * with whatever a keyword search happens to return.
         */
        internal suspend fun resolveVoiceMediaItems(
            query: String,
            previewSize: Int = 50,
            extras: Bundle? = null,
        ): List<MediaItem> {
            val q = query.trim()
            if (previewSize <= 0) return emptyList()
            if (VoiceSearchRequest.from(q, extras).isResume) return emptyList()

            return try {
                val voiceQuery = VoiceSearchQuery.from(q, extras)

                // A named artist/album/playlist the library already holds is answered with that
                // entity's own songs. When it holds none, the structured search terms below still
                // narrow the query to "<album> <artist>" rather than the whole spoken sentence.
                resolveVoiceLibraryEntity(voiceQuery, previewSize)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { return it }

                voiceQuery
                    .searchTerms()
                    .firstNotNullOfOrNull { term ->
                        searchVoiceSongs(term, previewSize).takeIf { it.isNotEmpty() }
                    }.orEmpty()
                    .also { items ->
                        if (items.isEmpty()) {
                            Timber.tag(TAG).e("Voice search resolved no playable media")
                        }
                    }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                // ERROR entries reach the persistent archive; omit spoken queries and extras.
                Timber.tag(TAG).e(error, "Voice search media resolution failed")
                throw error
            }
        }

        /**
         * Answers an artist / album / playlist request from the library when one matches by name.
         *
         * Returns `null` when the request was not about an entity at all, and an empty list when it
         * was but the library holds nothing matching; both leave the caller to fall back to search.
         */
        private suspend fun resolveVoiceLibraryEntity(
            voiceQuery: VoiceSearchQuery,
            previewSize: Int,
        ): List<MediaItem>? {
            suspend fun artistSongs(name: String): List<MediaItem> {
                val artistId =
                    database.artistByName(name)?.id
                        ?: database
                            .searchArtists(name, previewSize = 1)
                            .first()
                            .firstOrNull()
                            ?.id
                        ?: return emptyList()
                return database
                    .artistSongsByCreateDateAsc(artistId)
                    .first()
                    .take(previewSize)
                    .map { it.toMediaItem() }
            }

            return when (voiceQuery.focus) {
                VoiceSearchFocus.ARTIST ->
                    voiceQuery.artist?.let { artistSongs(it) } ?: emptyList()

                VoiceSearchFocus.ALBUM -> {
                    val albumName = voiceQuery.album ?: return emptyList()
                    val albumId =
                        database
                            .searchAlbums(albumName, previewSize = 50)
                            .first()
                            .firstOrNull { album ->
                                voiceQuery.artist.isNullOrBlank() ||
                                    album.artists.any { it.name.equals(voiceQuery.artist, ignoreCase = true) }
                            }
                            ?.id
                            ?: return emptyList()
                    database
                        .albumWithSongs(albumId)
                        .first()
                        ?.songs
                        .orEmpty()
                        .take(previewSize)
                        .map { it.toMediaItem() }
                }

                VoiceSearchFocus.PLAYLIST -> {
                    val playlistName = voiceQuery.playlist ?: return emptyList()
                    val playlistId =
                        database
                            .searchPlaylists(playlistName, previewSize = 1)
                            .first()
                            .firstOrNull()
                            ?.id
                            ?: return emptyList()
                    database
                        .playlistSongs(playlistId)
                        .first()
                        .take(previewSize)
                        .map { it.song.toMediaItem() }
                }

                VoiceSearchFocus.SONG,
                VoiceSearchFocus.GENRE,
                VoiceSearchFocus.UNSTRUCTURED,
                -> null
            }
        }

        /** Library-and-cache results first, then online results that are not already listed. */
        private suspend fun searchVoiceSongs(
            term: String,
            previewSize: Int,
        ): List<MediaItem> {
            if (term.isBlank()) return emptyList()
            val offlineSongs = searchOfflineSongs(term, previewSize)
            val existingIds = offlineSongs.items.mapTo(HashSet(offlineSongs.items.size * 2), ::searchSongIdentity)
            val onlineSongs =
                searchOnlineSongs(term, previewSize).filter { onlineItem ->
                    existingIds.add(searchSongIdentity(onlineItem))
                }
            onlineSongs.forEach { onlineSearchItemCache[it.mediaId] = it }
            return interleaveMediaItems(offlineSongs.items, onlineSongs).take(previewSize)
        }

        private fun searchSongIdentity(item: MediaItem): String = item.mediaId.removePrefix("${MusicService.SONG}/")

        private suspend fun searchOnlineSongs(
            query: String,
            previewSize: Int,
        ): List<MediaItem> {
            if (query.isBlank() || previewSize <= 0) return emptyList()
            return YouTube
                .search(query, YouTube.SearchFilter.FILTER_SONG)
                .getOrNull()
                ?.items
                .orEmpty()
                .asSequence()
                .filterIsInstance<SongItem>()
                .distinctBy { it.id }
                .take(previewSize)
                .map { it.toMediaItem() }
                .toList()
        }

        private suspend fun searchOnlineSongsStrict(
            query: String,
            previewSize: Int,
        ): List<MediaItem> {
            if (query.isBlank() || previewSize <= 0) return emptyList()
            return YouTube
                .search(query, YouTube.SearchFilter.FILTER_SONG)
                .getOrThrow()
                .items
                .asSequence()
                .filterIsInstance<SongItem>()
                .distinctBy { it.id }
                .take(previewSize)
                .map { it.toMediaItem() }
                .toList()
        }

        companion object {
            /** Matched by ErrorType.classify, so Android Auto failures reach the error archive. */
            private const val TAG = "MediaLibrarySession"

            /** How long a failed search keeps returning its error before it is retried. */
            private const val SEARCH_FAILURE_RETENTION_MILLIS = 60_000L

            /**
             * How long after the last search activity (search, result page, playing a result) a car
             * browser is treated as still showing its search results, so browse refreshes are held back.
             */
            private const val AUTO_SEARCH_REFRESH_HOLD_MS = 10L * 60L * 1000L

            /** Top-level fetches this soon after search activity do not end the search hold. */
            private const val AUTO_SEARCH_END_GRACE_MS = 3_000L

            private val ANDROID_AUTO_PACKAGES =
                setOf(
                    "com.google.android.projection.gearhead",
                    "com.google.android.autosimulator",
                    "com.google.android.carassistant",
                )

            internal fun isAndroidAutoPackage(packageName: String?): Boolean = packageName in ANDROID_AUTO_PACKAGES
            private const val EXTRA_CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
            private const val EXTRA_CONTENT_STYLE_BROWSABLE_HINT =
                "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
            private const val EXTRA_CONTENT_STYLE_PLAYABLE_HINT =
                "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
            private const val EXTRA_CONTENT_STYLE_SINGLE_ITEM_HINT =
                "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT"

            private const val CONTENT_STYLE_LIST_ITEM = 1
            private const val CONTENT_STYLE_GRID_ITEM = 2
            private const val AUTO_BROWSE_LIMIT = 100

            /** Ids per `IN (…)` lookup, kept under SQLite's 999 bind-variable limit. */
            private const val SQL_BATCH_SIZE = 900
            private const val AUTO_FOLDER_PREFIX = "auto_folder"
            private const val AUTO_HOME_PLAYLIST_LIMIT = 20

            /**
             * Seed artists fanned out for the car's Similar recommendations shelf.
             *
             * Each seed costs one YouTube request on a browse that the car expects to answer
             * promptly, so this stays well below what the phone feed fans out to.
             */
            private const val AUTO_SIMILAR_SEED_LIMIT = 3
            private const val HOME_RECENT_WINDOW_MS = 86400000L * 14L
            private const val PLAYLIST_ACTION_SHUFFLE = "_shuffle"

            /** Media-ID action token for shuffling every song inside an Android Auto custom folder. */
            private const val AUTO_FOLDER_ACTION_SHUFFLE = "_folder_shuffle"

            /** Media-ID action token for playing, in order, every song inside an Android Auto custom folder. */
            private const val AUTO_FOLDER_ACTION_PLAY = "_folder_play"

            /** Both folder action tokens; the shuffle one survives only for trees cached by the car. */
            private val AUTO_FOLDER_ACTIONS = setOf(AUTO_FOLDER_ACTION_PLAY, AUTO_FOLDER_ACTION_SHUFFLE)
            private const val PLAYLIST_ACTION_SORT = "_sort"
            private const val PLAYLIST_ACTION_ADD_CURRENT_SONG = "_add_current_song"

            /** Media-ID action token for playing, in order, everything a browse node holds. */
            private const val AUTO_ACTION_PLAY_ALL = "_play_all"

            /** Every action token; rows ending in one trigger an action instead of listing content. */
            private val AUTO_ACTION_SEGMENTS =
                setOf(
                    PLAYLIST_ACTION_SHUFFLE,
                    PLAYLIST_ACTION_SORT,
                    PLAYLIST_ACTION_ADD_CURRENT_SONG,
                    AUTO_FOLDER_ACTION_PLAY,
                    AUTO_FOLDER_ACTION_SHUFFLE,
                    AUTO_ACTION_PLAY_ALL,
                )

            /** Upper bound on the songs a "Play" row queues. */
            private const val AUTO_PLAY_ALL_LIMIT = 500

            /** How many levels of sub-items a "Play" row descends into. */
            private const val AUTO_PLAY_ALL_MAX_DEPTH = 3

            /** Past this, no further sub-items are opened, so playback starts promptly. */
            private const val AUTO_PLAY_ALL_TIME_BUDGET_MS = 15_000L

            /** Song ids per online lookup when resolving a "Play" queue. */
            private const val AUTO_PLAY_ALL_LOOKUP_BATCH = 50
            private const val SORT_ORDER_ASC = "asc"
            private const val SORT_ORDER_DESC = "desc"
            private val AUTO_QUEUE_SONG_ROOTS =
                setOf(
                    MusicService.HOME_QUICK_PICKS,
                    MusicService.HOME_FORGOTTEN_FAVORITES,
                    MusicService.HOME_KEEP_LISTENING,
                    MusicService.HOME_SUGGESTED_SONGS,
                    MusicService.HOME_SIMILAR_RECOMMENDATIONS,
                    MusicService.HOME_SPEED_DIAL,
                    MusicService.QUICK_PICKS,
                    MusicService.RECENT,
                    MusicService.LIKED,
                    MusicService.DOWNLOADED,
                    MusicService.CACHED,
                    MusicService.LOCAL,
                    MusicService.TOP,
                    MusicService.SONG,
                )

            /**
             * Destinations the car may only browse into. Everything else a folder can hold resolves
             * to a queue of songs, so it is offered as playable as well as browsable.
             */
            private val AUTO_BROWSABLE_ONLY_TARGETS =
                setOf(
                    MusicService.HOME,
                    MusicService.SONG,
                    MusicService.ARTIST,
                    MusicService.ALBUM,
                    MusicService.PLAYLIST,
                    MusicService.HOME_MIXES_AND_RADIOS,
                    MusicService.HOME_ACCOUNT_PLAYLISTS,
                    MusicService.HOME_SPEED_DIAL,
                )
            private val PLAYLIST_SORT_OPTIONS =
                listOf(
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.CUSTOM,
                        descending = false,
                        titleRes = R.string.sort_by_custom,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.CREATE_DATE,
                        descending = true,
                        titleRes = R.string.sort_by_create_date,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.CREATE_DATE,
                        descending = false,
                        titleRes = R.string.sort_by_create_date,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.NAME,
                        descending = false,
                        titleRes = R.string.sort_by_name,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.NAME,
                        descending = true,
                        titleRes = R.string.sort_by_name,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.ARTIST,
                        descending = false,
                        titleRes = R.string.sort_by_artist,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.ARTIST,
                        descending = true,
                        titleRes = R.string.sort_by_artist,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.PLAY_TIME,
                        descending = true,
                        titleRes = R.string.sort_by_play_time,
                    ),
                    AutoPlaylistSortOption(
                        sortType = PlaylistSongSortType.PLAY_TIME,
                        descending = false,
                        titleRes = R.string.sort_by_play_time,
                    ),
                )
        }
    }
