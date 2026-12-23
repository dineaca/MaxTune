/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.scrobbling

import android.content.Context
import androidx.datastore.core.DataStore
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.constants.EnableLastFMScrobblingKey
import moe.rukamori.archivetune.constants.LastFMSessionKey
import moe.rukamori.archivetune.constants.LastFMUsernameKey
import moe.rukamori.archivetune.constants.ListenBrainzEnabledKey
import moe.rukamori.archivetune.constants.ListenBrainzTokenKey
import moe.rukamori.archivetune.lastfm.LastFM
import moe.rukamori.archivetune.ui.screens.settings.ListenBrainzManager
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.isLikelyNetworkFailure
import moe.rukamori.archivetune.utils.isNetworkConnected
import timber.log.Timber
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/*
 * A separate DataStore file is used on purpose: the main settings file is part of backups, and a
 * restored backup must not scrobble plays again that were queued on another device or long ago.
 */
private val Context.pendingScrobblesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pending_scrobbles",
)

private val PendingScrobblesKey = stringPreferencesKey("pending_scrobbles")

/** Oldest plays are dropped beyond this, so a service that stays unreachable cannot grow the queue without bound. */
private const val MAX_PENDING_SCROBBLES = 1_000

/** A play the service answered but did not accept is offered this often before it is dropped. */
private const val MAX_REJECTED_ATTEMPTS = 3

/** Last.fm ignores plays that are older than two weeks. */
private val LAST_FM_MAX_AGE_MS = TimeUnit.DAYS.toMillis(14)

/** Last.fm API errors: operation failed, service offline, temporarily unavailable, rate limit exceeded. */
private val LAST_FM_TRANSIENT_CODES = setOf(8, 11, 16, 29)

/** Last.fm API errors that only signing in again or other API credentials can fix. */
private val LAST_FM_AUTH_CODES = setOf(4, 9, 10, 13, 14, 15, 17, 26)

@Serializable
enum class ScrobbleService {
    LAST_FM,
    LISTENBRAINZ,
}

@Serializable
data class PendingScrobble(
    val id: String,
    val service: ScrobbleService,
    /** Fingerprint of the account that played it; plays are never sent to a different account. */
    val account: String,
    val artist: String,
    val track: String,
    val album: String? = null,
    val durationSeconds: Int = 0,
    val startedAtMs: Long,
    val endedAtMs: Long = startedAtMs,
    val attempts: Int = 0,
)

private enum class ScrobbleSendResult {
    ACCEPTED,

    /** Connection problem or the service is busy; every following play would fail as well. */
    UNAVAILABLE,

    /** The login is no longer valid; the plays wait until the user signs in again. */
    SIGNED_OUT,

    REJECTED,
}

/**
 * Hands plays over to Last.fm (or a compatible service) and ListenBrainz. A play is stored first and
 * removed only once the service accepted it, so one made without a connection is sent later with its
 * original time, even if the app was closed in the meantime.
 */
@Singleton
class PendingScrobbleQueue
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val flushMutex = Mutex()

        private val json = Json { ignoreUnknownKeys = true }
        private val entriesSerializer = ListSerializer(PendingScrobble.serializer())

        suspend fun scrobbleToLastFm(
            artist: String,
            track: String,
            album: String?,
            durationSeconds: Int,
            startedAtSeconds: Long,
        ) {
            val account = lastFmAccount(context.dataStore.data.first()) ?: return
            enqueueAndFlush(
                PendingScrobble(
                    id = UUID.randomUUID().toString(),
                    service = ScrobbleService.LAST_FM,
                    account = account,
                    artist = artist,
                    track = track,
                    album = album,
                    durationSeconds = durationSeconds,
                    startedAtMs = TimeUnit.SECONDS.toMillis(startedAtSeconds),
                ),
            )
        }

        suspend fun scrobbleToListenBrainz(
            artist: String,
            track: String,
            album: String?,
            durationSeconds: Int,
            startedAtMs: Long,
            endedAtMs: Long,
        ) {
            val account = listenBrainzAccount(context.dataStore.data.first()) ?: return
            enqueueAndFlush(
                PendingScrobble(
                    id = UUID.randomUUID().toString(),
                    service = ScrobbleService.LISTENBRAINZ,
                    account = account,
                    artist = artist,
                    track = track,
                    album = album,
                    durationSeconds = durationSeconds,
                    startedAtMs = startedAtMs,
                    endedAtMs = endedAtMs,
                ),
            )
        }

        /** Sends plays left over from an earlier run of the app as soon as a connection is available. */
        suspend fun scheduleIfPending() {
            if (pending().isNotEmpty()) PendingScrobbleWorker.enqueue(context)
        }

        /** Sends every play that can be sent now. Returns false when some have to be tried again later. */
        suspend fun flush(): Boolean =
            flushMutex.withLock {
                dropExpired()
                val entries = pending()
                if (entries.isEmpty()) return@withLock true
                if (!context.isNetworkConnected()) return@withLock false

                val preferences = context.dataStore.data.first()
                val lastFmDone =
                    flushService(
                        entries = entries.filter { it.service == ScrobbleService.LAST_FM },
                        account = lastFmAccount(preferences),
                        send = { entry -> sendToLastFm(entry, preferences) },
                    )
                val listenBrainzToken = preferences[ListenBrainzTokenKey].orEmpty()
                val listenBrainzDone =
                    flushService(
                        entries = entries.filter { it.service == ScrobbleService.LISTENBRAINZ },
                        account = listenBrainzAccount(preferences),
                        send = { entry -> sendToListenBrainz(entry, listenBrainzToken) },
                    )
                lastFmDone && listenBrainzDone
            }

        private suspend fun enqueueAndFlush(entry: PendingScrobble) {
            if (entry.artist.isBlank() || entry.track.isBlank()) return
            edit { entries -> (entries + entry).takeLast(MAX_PENDING_SCROBBLES) }
            var done = false
            try {
                done = flush()
            } finally {
                // Also reached when the player service is destroyed while the request is running.
                if (!done) PendingScrobbleWorker.enqueue(context)
            }
        }

        /** Oldest first. Plays of another account stay queued for the time it is signed in again. */
        private suspend fun flushService(
            entries: List<PendingScrobble>,
            account: String?,
            send: suspend (PendingScrobble) -> ScrobbleSendResult,
        ): Boolean {
            if (account == null) return true
            var done = true
            for (entry in entries) {
                if (entry.account != account) continue
                when (send(entry)) {
                    ScrobbleSendResult.ACCEPTED -> remove(entry.id)
                    ScrobbleSendResult.UNAVAILABLE -> return false
                    ScrobbleSendResult.SIGNED_OUT -> return true
                    ScrobbleSendResult.REJECTED -> if (!recordRejection(entry.id)) done = false
                }
            }
            return done
        }

        private suspend fun sendToLastFm(
            entry: PendingScrobble,
            preferences: Preferences,
        ): ScrobbleSendResult {
            // A worker can start the process on its own, before App has applied the stored login.
            LastFmServiceConfig.fromPreferences(preferences).apply(preferences[LastFMSessionKey])
            val error =
                LastFM
                    .scrobble(
                        artist = entry.artist,
                        track = entry.track,
                        timestamp = TimeUnit.MILLISECONDS.toSeconds(entry.startedAtMs),
                        album = entry.album,
                        duration = entry.durationSeconds.takeIf { it > 0 },
                    ).exceptionOrNull() ?: return ScrobbleSendResult.ACCEPTED
            if (error is CancellationException) throw error
            Timber.tag(TAG).w(error, "Last.fm did not accept %s", entry.track)
            return when {
                error is LastFM.LastFmException && error.code in LAST_FM_TRANSIENT_CODES -> ScrobbleSendResult.UNAVAILABLE
                error is LastFM.LastFmException && error.code in LAST_FM_AUTH_CODES -> ScrobbleSendResult.SIGNED_OUT
                error is LastFM.LastFmException -> resultOfHttpStatus(error.code)
                error.isLikelyNetworkFailure() -> ScrobbleSendResult.UNAVAILABLE
                else -> ScrobbleSendResult.REJECTED
            }
        }

        private suspend fun sendToListenBrainz(
            entry: PendingScrobble,
            token: String,
        ): ScrobbleSendResult =
            try {
                resultOfHttpStatus(
                    ListenBrainzManager.submitFinished(
                        token = token,
                        artistName = entry.artist,
                        trackName = entry.track,
                        releaseName = entry.album.orEmpty(),
                        durationSeconds = entry.durationSeconds,
                        startMs = entry.startedAtMs,
                        endMs = entry.endedAtMs,
                    ),
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "ListenBrainz did not accept %s", entry.track)
                if (error.isLikelyNetworkFailure()) ScrobbleSendResult.UNAVAILABLE else ScrobbleSendResult.REJECTED
            }

        private fun resultOfHttpStatus(code: Int): ScrobbleSendResult =
            when (code) {
                in 200..299 -> ScrobbleSendResult.ACCEPTED
                401, 403 -> ScrobbleSendResult.SIGNED_OUT
                408, 429, in 500..599 -> ScrobbleSendResult.UNAVAILABLE
                else -> ScrobbleSendResult.REJECTED
            }

        private fun lastFmAccount(preferences: Preferences): String? {
            if (preferences[EnableLastFMScrobblingKey] != true) return null
            if (preferences[LastFMSessionKey].isNullOrBlank()) return null
            val config = LastFmServiceConfig.fromPreferences(preferences)
            if (!config.initialized) return null
            val username = preferences[LastFMUsernameKey].orEmpty().trim().lowercase(Locale.ROOT)
            return fingerprint("${config.endpoint}\n$username")
        }

        private fun listenBrainzAccount(preferences: Preferences): String? {
            if (preferences[ListenBrainzEnabledKey] != true) return null
            return preferences[ListenBrainzTokenKey]?.takeIf { it.isNotBlank() }?.let(::fingerprint)
        }

        private fun fingerprint(value: String): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(value.toByteArray())
                .take(FINGERPRINT_BYTES)
                .joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }

        private suspend fun pending(): List<PendingScrobble> = decode(context.pendingScrobblesDataStore.data.first()[PendingScrobblesKey])

        private suspend fun remove(id: String) = edit { entries -> entries.filterNot { it.id == id } }

        /** Returns true when the play was dropped after [MAX_REJECTED_ATTEMPTS]. */
        private suspend fun recordRejection(id: String): Boolean {
            edit { entries ->
                entries.mapNotNull { entry ->
                    if (entry.id != id) {
                        entry
                    } else {
                        entry.copy(attempts = entry.attempts + 1).takeIf { it.attempts < MAX_REJECTED_ATTEMPTS }
                    }
                }
            }
            return pending().none { it.id == id }
        }

        private suspend fun dropExpired() {
            val oldestAllowed = System.currentTimeMillis() - LAST_FM_MAX_AGE_MS
            val isExpired = { entry: PendingScrobble ->
                entry.service == ScrobbleService.LAST_FM && entry.startedAtMs < oldestAllowed
            }
            if (pending().any(isExpired)) edit { entries -> entries.filterNot(isExpired) }
        }

        private suspend fun edit(transform: (List<PendingScrobble>) -> List<PendingScrobble>) {
            context.pendingScrobblesDataStore.edit { preferences ->
                val updated = transform(decode(preferences[PendingScrobblesKey]))
                if (updated.isEmpty()) {
                    preferences.remove(PendingScrobblesKey)
                } else {
                    preferences[PendingScrobblesKey] = json.encodeToString(entriesSerializer, updated)
                }
            }
        }

        private fun decode(value: String?): List<PendingScrobble> {
            if (value.isNullOrBlank()) return emptyList()
            return runCatching { json.decodeFromString(entriesSerializer, value) }
                .onFailure { error -> Timber.tag(TAG).w(error, "Queued plays could not be read") }
                .getOrDefault(emptyList())
        }

        private companion object {
            const val TAG = "PendingScrobbles"
            const val FINGERPRINT_BYTES = 12
        }
    }

/** Sends the queued plays once a connection is available. */
class PendingScrobbleWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val queue =
            EntryPointAccessors
                .fromApplication(applicationContext, PendingScrobbleWorkerEntryPoint::class.java)
                .pendingScrobbleQueue()
        return try {
            if (queue.flush()) Result.success() else Result.retry()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Timber.w(error, "Sending queued plays failed")
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "pending_scrobbles"
        private const val BACKOFF_SECONDS = 60L

        fun enqueue(context: Context) {
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(
                    WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<PendingScrobbleWorker>()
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
interface PendingScrobbleWorkerEntryPoint {
    fun pendingScrobbleQueue(): PendingScrobbleQueue
}
