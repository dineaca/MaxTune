/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import moe.rukamori.archivetune.R
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Short, user-facing category of why a song could not be played. */
enum class PlaybackErrorReason(
    @param:StringRes val labelRes: Int,
) {
    PRIVATE(R.string.playback_error_reason_private),
    REMOVED(R.string.playback_error_reason_removed),
    REGION_BLOCKED(R.string.playback_error_reason_region),
    AGE_RESTRICTED(R.string.playback_error_reason_age),
    NO_FORMAT(R.string.playback_error_reason_no_format),
    UNAVAILABLE(R.string.playback_error_reason_unavailable),
    ;

    /**
     * True when YouTube refused the video itself (private, deleted, or unavailable to every
     * client), as opposed to a refusal that depends on the listener's login, location, or a
     * transient lack of formats.
     */
    val isPermanent: Boolean
        get() = this == PRIVATE || this == REMOVED || this == UNAVAILABLE
}

/** The last stream failure of a song that was skipped as unplayable (unavailable or no format). */
@Immutable
data class PlaybackErrorRecord(
    val reason: PlaybackErrorReason,
    val message: String?,
    val occurredAtMs: Long,
) {
    /**
     * Whether playback may skip this song without asking YouTube again. Only permanent refusals
     * qualify, and only for a while: a private video can be made public again, and the generic
     * "unavailable" answer is less certain, so it is trusted for a shorter time.
     */
    fun skipsStreamRecheck(nowMs: Long = System.currentTimeMillis()): Boolean {
        val trustedForMs =
            when (reason) {
                PlaybackErrorReason.PRIVATE, PlaybackErrorReason.REMOVED -> PERMANENT_REFUSAL_TRUST_MS
                PlaybackErrorReason.UNAVAILABLE -> GENERIC_REFUSAL_TRUST_MS
                else -> return false
            }
        val ageMs = nowMs - occurredAtMs
        return ageMs in 0L until trustedForMs
    }

    private companion object {
        const val PERMANENT_REFUSAL_TRUST_MS = 7L * 24 * 60 * 60 * 1000
        const val GENERIC_REFUSAL_TRUST_MS = 24L * 60 * 60 * 1000
    }
}

/**
 * Remembers, per media id, the last time its stream could not be resolved because no client could
 * play it, so the song's details and song lists can show it. The entry is dropped as soon as the
 * song's stream resolves again. Persisted in its own preferences file and capped at [MAX_ENTRIES]
 * songs.
 */
@Singleton
class PlaybackErrorStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val preferences by lazy { context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE) }
        private val lock = Any()
        private val records = MutableStateFlow<Map<String, PlaybackErrorRecord>?>(null)

        // Collected by every visible song row, so the first read of the preferences file is moved
        // off the main thread.
        fun observe(mediaId: String): Flow<PlaybackErrorRecord?> =
            flow {
                synchronized(lock) { loadLocked() }
                emitAll(
                    records
                        .map { it?.get(mediaId) }
                        .distinctUntilChanged(),
                )
            }.flowOn(Dispatchers.IO)

        /** Every recorded failure keyed by media id, e.g. to find a playlist's unplayable songs. */
        fun observeAll(): Flow<Map<String, PlaybackErrorRecord>> =
            flow {
                synchronized(lock) { loadLocked() }
                emitAll(records.map { it.orEmpty() }.distinctUntilChanged())
            }.flowOn(Dispatchers.IO)

        /** The recorded failure of [mediaId], or null. Reads the preferences file on first use. */
        fun get(mediaId: String): PlaybackErrorRecord? = synchronized(lock) { loadLocked()[mediaId] }

        /**
         * Records why [mediaId] could not be played. [message] is the resolver's message, including
         * its "(clients tried: …)" suffix, which is used to classify the failure and then dropped.
         */
        fun record(
            mediaId: String,
            message: String?,
            noFormat: Boolean = false,
            occurredAtMs: Long = System.currentTimeMillis(),
        ) {
            if (mediaId.isBlank()) return
            val record =
                PlaybackErrorRecord(
                    reason = classifyPlaybackError(message, noFormat),
                    message = message.toDisplayMessage(),
                    occurredAtMs = occurredAtMs,
                )
            synchronized(lock) {
                val updated = loadLocked().toMutableMap()
                updated[mediaId] = record
                val editor = preferences.edit().putString(mediaId, record.encode())
                val overflow = updated.size - MAX_ENTRIES
                if (overflow > 0) {
                    updated.entries
                        .sortedBy { it.value.occurredAtMs }
                        .take(overflow)
                        .map { it.key }
                        .forEach { evicted ->
                            updated.remove(evicted)
                            editor.remove(evicted)
                        }
                }
                editor.apply()
                records.value = updated
            }
        }

        fun clear(mediaId: String) {
            synchronized(lock) {
                val current = loadLocked()
                if (mediaId !in current) return
                preferences.edit().remove(mediaId).apply()
                records.value = current - mediaId
            }
        }

        private fun loadLocked(): Map<String, PlaybackErrorRecord> {
            records.value?.let { return it }
            val loaded =
                preferences.all.mapNotNull { (mediaId, value) ->
                    (value as? String)?.decodeRecord()?.let { mediaId to it }
                }.toMap()
            records.value = loaded
            return loaded
        }

        private fun PlaybackErrorRecord.encode(): String =
            "$occurredAtMs$SEPARATOR${reason.name}$SEPARATOR${message.orEmpty()}"

        private fun String.decodeRecord(): PlaybackErrorRecord? {
            val fields = split(SEPARATOR, limit = 3)
            val occurredAtMs = fields[0].toLongOrNull() ?: return null
            val reason = fields.getOrNull(1)?.let { name -> PlaybackErrorReason.entries.firstOrNull { it.name == name } }
            // Records written before the reason was stored hold only the time and the message.
            val message =
                (if (reason != null) fields.getOrNull(2) else fields.drop(1).joinToString(SEPARATOR.toString()))
                    ?.takeIf(String::isNotBlank)
            return PlaybackErrorRecord(
                reason = reason ?: classifyPlaybackError(message, noFormat = false),
                message = message,
                occurredAtMs = occurredAtMs,
            )
        }

        // The resolver appends the outcome of every client it tried; only the reason YouTube gave
        // is kept for display.
        private fun String?.toDisplayMessage(): String? =
            this
                ?.substringBefore(CLIENTS_TRIED_MARKER)
                ?.replace('\n', ' ')
                ?.replace('\r', ' ')
                ?.replace(SEPARATOR, ' ')
                ?.trim()
                ?.takeIf(String::isNotEmpty)

        private companion object {
            const val PREFERENCES_NAME = "playback_errors"
            const val SEPARATOR = '\t'
            const val MAX_ENTRIES = 1_000
        }
    }

private const val CLIENTS_TRIED_MARKER = " (clients tried:"

/** Player identities the resolver requests anonymously after the signed-in client refused a video. */
private val ANONYMOUS_FALLBACK_CLIENTS = setOf("ANDROID_VR", "VISIONOS", "TV", "WEB_EMBEDDED")

/**
 * Maps a resolver failure to a short category. YouTube's own reason is matched first. A signed-in
 * listener often gets only "This video is unavailable" for a private video, so when the signed-in
 * client reported UNAVAILABLE and every anonymous fallback client answered LOGIN_REQUIRED (YouTube's
 * answer to a logged-out request for a private video), the video is treated as private.
 */
internal fun classifyPlaybackError(
    message: String?,
    noFormat: Boolean,
): PlaybackErrorReason {
    val reason = message.orEmpty().substringBefore(CLIENTS_TRIED_MARKER).lowercase(Locale.ROOT)
    return when {
        "private" in reason -> {
            PlaybackErrorReason.PRIVATE
        }

        listOf("removed", "terminated", "no longer available", "deleted").any { it in reason } -> {
            PlaybackErrorReason.REMOVED
        }

        "country" in reason || "region" in reason -> {
            PlaybackErrorReason.REGION_BLOCKED
        }

        listOf("confirm your age", "age-restricted", "age restricted", "inappropriate").any { it in reason } -> {
            PlaybackErrorReason.AGE_RESTRICTED
        }

        noFormat -> {
            PlaybackErrorReason.NO_FORMAT
        }

        message != null && isPrivateByClientOutcomes(message) -> {
            PlaybackErrorReason.PRIVATE
        }

        else -> {
            PlaybackErrorReason.UNAVAILABLE
        }
    }
}

// Parses "(clients tried: WEB_CREATOR UNAVAILABLE, YTMUSIC UNAVAILABLE, ANDROID_VR LOGIN_REQUIRED, …)".
private fun isPrivateByClientOutcomes(message: String): Boolean {
    val outcomes =
        message
            .substringAfter(CLIENTS_TRIED_MARKER, missingDelimiterValue = "")
            .substringBeforeLast(')')
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map { entry -> entry.substringBefore(' ') to entry.substringAfter(' ', missingDelimiterValue = "") }
    val primary = outcomes.firstOrNull() ?: return false
    if (primary.second != "UNAVAILABLE") return false
    val anonymous = outcomes.drop(1).filter { (client, _) -> client in ANONYMOUS_FALLBACK_CLIENTS }
    return anonymous.isNotEmpty() && anonymous.all { (_, outcome) -> outcome == "LOGIN_REQUIRED" }
}
