/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import moe.rukamori.archivetune.constants.DataSyncIdKey
import moe.rukamori.archivetune.constants.InnerTubeCookieKey
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.utils.hasYouTubeLoginCookie
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiException
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiFailureKind
import timber.log.Timber
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/*
 * Offline queue for changes that have to reach the YouTube account: plays for the watch history
 * and liked/unliked songs. While no connection is available they are kept here and sent by
 * [PendingYouTubeSyncWorker] as soon as WorkManager sees a network again, even if the app was
 * closed in the meantime.
 *
 * A separate DataStore file is used on purpose: the main settings file is part of backups, and a
 * restored backup must not replay plays or likes queued on another device or long ago.
 */
private val Context.pendingYouTubeSyncDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pending_youtube_sync",
)

private val PendingPlaybackHistoryKey = stringPreferencesKey("pending_playback_history")
private val PendingSongLikesKey = stringPreferencesKey("pending_song_likes")

/** Oldest plays are dropped beyond this, so a device that stays offline for weeks cannot grow it without bound. */
private const val MAX_PENDING_PLAYBACK_HISTORY = 1_000

/** Failures that are not connection problems (unavailable video, rejected request) are retried this often. */
private const val MAX_PENDING_SYNC_ATTEMPTS = 3

private const val FIELD_SEPARATOR = '\t'
private const val ENTRY_SEPARATOR = '\n'
private const val NO_ACCOUNT = "-"

enum class PendingSyncOutcome {
    /** Nothing left that can be sent right now. */
    DONE,

    /** The connection failed; the remaining entries are kept and the work is retried later. */
    RETRY,
}

data class PendingPlaybackHistory(
    /** Distinguishes two plays of the same song, which are two separate history entries. */
    val id: String,
    val mediaId: String,
    val playedAtMillis: Long,
    /** DataSync ID of the account that played it; plays are never sent to a different account. */
    val accountId: String?,
    val attempts: Int = 0,
)

data class QueuedSongLike(
    val songId: String,
    val liked: Boolean,
    /** DataSync ID of the account the change was made with. */
    val accountId: String?,
    val attempts: Int = 0,
)

@Singleton
class PendingYouTubeSyncStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val store: DataStore<Preferences>
            get() = context.pendingYouTubeSyncDataStore

        suspend fun isLoggedIn(): Boolean = hasYouTubeLoginCookie(context.dataStore.data.first()[InnerTubeCookieKey])

        suspend fun currentAccountId(): String? =
            context.dataStore.data
                .first()[DataSyncIdKey]
                ?.sanitizedField()
                ?.takeIf { it.isNotBlank() }

        // -----------------------------------------------------------------------------------------
        // Playback history
        // -----------------------------------------------------------------------------------------

        suspend fun enqueuePlaybackHistory(mediaId: String) {
            val entry =
                PendingPlaybackHistory(
                    id = UUID.randomUUID().toString(),
                    mediaId = mediaId.sanitizedField(),
                    playedAtMillis = System.currentTimeMillis(),
                    accountId = currentAccountId(),
                )
            if (entry.mediaId.isBlank()) return
            editPlaybackHistory { entries -> (entries + entry).takeLast(MAX_PENDING_PLAYBACK_HISTORY) }
            scheduleSync()
        }

        suspend fun pendingPlaybackHistory(): List<PendingPlaybackHistory> = decodePlaybackHistory(store.data.first()[PendingPlaybackHistoryKey])

        suspend fun removePlaybackHistory(id: String) {
            editPlaybackHistory { entries -> entries.filterNot { it.id == id } }
        }

        /** Counts a failed attempt; the play is dropped once it failed [MAX_PENDING_SYNC_ATTEMPTS] times. */
        suspend fun recordPlaybackHistoryFailure(id: String) {
            editPlaybackHistory { entries ->
                entries.mapNotNull { entry ->
                    if (entry.id != id) {
                        entry
                    } else {
                        entry.copy(attempts = entry.attempts + 1).takeIf { it.attempts < MAX_PENDING_SYNC_ATTEMPTS }
                    }
                }
            }
        }

        private suspend fun editPlaybackHistory(transform: (List<PendingPlaybackHistory>) -> List<PendingPlaybackHistory>) {
            store.edit { preferences ->
                val updated = transform(decodePlaybackHistory(preferences[PendingPlaybackHistoryKey]))
                preferences.putOrRemove(PendingPlaybackHistoryKey, encodePlaybackHistory(updated))
            }
        }

        // -----------------------------------------------------------------------------------------
        // Song likes
        // -----------------------------------------------------------------------------------------

        /** Queues the latest like state of a song; an older queued state of the same song is replaced. */
        suspend fun queueSongLike(
            songId: String,
            liked: Boolean,
        ) {
            val entry =
                QueuedSongLike(
                    songId = songId.sanitizedField(),
                    liked = liked,
                    accountId = currentAccountId(),
                )
            if (entry.songId.isBlank()) return
            editSongLikes { entries -> entries.filterNot { it.songId == entry.songId } + entry }
            scheduleSync()
        }

        suspend fun queuedSongLikes(): List<QueuedSongLike> = decodeSongLikes(store.data.first()[PendingSongLikesKey])

        suspend fun queuedSongLike(songId: String): QueuedSongLike? = queuedSongLikes().firstOrNull { it.songId == songId }

        suspend fun removeQueuedSongLike(songId: String) {
            editSongLikes { entries -> entries.filterNot { it.songId == songId } }
        }

        /**
         * Counts a failed attempt. Returns true when the change was dropped after
         * [MAX_PENDING_SYNC_ATTEMPTS] failures.
         */
        suspend fun recordSongLikeFailure(songId: String): Boolean {
            var dropped = false
            editSongLikes { entries ->
                entries.mapNotNull { entry ->
                    if (entry.songId != songId) {
                        entry
                    } else {
                        entry.copy(attempts = entry.attempts + 1).takeIf { it.attempts < MAX_PENDING_SYNC_ATTEMPTS }
                            ?: run {
                                dropped = true
                                null
                            }
                    }
                }
            }
            return dropped
        }

        private suspend fun editSongLikes(transform: (List<QueuedSongLike>) -> List<QueuedSongLike>) {
            store.edit { preferences ->
                val updated = transform(decodeSongLikes(preferences[PendingSongLikesKey]))
                preferences.putOrRemove(PendingSongLikesKey, encodeSongLikes(updated))
            }
        }

        // -----------------------------------------------------------------------------------------

        suspend fun hasPendingChanges(): Boolean {
            val preferences = store.data.first()
            return !preferences[PendingPlaybackHistoryKey].isNullOrEmpty() || !preferences[PendingSongLikesKey].isNullOrEmpty()
        }

        fun scheduleSync() {
            PendingYouTubeSyncWorker.enqueue(context)
        }
    }

/**
 * Sends the queued plays and likes once a connection is available. Likes go first: they are what a
 * following liked-songs sync compares against.
 */
class PendingYouTubeSyncWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val dependencies =
            EntryPointAccessors.fromApplication(
                applicationContext,
                PendingYouTubeSyncWorkerEntryPoint::class.java,
            )
        val store = dependencies.pendingYouTubeSyncStore()
        if (!store.hasPendingChanges()) return Result.success()
        if (!applicationContext.isNetworkConnected()) return Result.retry()

        return try {
            applicationContext.ensureYouTubeAuthStateLoaded()
            val likes = dependencies.syncUtils().flushQueuedSongLikes()
            val history = flushPendingPlaybackHistory(applicationContext, store)
            if (likes == PendingSyncOutcome.RETRY || history == PendingSyncOutcome.RETRY) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Sending queued YouTube changes failed")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "PendingYouTubeSync"
        private const val WORK_NAME = "pending_youtube_sync"
        private const val BACKOFF_SECONDS = 30L

        fun enqueue(context: Context) {
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(
                    WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<PendingYouTubeSyncWorker>()
                        .setConstraints(
                            Constraints
                                .Builder()
                                .setRequiredNetworkType(NetworkType.CONNECTED)
                                .build(),
                        ).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                        .build(),
                )
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PendingYouTubeSyncWorkerEntryPoint {
    fun pendingYouTubeSyncStore(): PendingYouTubeSyncStore

    fun syncUtils(): SyncUtils
}

private enum class PlaybackRegistration { REGISTERED, CONNECTION_FAILED, FAILED }

private suspend fun flushPendingPlaybackHistory(
    context: Context,
    store: PendingYouTubeSyncStore,
): PendingSyncOutcome {
    val pending = store.pendingPlaybackHistory()
    if (pending.isEmpty()) return PendingSyncOutcome.DONE
    // Kept until an account is signed in again; the account check below decides where they may go.
    if (!store.isLoggedIn()) return PendingSyncOutcome.DONE
    val accountId = store.currentAccountId()

    // Oldest first, so the plays appear in the account history in the order they happened.
    for (entry in pending) {
        if (entry.accountId != null && accountId != null && entry.accountId != accountId) {
            Timber.tag("PendingYouTubeSync").d("Dropping queued play of %s made with another account", entry.mediaId)
            store.removePlaybackHistory(entry.id)
            continue
        }
        when (registerQueuedPlayback(context, entry.mediaId)) {
            PlaybackRegistration.REGISTERED -> store.removePlaybackHistory(entry.id)
            PlaybackRegistration.CONNECTION_FAILED -> return PendingSyncOutcome.RETRY
            PlaybackRegistration.FAILED -> store.recordPlaybackHistoryFailure(entry.id)
        }
    }
    return if (store.pendingPlaybackHistory().isEmpty()) PendingSyncOutcome.DONE else PendingSyncOutcome.RETRY
}

private suspend fun registerQueuedPlayback(
    context: Context,
    mediaId: String,
): PlaybackRegistration {
    // The tracking URL of the original play was never fetched (or has expired), so a fresh one is
    // requested, the same way MusicService refreshes it.
    val playerResponse =
        context.retryWithoutPlaybackLoginContext {
            YTPlayerUtils.playerResponseForMetadata(mediaId)
        }
    val trackingUrl =
        playerResponse
            .getOrElse { error ->
                if (error is CancellationException) throw error
                Timber.tag("PendingYouTubeSync").w(error, "Could not refresh playback tracking for queued play of %s", mediaId)
                return context.classifyFailure(error)
            }.playbackTracking
            ?.videostatsPlaybackUrl
            ?.baseUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return PlaybackRegistration.FAILED

    return YouTube
        .registerPlayback(
            playlistId = null,
            playbackTracking = trackingUrl,
        ).fold(
            onSuccess = {
                YouTube.notifyHistorySynced()
                PlaybackRegistration.REGISTERED
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                Timber.tag("PendingYouTubeSync").w(error, "Could not register queued play of %s", mediaId)
                context.classifyFailure(error)
            },
        )
}

private fun Context.classifyFailure(error: Throwable): PlaybackRegistration =
    // A 5xx/429 from YouTube is temporary as well: keep the queued play for the next attempt.
    if (error.isLikelyNetworkFailure() || with(YTPlayerUtils) { error.isTransientServerError() } || !isNetworkConnected()) {
        PlaybackRegistration.CONNECTION_FAILED
    } else {
        PlaybackRegistration.FAILED
    }

/**
 * A worker can start the process on its own, before App has copied the stored login into
 * [YouTube.authState]; without it the requests would go out signed out.
 */
internal suspend fun Context.ensureYouTubeAuthStateLoaded() {
    if (!YouTube.currentPlaybackAuthState().cookie.isNullOrBlank()) return
    val stored = dataStore.data.first().toPlaybackAuthState()
    if (!stored.cookie.isNullOrBlank()) {
        YouTube.authState = stored
    }
}

/** True when a request failed because the connection did, not because YouTube rejected it. */
internal fun Throwable.isLikelyNetworkFailure(): Boolean {
    var current: Throwable? = this
    while (current != null) {
        if (current is IOException) return true
        if (current is YoutubeiException && current.kind == YoutubeiFailureKind.NETWORK) return true
        current = current.cause
    }
    return false
}

internal fun Context.isNetworkConnected(): Boolean =
    try {
        val connectivityManager = getSystemService(ConnectivityManager::class.java)
        if (connectivityManager == null) {
            true
        } else {
            val capabilities = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
            capabilities != null &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    } catch (_: Exception) {
        // Unknown: try the request and let its outcome decide.
        true
    }

private fun String.sanitizedField(): String = filterNot { it == FIELD_SEPARATOR || it == ENTRY_SEPARATOR }.trim()

private fun MutablePreferences.putOrRemove(
    key: Preferences.Key<String>,
    value: String,
) {
    if (value.isEmpty()) remove(key) else this[key] = value
}

private fun encodePlaybackHistory(entries: List<PendingPlaybackHistory>): String =
    entries.joinToString(ENTRY_SEPARATOR.toString()) { entry ->
        listOf(
            entry.id,
            entry.mediaId,
            entry.playedAtMillis.toString(),
            entry.accountId ?: NO_ACCOUNT,
            entry.attempts.toString(),
        ).joinToString(FIELD_SEPARATOR.toString())
    }

private fun decodePlaybackHistory(raw: String?): List<PendingPlaybackHistory> =
    raw
        .orEmpty()
        .split(ENTRY_SEPARATOR)
        .mapNotNull { line ->
            val fields = line.split(FIELD_SEPARATOR)
            if (fields.size < 5) return@mapNotNull null
            PendingPlaybackHistory(
                id = fields[0],
                mediaId = fields[1].takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                playedAtMillis = fields[2].toLongOrNull() ?: return@mapNotNull null,
                accountId = fields[3].takeUnless { it == NO_ACCOUNT || it.isBlank() },
                attempts = fields[4].toIntOrNull() ?: 0,
            )
        }

private fun encodeSongLikes(entries: List<QueuedSongLike>): String =
    entries.joinToString(ENTRY_SEPARATOR.toString()) { entry ->
        listOf(
            entry.songId,
            if (entry.liked) "1" else "0",
            entry.accountId ?: NO_ACCOUNT,
            entry.attempts.toString(),
        ).joinToString(FIELD_SEPARATOR.toString())
    }

private fun decodeSongLikes(raw: String?): List<QueuedSongLike> =
    raw
        .orEmpty()
        .split(ENTRY_SEPARATOR)
        .mapNotNull { line ->
            val fields = line.split(FIELD_SEPARATOR)
            if (fields.size < 4) return@mapNotNull null
            QueuedSongLike(
                songId = fields[0].takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                liked = fields[1] == "1",
                accountId = fields[2].takeUnless { it == NO_ACCOUNT || it.isBlank() },
                attempts = fields[3].toIntOrNull() ?: 0,
            )
        }.distinctBy { it.songId }
