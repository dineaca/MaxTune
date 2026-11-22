/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DataSyncIdKey
import moe.rukamori.archivetune.constants.InnerTubeCookieKey
import moe.rukamori.archivetune.constants.LastLibrarySyncAccountKey
import moe.rukamori.archivetune.constants.LastLibrarySyncTimeKey
import moe.rukamori.archivetune.constants.LikedMorePlaylistBrowseIdKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.LikedMoreSyncedPlaylistIdKey
import moe.rukamori.archivetune.constants.LikedMoreSyncedSongIdsKey
import moe.rukamori.archivetune.constants.SongSortType
import moe.rukamori.archivetune.constants.SelectedYtmPlaylistsKey
import moe.rukamori.archivetune.constants.YtmSyncKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.PlaylistEntity
import moe.rukamori.archivetune.db.entities.PlaylistSongMap
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.utils.completed
import moe.rukamori.archivetune.innertube.utils.hasYouTubeLoginCookie
import moe.rukamori.archivetune.models.toMediaMetadata
import timber.log.Timber
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

private const val SYNC_DATABASE_BATCH_SIZE = 900
private const val LIKED_SONG_ORDER_STEP_NANOS = 1_000_000L
private const val SONG_LIKE_MUTATION_STRIPE_COUNT = 32
private const val PENDING_SONG_LIKE_RETENTION_MILLIS = 5 * 60 * 1_000L

private data class PendingSongLike(
    val liked: Boolean,
    val expiresAtElapsedRealtime: Long,
)

@Singleton
class SyncUtils
    @Inject
    constructor(
        private val database: MusicDatabase,
        @ApplicationContext private val context: Context,
        private val pendingYouTubeSync: PendingYouTubeSyncStore,
    ) {
        private val syncScope = CoroutineScope(Dispatchers.IO)
        private val syncEnabled = MutableStateFlow(true)
        private val syncGeneration = AtomicLong(0L)

        private val syncMutex = Mutex()
        private val likedSongsSyncMutex = Mutex()
        private val playlistSyncMutex = Mutex()
        private val likedMorePlaylistMutex = Mutex()
        private val dbWriteSemaphore = Semaphore(2)
        private val songLikeMutationMutexes = Array(SONG_LIKE_MUTATION_STRIPE_COUNT) { Mutex() }
        private val pendingSongLikes = ConcurrentHashMap<String, PendingSongLike>()

        // Completed once likes queued while offline are restored into [pendingSongLikes], so a sync
        // that starts early cannot revert them before they reached YouTube.
        private val queuedSongLikesRestored = CompletableDeferred<Unit>()

        init {
            syncScope.launch {
                try {
                    pendingYouTubeSync.queuedSongLikes().forEach { queued ->
                        pendingSongLikes.putIfAbsent(
                            queued.songId,
                            PendingSongLike(liked = queued.liked, expiresAtElapsedRealtime = Long.MAX_VALUE),
                        )
                    }
                    // Picks up whatever an earlier run could not send, e.g. if the app was closed before
                    // a connection came back.
                    if (pendingYouTubeSync.hasPendingChanges()) {
                        pendingYouTubeSync.scheduleSync()
                    }
                } catch (error: Exception) {
                    Timber.w(error, "Could not restore queued YouTube changes")
                } finally {
                    queuedSongLikesRestored.complete(Unit)
                }
            }
            syncScope.launch {
                context.dataStore.data
                    .map { it[YtmSyncKey] ?: true }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        syncEnabled.value = enabled
                        if (!enabled) {
                            syncGeneration.incrementAndGet()
                        }
                    }
            }
        }

        suspend fun performFullSync(authoritative: Boolean = false) =
            withContext(Dispatchers.IO) {
                if (authoritative) {
                    syncGeneration.incrementAndGet()
                    syncMutex.lock()
                } else if (!syncMutex.tryLock()) {
                    Timber.d("Sync already in progress, skipping")
                    return@withContext
                }

                try {
                    if (!isLoggedIn()) {
                        Timber.w("Skipping full sync - user not logged in")
                        return@withContext
                    }
                    if (!isYtmSyncEnabled()) {
                        Timber.w("Skipping full sync - sync disabled")
                        return@withContext
                    }

                    val generation = syncGeneration.get()
                    val online = context.isNetworkConnected()

                    // Likes made while offline go out first, so the liked-songs sync below already sees
                    // them on YouTube instead of only being held back by the pending protection.
                    if (online) {
                        flushQueuedSongLikes()
                    }

                    supervisorScope {
                        syncLikedSongs(authoritative = authoritative)
                        syncLibrarySongs(authoritative = authoritative)

                        listOf(
                            async { syncLikedAlbums(authoritative = authoritative) },
                            async { syncArtistsSubscriptions(authoritative = authoritative) },
                        ).awaitAll()

                        syncSavedPlaylists(authoritative = authoritative)
                        if (!authoritative) {
                            syncAutoSyncPlaylists()
                        }
                        // "Liked more songs" mirrors a regular account playlist, so it is reconciled
                        // on every full sync, picking up changes made on YouTube or other devices.
                        syncLikedMoreSongs()
                    }

                    // Remembered so the first sync of an account is repeated until one ran to the
                    // end, and so [isFullSyncDue] can tell how old the local copy is. A run that was
                    // offline, cancelled, or overtaken by a sign-out or account switch does not count.
                    if (online && isSyncStillEnabled(generation)) {
                        context.dataStore.edit { preferences ->
                            preferences[LastLibrarySyncTimeKey] = System.currentTimeMillis()
                            preferences[LastLibrarySyncAccountKey] = preferences[DataSyncIdKey].orEmpty()
                        }
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Error during full sync")
                } finally {
                    syncMutex.unlock()
                }
            }

        /**
         * Whether the library should be fetched from the YouTube account now: the user is signed in
         * with sync turned on, and no full sync has completed yet. With [maxAgeMillis], a sync is
         * also due when the last one was for another account or is older than that.
         *
         * YouTube Music offers no cheap "has anything changed" request, so changes made on YouTube
         * or on other devices are found by running the sync again, which is why this is age-based.
         */
        suspend fun isFullSyncDue(maxAgeMillis: Long? = null): Boolean {
            val preferences = context.dataStore.data.first()
            if (!hasYouTubeLoginCookie(preferences[InnerTubeCookieKey])) return false
            if (preferences[YtmSyncKey] == false) return false

            val lastSyncTime = preferences[LastLibrarySyncTimeKey] ?: return true
            if (maxAgeMillis == null) return false
            if (preferences[LastLibrarySyncAccountKey].orEmpty() != preferences[DataSyncIdKey].orEmpty()) return true

            val age = System.currentTimeMillis() - lastSyncTime
            return age < 0 || age >= maxAgeMillis
        }

        /**
         * Starts a full sync in the background when [isFullSyncDue]. It runs outside the caller's
         * scope, so leaving the screen that asked for it does not cut the sync short.
         */
        fun requestFullSyncIfDue(maxAgeMillis: Long? = null) {
            syncScope.launch {
                try {
                    if (isFullSyncDue(maxAgeMillis)) {
                        performFullSync()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Error during automatic library sync")
                }
            }
        }

        suspend fun clearRemoteLibraryState() =
            withContext(Dispatchers.IO) {
                syncGeneration.incrementAndGet()
                syncMutex.withLock {
                    database.withTransaction {
                        clearRemoteSongLibraryState()
                        clearRemoteAlbumLibraryState()
                        clearRemoteArtistLibraryState()
                        clearRemotePlaylistLibraryState()
                    }
                    context.dataStore.edit { preferences ->
                        preferences.remove(LastLibrarySyncTimeKey)
                        preferences.remove(LastLibrarySyncAccountKey)
                    }
                }
            }

        suspend fun cleanupDuplicatePlaylists() =
            withContext(Dispatchers.IO) {
                try {
                    val allPlaylists = database.playlistsByNameAsc().first()
                    val browseIdGroups =
                        allPlaylists
                            .filter { it.playlist.browseId != null }
                            .groupBy { it.playlist.browseId }

                    for ((browseId, playlists) in browseIdGroups) {
                        if (playlists.size > 1) {
                            Timber.w("Found ${playlists.size} duplicate playlists for browseId: $browseId")
                            val toKeep =
                                playlists.maxByOrNull { it.songCount }
                                    ?: playlists.first()

                            playlists.filter { it.id != toKeep.id }.forEach { duplicate ->
                                Timber.d("Removing duplicate playlist: ${duplicate.playlist.name} (${duplicate.id})")
                                database.clearPlaylist(duplicate.id)
                                database.delete(duplicate.playlist)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Error cleaning up duplicate playlists")
                }
            }

        private fun preferredPlaylistCopy(
            current: Playlist,
            candidate: Playlist,
        ): Playlist {
            val bySongCount = candidate.songCount.compareTo(current.songCount)
            if (bySongCount != 0) {
                return if (bySongCount > 0) candidate else current
            }

            val byLastUpdated = compareNullableDateTimes(candidate.playlist.lastUpdateTime, current.playlist.lastUpdateTime)
            if (byLastUpdated != 0) {
                return if (byLastUpdated > 0) candidate else current
            }

            val byCreatedAt = compareNullableDateTimes(candidate.playlist.createdAt, current.playlist.createdAt)
            if (byCreatedAt != 0) {
                return if (byCreatedAt > 0) candidate else current
            }

            if (candidate.playlist.isEditable != current.playlist.isEditable) {
                return if (candidate.playlist.isEditable) candidate else current
            }

            return if (candidate.id < current.id) candidate else current
        }

        private fun compareNullableDateTimes(
            first: LocalDateTime?,
            second: LocalDateTime?,
        ): Int {
            if (first == second) return 0
            if (first == null) return -1
            if (second == null) return 1
            return first.compareTo(second)
        }

        private fun canonicalPlaylistCopies(playlists: List<Playlist>): List<Playlist> =
            playlists
                .groupBy { it.playlist.browseId ?: it.id }
                .values
                .map { copies ->
                    copies.reduce(::preferredPlaylistCopy)
                }

        private suspend fun isLoggedIn(): Boolean {
            val cookie =
                context.dataStore.data
                    .map { it[InnerTubeCookieKey] }
                    .first()
            return hasYouTubeLoginCookie(cookie)
        }

        private suspend fun isYtmSyncEnabled(): Boolean {
            val enabled =
                context.dataStore.data
                    .map { it[YtmSyncKey] ?: true }
                    .first()
            syncEnabled.value = enabled
            if (!enabled) {
                syncGeneration.incrementAndGet()
            }
            return enabled
        }

        private fun isSyncStillEnabled(gen: Long): Boolean = syncEnabled.value && syncGeneration.get() == gen

        // ---------------------------------------------------------------------------------------
        // "Liked more songs" YouTube upload/sync
        //
        // "Liked more songs" has no native YouTube equivalent, so it is mirrored to a real playlist
        // on the signed-in account. The playlist id is remembered in LikedMorePlaylistBrowseIdKey.
        // ---------------------------------------------------------------------------------------

        private suspend fun likedMorePlaylistId(): String? =
            context.dataStore.data
                .map { it[LikedMorePlaylistBrowseIdKey] }
                .first()
                ?.takeIf { it.isNotBlank() }

        /**
         * Resolves the account playlist backing "Liked more songs". The remembered id is kept while it
         * still opens; otherwise an existing playlist with the same title on the account is adopted
         * (e.g. after a reinstall, a restore or on a second device), and only when neither exists is a
         * new one created. Returns null when the account could not be reached, so a network failure
         * never leads to a duplicate playlist.
         */
        private suspend fun resolveLikedMorePlaylistId(): String? {
            val title = context.getString(R.string.liked_more_songs)
            val storedId = likedMorePlaylistId()
            fun String.normalizedPlaylistId() = removePrefix("VL")

            // The account list is read on every sync (not only when the remembered id stopped
            // working): it is what reveals duplicates, which earlier versions could create when the
            // remembered playlist failed to load once (an empty playlist, a network hiccup) and a
            // freshly created one had not yet shown up in the account list.
            val accountPage =
                YouTube
                    .library("FEmusic_liked_playlists")
                    .completed()
                    .getOrElse { error ->
                        Timber.w(error, "Liked more sync: could not list account playlists")
                        // Without the list nothing can be created safely; the remembered id is still
                        // fine to use.
                        return storedId
                    }
            val accountPlaylists = accountPage.items.filterIsInstance<PlaylistItem>()
            if (!accountPage.isComplete) {
                // A partial list can miss the existing playlist, and creating one then makes a
                // duplicate. Use what is known; create or merge only from a complete list.
                Timber.w("Liked more sync: account playlist list is incomplete; not creating or merging")
                return storedId
                    ?: accountPlaylists
                        .firstOrNull { it.isEditable && it.title.equals(title, ignoreCase = true) }
                        ?.id
                        ?.also { id -> context.dataStore.edit { it[LikedMorePlaylistBrowseIdKey] = id } }
            }
            val sameTitle =
                accountPlaylists.filter { it.isEditable && it.title.equals(title, ignoreCase = true) }
            val stored =
                storedId?.let { id ->
                    accountPlaylists.firstOrNull { it.id.normalizedPlaylistId() == id.normalizedPlaylistId() }
                }

            val playlistId =
                when {
                    stored != null -> stored.id
                    // Not listed yet (the account list lags behind a recent creation) but it opens.
                    storedId != null && YouTube.playlist(storedId).isSuccess -> storedId
                    sameTitle.isNotEmpty() -> sameTitle.first().id
                    else ->
                        YouTube
                            .createPlaylist(title)
                            .getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: return null
                }
            if (playlistId != storedId) {
                context.dataStore.edit { it[LikedMorePlaylistBrowseIdKey] = playlistId }
            }

            val duplicates =
                sameTitle.filter { it.id.normalizedPlaylistId() != playlistId.normalizedPlaylistId() }
            if (duplicates.isNotEmpty()) mergeLikedMoreDuplicates(playlistId, duplicates)
            return playlistId
        }

        /**
         * Folds automatically created duplicate "Liked more songs" playlists into [targetId]: songs
         * missing from the target are added to it, and a duplicate is deleted only once all of its
         * songs are safely in the target, so nothing the user liked is lost.
         */
        private suspend fun mergeLikedMoreDuplicates(
            targetId: String,
            duplicates: List<PlaylistItem>,
        ) {
            val targetPage =
                YouTube
                    .playlist(targetId)
                    .completed()
                    .getOrElse { error ->
                        Timber.w(error, "Liked more sync: could not load $targetId to merge duplicates")
                        return
                    }
            if (!targetPage.isComplete) {
                Timber.w("Liked more sync: $targetId loaded only partially; merging duplicates later")
                return
            }
            val targetSongIds = targetPage.songs.mapTo(HashSet()) { it.id }
            duplicates.forEach { duplicate ->
                val duplicatePage =
                    YouTube
                        .playlist(duplicate.id)
                        .completed()
                        .getOrElse { error ->
                            Timber.w(error, "Liked more sync: could not load duplicate ${duplicate.id}")
                            return@forEach
                        }
                // Deleting a duplicate whose songs were only partly read would lose the rest.
                if (!duplicatePage.isComplete) {
                    Timber.w("Liked more sync: duplicate ${duplicate.id} loaded only partially; kept")
                    return@forEach
                }
                val duplicateSongs = duplicatePage.songs
                var allMerged = true
                duplicateSongs
                    .map { it.id }
                    .distinct()
                    .filterNot { it in targetSongIds }
                    .forEach { songId ->
                        if (YouTube.addToPlaylist(targetId, songId).isSuccess) {
                            targetSongIds += songId
                        } else {
                            allMerged = false
                        }
                    }
                if (allMerged) {
                    YouTube
                        .deletePlaylist(duplicate.id.removePrefix("VL"))
                        .onSuccess {
                            Timber.i("Liked more sync: removed duplicate playlist ${duplicate.id}")
                            // Drop the local copy too, so the library does not keep listing it until
                            // the next playlist sync.
                            runCatching {
                                database.deletePlaylistById(duplicate.id)
                                database.deletePlaylistById(duplicate.id.removePrefix("VL"))
                            }
                        }.onFailure { error ->
                            Timber.w(error, "Liked more sync: could not delete duplicate ${duplicate.id}")
                        }
                }
            }
        }

        /**
         * Two-way sync between the local "Liked more songs" list and its YouTube playlist.
         *
         * The set of songs present on both sides after the previous sync is remembered, which tells
         * the direction of every difference: a song missing remotely that was in that set was
         * removed on YouTube (so it is dropped locally), while one that was not in it was added in
         * the app (so it is uploaded), and the same the other way round. On the first sync against a
         * playlist, both sides are merged. Songs added from YouTube are also liked, since "liked
         * more" is a stronger form of like. Removal uses the set-video ids read from the playlist
         * itself, because the shared set-video id table can hold ids of other playlists.
         */
        suspend fun syncLikedMoreSongs() =
            withContext(Dispatchers.IO) {
                if (context.dataStore.data.first()[LikedMoreSongsKey] != true) return@withContext
                if (!isLoggedIn() || !isYtmSyncEnabled()) return@withContext
                likedMorePlaylistMutex.withLock {
                    try {
                        syncLikedMoreSongsLocked()
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (error: Exception) {
                        Timber.w(error, "Failed to sync liked-more songs with YouTube")
                    }
                }
            }

        private suspend fun syncLikedMoreSongsLocked() {
            val gen = syncGeneration.get()
            val playlistId = resolveLikedMorePlaylistId() ?: return
            val remotePage =
                YouTube
                    .playlist(playlistId)
                    .completed()
                    .getOrElse { error ->
                        Timber.w(error, "Liked more sync: could not load playlist $playlistId")
                        return
                    }
            // Two-way sync reads a missing song as a removal (or as a local addition to upload), so
            // it must only run against the whole playlist.
            if (!remotePage.isComplete) {
                Timber.w("Liked more sync: playlist $playlistId loaded only partially; skipping this sync")
                return
            }
            val remoteSongs = remotePage.songs.distinctBy { it.id }
            if (!isSyncStillEnabled(gen)) return
            val remoteById = remoteSongs.associateBy { it.id }
            val remoteIds = remoteById.keys

            val localIds =
                database
                    .likedMoreSongs(SongSortType.CREATE_DATE, descending = false)
                    .first()
                    .map { it.song }
                    .filterNot { it.isLocal }
                    .mapTo(linkedSetOf()) { it.id }

            val prefs = context.dataStore.data.first()
            val known: Set<String>? =
                if (prefs[LikedMoreSyncedPlaylistIdKey] == playlistId) prefs[LikedMoreSyncedSongIdsKey].orEmpty() else null
            val firstSync = known == null
            fun isNew(id: String) = firstSync || id !in known.orEmpty()

            val uploads = localIds.filter { it !in remoteIds && isNew(it) }
            val localRemovals = localIds.filter { it !in remoteIds && !isNew(it) }
            val downloads = remoteIds.filter { it !in localIds && isNew(it) }
            val remoteRemovals = remoteIds.filter { it !in localIds && !isNew(it) }

            val uploaded =
                if (uploads.isEmpty()) {
                    emptySet()
                } else {
                    YouTube
                        .addSongsToPlaylist(playlistId, uploads)
                        .onFailure { Timber.w(it, "Liked more sync: upload failed") }
                        .map { uploads.toSet() }
                        .getOrDefault(emptySet())
                }

            val removedRemotely = linkedSetOf<String>()
            val failedRemoteRemovals = linkedSetOf<String>()
            remoteRemovals.forEach { id ->
                val setVideoId = remoteById[id]?.setVideoId?.takeIf { it.isNotBlank() }
                val removed =
                    setVideoId != null && YouTube.removeFromPlaylist(playlistId, id, setVideoId).isSuccess
                if (removed) removedRemotely += id else failedRemoteRemovals += id
            }

            if (!isSyncStillEnabled(gen)) return
            val now = LocalDateTime.now()
            val downloaded = linkedSetOf<String>()
            downloads.forEach { id ->
                val remoteSong = remoteById[id] ?: return@forEach
                database.withTransaction { insert(remoteSong.toMediaMetadata()) }
                val current = database.getSongById(id)?.song ?: return@forEach
                if (!current.liked) {
                    val liked = current.copy(liked = true)
                    likeSong(liked).onFailure { persistSongLike(liked) }
                }
                database.updateSongLikedMore(id, true, now)
                downloaded += id
            }
            localRemovals.forEach { id -> database.updateSongLikedMore(id, false, null) }

            val remoteAfter = remoteIds + uploaded - removedRemotely
            val localAfter = localIds + downloaded - localRemovals.toSet()
            // Failed remote removals stay "known" so the next sync retries them instead of treating
            // the song as newly added on YouTube.
            val synced = remoteAfter.intersect(localAfter) + failedRemoteRemovals
            context.dataStore.edit {
                it[LikedMoreSyncedSongIdsKey] = synced
                it[LikedMoreSyncedPlaylistIdKey] = playlistId
            }
        }

        private fun songLikeMutationMutex(songId: String): Mutex =
            songLikeMutationMutexes[(songId.hashCode() and Int.MAX_VALUE) % SONG_LIKE_MUTATION_STRIPE_COUNT]

        suspend fun likeSong(song: SongEntity): Result<SongEntity> {
            val mutationMutex = songLikeMutationMutex(song.id)
            return mutationMutex.withLock {
                try {
                    val currentSong =
                        database.getSongById(song.id)?.song
                            ?: throw IllegalStateException("Cannot update missing song ${song.id}")
                    if (currentSong.liked == song.liked && currentSong.inLibrary == song.inLibrary) {
                        return@withLock Result.success(currentSong)
                    }
                    val shouldSyncRemote = !song.isLocal && isLoggedIn() && isYtmSyncEnabled()
                    if (!shouldSyncRemote) {
                        return@withLock Result.success(persistSongLike(song))
                    }

                    // Offline: the change is kept and sent to YouTube once a connection is back.
                    if (!context.isNetworkConnected()) {
                        return@withLock Result.success(queueSongLike(song))
                    }

                    val pending =
                        PendingSongLike(
                            liked = song.liked,
                            expiresAtElapsedRealtime = Long.MAX_VALUE,
                        )
                    pendingSongLikes[song.id] = pending

                    // Optimistic: the local state is written before the YouTube round trip, so the
                    // heart (player, notification, Android Auto) reacts immediately instead of after
                    // the network call. It is rolled back if YouTube rejects the change.
                    val updatedSong = persistSongLike(song)
                    try {
                        YouTube.likeVideo(song.id, song.liked).getOrThrow()
                        pendingSongLikes.replace(
                            song.id,
                            pending,
                            pending.copy(
                                expiresAtElapsedRealtime =
                                    SystemClock.elapsedRealtime() + PENDING_SONG_LIKE_RETENTION_MILLIS,
                            ),
                        )
                        // Sent directly, so a state still queued from an offline period is outdated.
                        pendingYouTubeSync.removeQueuedSongLike(song.id)
                        Result.success(updatedSong)
                    } catch (error: CancellationException) {
                        pendingSongLikes.remove(song.id, pending)
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            runCatching { persistSongLike(currentSong) }
                        }
                        throw error
                    } catch (error: Exception) {
                        if (error.isLikelyNetworkFailure() || !context.isNetworkConnected()) {
                            // The connection dropped: keep the local change and send it later instead
                            // of rolling it back.
                            Timber.i(error, "likeSong: no connection, queued like for ${song.id}")
                            return@withLock Result.success(queueSongLike(song))
                        }
                        pendingSongLikes.remove(song.id, pending)
                        Timber.w(error, "likeSong: Failed to sync like for ${song.id}")
                        runCatching { persistSongLike(currentSong) }
                            .onFailure { rollbackError -> Timber.w(rollbackError, "likeSong: rollback failed for ${song.id}") }
                        Result.failure(error)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Timber.w(error, "likeSong: Failed to update like for ${song.id}")
                    Result.failure(error)
                }
            }
        }

        /** Must be called with the song's mutation mutex held. */
        private suspend fun queueSongLike(song: SongEntity): SongEntity {
            pendingSongLikes[song.id] = PendingSongLike(liked = song.liked, expiresAtElapsedRealtime = Long.MAX_VALUE)
            val updatedSong = persistSongLike(song)
            pendingYouTubeSync.queueSongLike(song.id, song.liked)
            return updatedSong
        }

        /**
         * Sends likes that were changed while offline. Each song is handled under its mutation mutex,
         * so a like changed again meanwhile is never overwritten by the older queued state.
         */
        suspend fun flushQueuedSongLikes(): PendingSyncOutcome {
            queuedSongLikesRestored.await()
            val queued = pendingYouTubeSync.queuedSongLikes()
            if (queued.isEmpty()) return PendingSyncOutcome.DONE
            // Kept until an account is signed in and sync is enabled again.
            if (!isLoggedIn() || !isYtmSyncEnabled()) return PendingSyncOutcome.DONE
            val accountId = pendingYouTubeSync.currentAccountId()

            for (entry in queued) {
                val outcome =
                    songLikeMutationMutex(entry.songId).withLock {
                        flushQueuedSongLike(entry.songId, accountId)
                    }
                if (outcome == PendingSyncOutcome.RETRY) return PendingSyncOutcome.RETRY
            }
            return if (pendingYouTubeSync.queuedSongLikes().isEmpty()) PendingSyncOutcome.DONE else PendingSyncOutcome.RETRY
        }

        private suspend fun flushQueuedSongLike(
            songId: String,
            accountId: String?,
        ): PendingSyncOutcome {
            // Re-read under the lock: the song may have been sent directly or changed again.
            val entry = pendingYouTubeSync.queuedSongLike(songId) ?: return PendingSyncOutcome.DONE
            if (entry.accountId != null && accountId != null && entry.accountId != accountId) {
                Timber.d("flushQueuedSongLikes: dropping like for $songId made with another account")
                pendingYouTubeSync.removeQueuedSongLike(songId)
                releaseQueuedSongLike(songId, entry.liked)
                return PendingSyncOutcome.DONE
            }

            val result = YouTube.likeVideo(songId, entry.liked)
            val error = result.exceptionOrNull()
            if (error == null) {
                pendingYouTubeSync.removeQueuedSongLike(songId)
                pendingSongLikes[songId] =
                    PendingSongLike(
                        liked = entry.liked,
                        expiresAtElapsedRealtime = SystemClock.elapsedRealtime() + PENDING_SONG_LIKE_RETENTION_MILLIS,
                    )
                return PendingSyncOutcome.DONE
            }
            if (error is CancellationException) throw error
            if (error.isLikelyNetworkFailure() || !context.isNetworkConnected()) {
                return PendingSyncOutcome.RETRY
            }
            Timber.w(error, "flushQueuedSongLikes: YouTube rejected queued like for $songId")
            if (pendingYouTubeSync.recordSongLikeFailure(songId)) {
                releaseQueuedSongLike(songId, entry.liked)
            }
            return PendingSyncOutcome.DONE
        }

        /** Lifts the sync protection of a queued like that will not be sent any more. */
        private fun releaseQueuedSongLike(
            songId: String,
            liked: Boolean,
        ) {
            pendingSongLikes[songId]
                ?.takeIf { it.liked == liked && it.expiresAtElapsedRealtime == Long.MAX_VALUE }
                ?.let { pendingSongLikes.remove(songId, it) }
        }

        suspend fun likeSongs(songs: Collection<SongEntity>): Set<String> =
            coroutineScope {
                val failedSongIds = linkedSetOf<String>()
                songs.distinctBy { it.id }.chunked(8).forEach { batch ->
                    batch
                        .map { song ->
                            async {
                                song.id to likeSong(song)
                            }
                        }.awaitAll()
                        .filter { (_, result) -> result.isFailure }
                        .forEach { (songId) -> failedSongIds += songId }
                }
                failedSongIds
            }

        private suspend fun persistSongLike(song: SongEntity): SongEntity =
            database.withTransaction {
                val currentSong =
                    getSongById(song.id)?.song
                        ?: throw IllegalStateException("Cannot update missing song ${song.id}")
                val updatedSong =
                    currentSong.copy(
                        liked = song.liked,
                        likedDate =
                            if (song.liked) {
                                song.likedDate ?: currentSong.likedDate ?: LocalDateTime.now()
                            } else {
                                null
                            },
                        inLibrary = song.inLibrary,
                    )
                update(updatedSong)
                updatedSong
            }

        private fun activePendingSongLikes(): Map<String, Boolean> {
            val now = SystemClock.elapsedRealtime()
            pendingSongLikes.entries.forEach { entry ->
                val pending = entry.value
                if (pending.expiresAtElapsedRealtime <= now) {
                    pendingSongLikes.remove(entry.key, pending)
                }
            }
            return pendingSongLikes.mapValues { (_, pending) -> pending.liked }
        }

        private fun pendingSongLike(songId: String): Boolean? {
            val pending = pendingSongLikes[songId] ?: return null
            if (pending.expiresAtElapsedRealtime <= SystemClock.elapsedRealtime()) {
                pendingSongLikes.remove(songId, pending)
                return null
            }
            return pending.liked
        }

        suspend fun syncLikedSongs(authoritative: Boolean = false) {
            if (authoritative) {
                likedSongsSyncMutex.withLock {
                    syncLikedSongsInternal(authoritative = true)
                }
                return
            }

            if (!likedSongsSyncMutex.tryLock()) {
                Timber.d("syncLikedSongs: Sync already in progress, skipping")
                return
            }

            try {
                syncLikedSongsInternal(authoritative = false)
            } finally {
                likedSongsSyncMutex.unlock()
            }
        }

        private suspend fun syncLikedSongsInternal(authoritative: Boolean) =
            coroutineScope {
                if (!isLoggedIn()) {
                    Timber.w("Skipping syncLikedSongs - user not logged in")
                    return@coroutineScope
                }
                if (!isYtmSyncEnabled()) {
                    Timber.w("Skipping syncLikedSongs - sync disabled")
                    return@coroutineScope
                }
                queuedSongLikesRestored.await()
                val gen = syncGeneration.get()
                YouTube
                    .playlist("LM")
                    .completed()
                    .onSuccess { page ->
                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        val rawRemoteSongs = page.songs.orEmpty().distinctBy { song -> song.id }
                        if (rawRemoteSongs.isEmpty() && !authoritative) {
                            Timber.w("syncLikedSongs: Remote playlist is empty")
                            return@onSuccess
                        }
                        val pendingLikes = activePendingSongLikes()
                        val remoteSongs = rawRemoteSongs.filterNot { pendingLikes[it.id] == false }
                        val remoteIds = remoteSongs.map { it.id }.toSet()
                        val existingLikedDates =
                            remoteIds
                                .chunked(SYNC_DATABASE_BATCH_SIZE)
                                .flatMap { songIds -> database.likedSongDates(songIds) }
                                .mapNotNull { song ->
                                    song.likedDate?.let { likedDate -> song.id to likedDate }
                                }.toMap()
                        // Removing likes missing from a partially loaded list would unlike songs
                        // that are still liked on YouTube.
                        if (!page.isComplete) {
                            Timber.w("syncLikedSongs: liked songs loaded only partially; not removing stale likes")
                        }
                        if (authoritative && page.isComplete) {
                            val localLikedSongs = database.likedSongsByNameAsc().first()
                            if (!isSyncStillEnabled(gen)) return@onSuccess
                            val staleLikedSongs =
                                localLikedSongs
                                    .asSequence()
                                    .map { it.song }
                                    .filterNot { it.isLocal }
                                    .filterNot { it.id in remoteIds }
                                    .filterNot { it.id in pendingLikes }
                                    .map { it.copy(liked = false, likedDate = null) }
                                    .toList()
                            if (staleLikedSongs.isNotEmpty()) {
                                database.withTransaction {
                                    staleLikedSongs.forEach { staleSong ->
                                        if (pendingSongLike(staleSong.id) == null) {
                                            update(staleSong)
                                        }
                                    }
                                }
                            }
                        }
                        val likedSongTimestamps =
                            reconcileLikedSongTimestamps(
                                songIds = remoteSongs.map { song -> song.id },
                                existingLikedDates = existingLikedDates,
                                fallbackTimestamp = LocalDateTime.now(),
                            )

                        remoteSongs.forEachIndexed { index, song ->
                            val timestamp = likedSongTimestamps[index]
                            launch {
                                if (!isSyncStillEnabled(gen)) return@launch
                                dbWriteSemaphore.withPermit {
                                    if (!isSyncStillEnabled(gen)) return@withPermit
                                    val dbSong = database.song(song.id).firstOrNull()
                                    val mediaMetadata = song.toMediaMetadata()
                                    database.withTransaction {
                                        if (!isSyncStillEnabled(gen)) return@withTransaction
                                        if (pendingSongLike(song.id) == false) return@withTransaction
                                        if (dbSong == null) {
                                            insert(mediaMetadata) { it.copy(liked = true, likedDate = timestamp) }
                                        } else {
                                            update(dbSong, mediaMetadata)
                                            if (!dbSong.song.liked || dbSong.song.likedDate != timestamp) {
                                                getSongByIdBlocking(song.id)?.song?.let { refreshedSong ->
                                                    update(refreshedSong.copy(liked = true, likedDate = timestamp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }.onFailure { e ->
                        Timber.e(e, "syncLikedSongs: Failed to sync liked songs")
                    }
            }

        suspend fun syncLibrarySongs(authoritative: Boolean = false) =
            coroutineScope {
                if (!isLoggedIn()) {
                    Timber.w("Skipping syncLibrarySongs - user not logged in")
                    return@coroutineScope
                }
                if (!isYtmSyncEnabled()) {
                    Timber.w("Skipping syncLibrarySongs - sync disabled")
                    return@coroutineScope
                }
                queuedSongLikesRestored.await()
                val gen = syncGeneration.get()
                YouTube
                    .library("FEmusic_liked_videos")
                    .completed()
                    .onSuccess { page ->
                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        val rawRemoteSongs = page.items.filterIsInstance<SongItem>().reversed()
                        if (rawRemoteSongs.isEmpty() && !authoritative) {
                            Timber.w("syncLibrarySongs: Remote library is empty")
                            return@onSuccess
                        }
                        val pendingLikes = activePendingSongLikes()
                        val remoteSongs = rawRemoteSongs.filterNot { pendingLikes[it.id] == false }
                        val remoteIds = remoteSongs.map { it.id }.toSet()
                        val localSongs = database.songsByNameAsc().first()

                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        if (!page.isComplete) {
                            Timber.w("syncLibrarySongs: library loaded only partially; not removing stale songs")
                        }
                        val staleLibrarySongs =
                            localSongs
                                .asSequence()
                                .filter { page.isComplete }
                                .filterNot { it.song.isLocal }
                                .filterNot { it.id in remoteIds }
                                .filterNot { it.id in pendingLikes }
                                .map { it.song.copy(inLibrary = null) }
                                .toList()
                        if (staleLibrarySongs.isNotEmpty()) {
                            database.withTransaction {
                                staleLibrarySongs.forEach { staleSong ->
                                    if (pendingSongLike(staleSong.id) == null) {
                                        update(staleSong)
                                    }
                                }
                            }
                        }

                        remoteSongs.forEach { song ->
                            launch {
                                if (!isSyncStillEnabled(gen)) return@launch
                                dbWriteSemaphore.withPermit {
                                    if (!isSyncStillEnabled(gen)) return@withPermit
                                    val dbSong = database.song(song.id).firstOrNull()
                                    val mediaMetadata = song.toMediaMetadata()
                                    database.withTransaction {
                                        if (!isSyncStillEnabled(gen)) return@withTransaction
                                        if (pendingSongLike(song.id) == false) return@withTransaction
                                        if (dbSong == null) {
                                            insert(mediaMetadata) { it.toggleLibrary() }
                                        } else {
                                            update(dbSong, mediaMetadata)
                                            if (dbSong.song.inLibrary == null) {
                                                getSongByIdBlocking(song.id)?.song?.let { refreshedSong ->
                                                    update(refreshedSong.toggleLibrary())
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }.onFailure { e ->
                        Timber.e(e, "syncLibrarySongs: Failed to sync library songs")
                    }
            }

        suspend fun syncLikedAlbums(authoritative: Boolean = false) =
            coroutineScope {
                if (!isLoggedIn()) {
                    Timber.w("Skipping syncLikedAlbums - user not logged in")
                    return@coroutineScope
                }
                if (!isYtmSyncEnabled()) {
                    Timber.w("Skipping syncLikedAlbums - sync disabled")
                    return@coroutineScope
                }
                val gen = syncGeneration.get()
                YouTube
                    .library("FEmusic_liked_albums")
                    .completed()
                    .onSuccess { page ->
                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        val remoteAlbums = page.items.filterIsInstance<AlbumItem>().reversed()
                        if (remoteAlbums.isEmpty() && !authoritative) {
                            Timber.w("syncLikedAlbums: No liked albums found")
                            return@onSuccess
                        }
                        val remoteIds = remoteAlbums.map { it.id }.toSet()
                        val localAlbums = database.albumsLikedByNameAsc().first()

                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        if (!page.isComplete) {
                            Timber.w("syncLikedAlbums: albums loaded only partially; not removing stale albums")
                        }
                        val staleAlbums =
                            localAlbums
                                .asSequence()
                                .filter { page.isComplete }
                                .filterNot { it.album.isLocal }
                                .filterNot { it.id in remoteIds }
                                .map { it.album.localToggleLike() }
                                .toList()
                        if (staleAlbums.isNotEmpty()) {
                            database.withTransaction {
                                staleAlbums.forEach { update(it) }
                            }
                        }

                        remoteAlbums.forEach { album ->
                            launch {
                                if (!isSyncStillEnabled(gen)) return@launch
                                dbWriteSemaphore.withPermit {
                                    if (!isSyncStillEnabled(gen)) return@withPermit
                                    val dbAlbum = database.album(album.id).firstOrNull()
                                    YouTube
                                        .album(album.browseId)
                                        .onSuccess { albumPage ->
                                            if (!isSyncStillEnabled(gen)) return@onSuccess
                                            if (dbAlbum == null) {
                                                try {
                                                    database.insert(albumPage)
                                                    database.album(album.id).firstOrNull()?.let { newDbAlbum ->
                                                        database.update(newDbAlbum.album.localToggleLike())
                                                    }
                                                } catch (e: Exception) {
                                                    Timber.w("syncLikedAlbums: Failed to insert album ${album.id}", e)
                                                }
                                            } else if (dbAlbum.album.bookmarkedAt == null) {
                                                database.update(dbAlbum.album.localToggleLike())
                                            }
                                        }.onFailure { e ->
                                            Timber.w("syncLikedAlbums: Failed to fetch album ${album.id}", e)
                                        }
                                }
                            }
                        }
                    }.onFailure { e ->
                        Timber.e(e, "syncLikedAlbums: Failed to sync liked albums")
                    }
            }

        suspend fun syncArtistsSubscriptions(authoritative: Boolean = false) =
            coroutineScope {
                if (!isLoggedIn()) {
                    Timber.w("Skipping syncArtistsSubscriptions - user not logged in")
                    return@coroutineScope
                }
                if (!isYtmSyncEnabled()) {
                    Timber.w("Skipping syncArtistsSubscriptions - sync disabled")
                    return@coroutineScope
                }
                val gen = syncGeneration.get()
                YouTube
                    .library("FEmusic_library_corpus_artists")
                    .completed()
                    .onSuccess { page ->
                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        val remoteArtists = page.items.filterIsInstance<ArtistItem>().distinctBy { it.id }
                        if (remoteArtists.isEmpty() && !authoritative) {
                            Timber.w("syncArtistsSubscriptions: No artist subscriptions found")
                            return@onSuccess
                        }
                        val now = LocalDateTime.now()
                        val remoteIds = remoteArtists.map { it.id }.toSet()
                        val localArtists = database.artistsBookmarkedByNameAsc().first()

                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        if (!page.isComplete) {
                            Timber.w("syncArtistsSubscriptions: artists loaded only partially; not removing stale artists")
                        }
                        val staleArtists =
                            localArtists
                                .asSequence()
                                .filter { page.isComplete }
                                .filterNot { it.artist.isLocal }
                                .filterNot { it.id in remoteIds }
                                .map { it.artist.copy(bookmarkedAt = null, lastUpdateTime = now) }
                                .toList()
                        if (staleArtists.isNotEmpty()) {
                            database.withTransaction {
                                staleArtists.forEach { update(it) }
                            }
                        }

                        remoteArtists.forEachIndexed { index, artist ->
                            launch {
                                if (!isSyncStillEnabled(gen)) return@launch
                                dbWriteSemaphore.withPermit {
                                    if (!isSyncStillEnabled(gen)) return@withPermit
                                    val dbArtist = database.artist(artist.id).firstOrNull()
                                    val bookmarkedAt = now.minusSeconds(index.toLong())
                                    database.withTransaction {
                                        if (!isSyncStillEnabled(gen)) return@withTransaction
                                        if (dbArtist == null) {
                                            insert(
                                                ArtistEntity(
                                                    id = artist.id,
                                                    name = artist.title,
                                                    thumbnailUrl = artist.thumbnail,
                                                    channelId = artist.channelId,
                                                    bookmarkedAt = bookmarkedAt,
                                                ),
                                            )
                                        } else {
                                            val existing = dbArtist.artist
                                            val syncedThumbnail = artist.thumbnail ?: existing.thumbnailUrl
                                            val syncedChannelId = artist.channelId ?: existing.channelId
                                            val metadataChanged =
                                                existing.name != artist.title ||
                                                    existing.thumbnailUrl != syncedThumbnail ||
                                                    existing.channelId != syncedChannelId
                                            val needsBookmark = existing.bookmarkedAt == null

                                            if (metadataChanged || needsBookmark) {
                                                update(
                                                    existing.copy(
                                                        name = artist.title,
                                                        thumbnailUrl = syncedThumbnail,
                                                        channelId = syncedChannelId,
                                                        lastUpdateTime = now,
                                                        bookmarkedAt = existing.bookmarkedAt ?: bookmarkedAt,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }.onFailure { e ->
                        Timber.e(e, "syncArtistsSubscriptions: Failed to sync artist subscriptions")
                    }
            }

        suspend fun syncSavedPlaylists(authoritative: Boolean = false) =
            playlistSyncMutex.withLock {
                if (!isLoggedIn()) {
                    Timber.w("Skipping syncSavedPlaylists - user not logged in")
                    return@withLock
                }
                if (!isYtmSyncEnabled()) {
                    Timber.w("Skipping syncSavedPlaylists - sync disabled")
                    return@withLock
                }

                cleanupDuplicatePlaylists()

                val gen = syncGeneration.get()

                YouTube
                    .library("FEmusic_liked_playlists")
                    .completed()
                    .onSuccess { page ->
                        if (!isSyncStillEnabled(gen)) return@onSuccess
                        val remotePlaylists =
                            page.items
                                .filterIsInstance<PlaylistItem>()
                                .filterNot { it.id == "LM" || it.id == "SE" }
                                .reversed()

                        if (remotePlaylists.isEmpty() && !authoritative) {
                            Timber.w("syncSavedPlaylists: No playlists found")
                            return@onSuccess
                        }

                        val selectedCsv = context.dataStore.data.first()[SelectedYtmPlaylistsKey] ?: ""
                        val selectedIds =
                            selectedCsv
                                .split(',')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .toSet()

                        val localPlaylists = database.playlistsByNameAsc().first()
                        if (!isSyncStillEnabled(gen)) return@onSuccess

                        val now = LocalDateTime.now()
                        val remoteLikedIds = remotePlaylists.map { it.id }.toSet()

                        if (!page.isComplete) {
                            Timber.w("syncSavedPlaylists: playlists loaded only partially; not removing stale playlists")
                        }
                        val stalePlaylists =
                            localPlaylists
                                .asSequence()
                                .filter { page.isComplete }
                                .map { it.playlist }
                                .filter { it.browseId != null }
                                .filter { it.browseId !in remoteLikedIds }
                                .map { it.copy(bookmarkedAt = null, lastUpdateTime = now) }
                                .toList()
                        if (stalePlaylists.isNotEmpty()) {
                            database.withTransaction {
                                stalePlaylists.forEach { update(it) }
                            }
                        }

                        val localPlaylistIdByBrowseId = HashMap<String, String>(remotePlaylists.size)
                        for (playlist in remotePlaylists) {
                            if (!isSyncStillEnabled(gen)) return@onSuccess
                            try {
                                val existingPlaylist = database.playlistByBrowseId(playlist.id).firstOrNull()
                                if (existingPlaylist == null) {
                                    val playlistEntity =
                                        PlaylistEntity(
                                            name = playlist.title,
                                            browseId = playlist.id,
                                            thumbnailUrl = playlist.thumbnail,
                                            isEditable = playlist.isEditable,
                                            bookmarkedAt = now,
                                            remoteSongCount =
                                                playlist.songCountText?.let {
                                                    Regex(
                                                        """\d+""",
                                                    ).find(it)?.value?.toIntOrNull()
                                                },
                                            playEndpointParams = playlist.playEndpoint?.params,
                                            shuffleEndpointParams = playlist.shuffleEndpoint?.params,
                                            radioEndpointParams = playlist.radioEndpoint?.params,
                                        )
                                    database.insert(playlistEntity)
                                    localPlaylistIdByBrowseId[playlist.id] = playlistEntity.id
                                    Timber.d("syncSavedPlaylists: Created new playlist ${playlist.title} (${playlist.id})")
                                } else {
                                    val baseEntity = existingPlaylist.playlist
                                    val likedEntity =
                                        if (baseEntity.bookmarkedAt == null) {
                                            baseEntity.copy(bookmarkedAt = now, lastUpdateTime = now)
                                        } else {
                                            baseEntity
                                        }
                                    database.update(likedEntity, playlist)
                                    localPlaylistIdByBrowseId[playlist.id] = likedEntity.id
                                    Timber.d("syncSavedPlaylists: Updated existing playlist ${playlist.title} (${playlist.id})")
                                }
                            } catch (e: Exception) {
                                Timber.e(e, "syncSavedPlaylists: Failed to upsert playlist ${playlist.title}")
                            }
                        }

                        val playlistsToSync =
                            if (selectedIds.isNotEmpty()) remotePlaylists.filter { it.id in selectedIds } else remotePlaylists
                        if (selectedIds.isNotEmpty() && playlistsToSync.isEmpty()) {
                            Timber.w(
                                "syncSavedPlaylists: Selected playlists not found in remote library; skipping song sync (selected=${selectedIds.size}, remote=${remotePlaylists.size})",
                            )
                        }

                        for (playlist in playlistsToSync) {
                            if (!isSyncStillEnabled(gen)) return@onSuccess
                            try {
                                val playlistId =
                                    localPlaylistIdByBrowseId[playlist.id]
                                        ?: database
                                            .playlistByBrowseId(playlist.id)
                                            .firstOrNull()
                                            ?.playlist
                                            ?.id
                                        ?: continue
                                syncPlaylist(
                                    browseId = playlist.id,
                                    playlistId = playlistId,
                                    authoritative = authoritative,
                                )
                            } catch (e: Exception) {
                                Timber.e(e, "Failed to sync playlist ${playlist.title}")
                            }
                        }
                    }.onFailure { e ->
                        Timber.e(e, "syncSavedPlaylists: Failed to fetch playlists from YouTube")
                    }
            }

        suspend fun syncAutoSyncPlaylists() =
            coroutineScope {
                if (!isLoggedIn()) {
                    Timber.w("Skipping syncAutoSyncPlaylists - user not logged in")
                    return@coroutineScope
                }
                if (!isYtmSyncEnabled()) {
                    Timber.w("Skipping syncAutoSyncPlaylists - sync disabled")
                    return@coroutineScope
                }

                cleanupDuplicatePlaylists()

                val gen = syncGeneration.get()
                val autoSyncPlaylists =
                    try {
                        canonicalPlaylistCopies(
                            database
                                .playlistsByNameAsc()
                                .first()
                                .filter { it.playlist.isAutoSync && it.playlist.browseId != null },
                        )
                    } catch (e: Exception) {
                        Timber.e(e, "syncAutoSyncPlaylists: Failed to fetch auto-sync playlists")
                        return@coroutineScope
                    }

                Timber.d("syncAutoSyncPlaylists: Found ${autoSyncPlaylists.size} playlists to sync")

                autoSyncPlaylists.forEach { playlist ->
                    launch {
                        if (!isSyncStillEnabled(gen)) return@launch
                        try {
                            dbWriteSemaphore.withPermit {
                                if (!isSyncStillEnabled(gen)) return@withPermit
                                val browseId =
                                    playlist.playlist.browseId ?: run {
                                        Timber.w("syncAutoSyncPlaylists: browseId is null for playlist ${playlist.playlist.name}")
                                        return@withPermit
                                    }
                                syncPlaylist(browseId, playlist.playlist.id)
                            }
                        } catch (e: Exception) {
                            Timber.e(e, "Failed to sync playlist ${playlist.playlist.name}")
                        }
                    }
                }
            }

        suspend fun syncPlaylistNow(
            browseId: String,
            playlistId: String,
            propagateFailures: Boolean = false,
            onProgress: (completedSongs: Int, totalSongs: Int) -> Unit = { _, _ -> },
        ) = playlistSyncMutex.withLock {
            syncPlaylist(
                browseId = browseId,
                playlistId = playlistId,
                propagateFailures = propagateFailures,
                onProgress = onProgress,
            )
        }

        private suspend fun syncPlaylist(
            browseId: String,
            playlistId: String,
            authoritative: Boolean = false,
            propagateFailures: Boolean = false,
            onProgress: (completedSongs: Int, totalSongs: Int) -> Unit = { _, _ -> },
        ) = coroutineScope {
            if (!isYtmSyncEnabled()) {
                Timber.w("syncPlaylist: Skipping - sync disabled")
                return@coroutineScope
            }
            val gen = syncGeneration.get()
            if (!isSyncStillEnabled(gen)) return@coroutineScope
            Timber.d("syncPlaylist: Starting sync for browseId=$browseId, playlistId=$playlistId")

            val page =
                YouTube.playlist(browseId).completed().getOrElse { e ->
                    Timber.e(e, "syncPlaylist: Failed to fetch playlist from YouTube")
                    if (propagateFailures) {
                        throw e
                    }
                    return@coroutineScope
                }
            if (!isSyncStillEnabled(gen)) return@coroutineScope
            val songs =
                page.songs
                    .orEmpty()
                    .filter { song -> song.setVideoId?.isNotBlank() == true }
                    .map(SongItem::toMediaMetadata)
            Timber.d("syncPlaylist: Fetched ${songs.size} songs from remote")

            if (songs.isEmpty()) {
                if (authoritative && page.isComplete) {
                    database.withTransaction {
                        if (!isSyncStillEnabled(gen)) return@withTransaction
                        database.clearPlaylist(playlistId)
                    }
                }
                Timber.w("syncPlaylist: Remote playlist is empty, skipping sync")
                return@coroutineScope
            }

            val remoteIds = songs.mapNotNull { it.id }
            if (remoteIds.isEmpty()) {
                Timber.w("syncPlaylist: No valid song IDs found, skipping sync")
                return@coroutineScope
            }

            val localIds =
                try {
                    database
                        .playlistSongs(playlistId)
                        .first()
                        .sortedBy { it.map.position }
                        .map { it.song.id }
                } catch (e: Exception) {
                    Timber.w("syncPlaylist: Failed to fetch local songs", e)
                    emptyList()
                }

            // The local copy is rewritten from the remote list below, so a partially loaded list
            // would truncate it. Keep the local order then (only refresh song metadata), unless the
            // local copy is still empty and the partial list is all there is.
            val keepLocalOrder = !page.isComplete && localIds.isNotEmpty()
            if (!page.isComplete) {
                Timber.w(
                    "syncPlaylist: $browseId loaded only partially (${remoteIds.size} songs); %s",
                    if (keepLocalOrder) "keeping the local song list" else "saving the songs loaded so far",
                )
            }
            if (remoteIds == localIds || keepLocalOrder) {
                database.withTransaction {
                    songs.forEach { song ->
                        val existingSong = getSongByIdBlocking(song.id)
                        if (existingSong == null) {
                            insert(song)
                        } else {
                            update(existingSong, song)
                        }
                    }
                }
                Timber.d("syncPlaylist: Local song list kept; song metadata refreshed")
                onProgress(remoteIds.size, remoteIds.size)
                return@coroutineScope
            }

            Timber.d("syncPlaylist: Updating local playlist (remote: ${remoteIds.size}, local: ${localIds.size})")

            try {
                onProgress(0, remoteIds.size)
                database.withTransaction {
                    if (!isSyncStillEnabled(gen)) return@withTransaction
                    database.clearPlaylist(playlistId)
                    var completedSongs = 0
                    songs.forEachIndexed { idx, song ->
                        if (!isSyncStillEnabled(gen)) return@withTransaction
                        val songId = song.id ?: return@forEachIndexed
                        val existingSong = getSongByIdBlocking(songId)
                        if (existingSong == null) {
                            database.insert(song)
                        } else {
                            database.update(existingSong, song)
                        }
                        database.insert(
                            PlaylistSongMap(
                                songId = songId,
                                playlistId = playlistId,
                                position = idx,
                                setVideoId = song.setVideoId,
                            ),
                        )
                        completedSongs += 1
                        onProgress(completedSongs, remoteIds.size)
                    }
                }
                Timber.d("syncPlaylist: Successfully synced playlist")
            } catch (e: Exception) {
                Timber.e(e, "syncPlaylist: Error during database transaction")
                if (propagateFailures) {
                    throw e
                }
            }
        }
    }

internal fun reconcileLikedSongTimestamps(
    songIds: List<String>,
    existingLikedDates: Map<String, LocalDateTime>,
    fallbackTimestamp: LocalDateTime,
): List<LocalDateTime> {
    if (songIds.isEmpty()) return emptyList()

    val timestamps = songIds.map { songId -> existingLikedDates[songId] }.toMutableList()
    var index = 0
    while (index < timestamps.size) {
        if (timestamps[index] != null) {
            index += 1
            continue
        }

        val runStart = index
        while (index < timestamps.size && timestamps[index] == null) {
            index += 1
        }
        val runEnd = index
        val previousTimestamp = timestamps.getOrNull(runStart - 1)
        val nextTimestamp = timestamps.getOrNull(runEnd)

        for (runIndex in runStart until runEnd) {
            timestamps[runIndex] =
                if (previousTimestamp != null) {
                    previousTimestamp.minusNanos(
                        (runIndex - runStart + 1).toLong() * LIKED_SONG_ORDER_STEP_NANOS,
                    )
                } else if (nextTimestamp != null) {
                    nextTimestamp.plusNanos(
                        (runEnd - runIndex).toLong() * LIKED_SONG_ORDER_STEP_NANOS,
                    )
                } else {
                    fallbackTimestamp.minusNanos(runIndex.toLong() * LIKED_SONG_ORDER_STEP_NANOS)
                }
        }
    }

    return timestamps.map { timestamp ->
        checkNotNull(timestamp)
    }
}
