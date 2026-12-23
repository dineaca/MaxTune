/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.utils.isLocalMediaId
import timber.log.Timber

/** A playlist the user downloaded as a whole. */
@Serializable
data class DownloadedPlaylist(
    /** Set for playlists on YouTube Music. */
    val browseId: String? = null,
    /** Set for playlists in the library. */
    val playlistId: String? = null,
    /**
     * The songs that were offered for download already. A song the user deleted stays in here, so it
     * is not downloaded again while it is still part of the playlist.
     */
    val knownSongIds: List<String> = emptyList(),
    val trackedAtMs: Long = 0L,
) {
    val key: String
        get() = DownloadedPlaylists.keyOf(browseId, playlistId)
}

/**
 * The playlists "Keep downloaded playlists in sync" looks after. They are recorded whenever a
 * playlist is downloaded, also while the setting is off, so turning it on later knows them.
 */
object DownloadedPlaylists {
    private const val PREFERENCES_NAME = "downloaded_playlists"
    private const val KEY_PLAYLISTS = "playlists"
    private const val KEY_ADOPTED = "adopted_existing"
    private const val KEY_LAST_CHECK_AT = "last_check_at"

    private const val BROWSE_ID_PREFIX = "VL"
    private const val MIX_PREFIX = "RD"
    private const val CURATED_MIX_PREFIX = "RDCLAK"

    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(DownloadedPlaylist.serializer())

    fun keyOf(
        browseId: String?,
        playlistId: String?,
    ): String = browseId?.let { "yt:${it.removePrefix(BROWSE_ID_PREFIX)}" } ?: "local:$playlistId"

    /** Personal mixes hold other songs every day; keeping one in sync would never stop downloading. */
    fun canTrack(browseId: String?): Boolean {
        val id = browseId?.removePrefix(BROWSE_ID_PREFIX) ?: return true
        return !id.startsWith(MIX_PREFIX) || id.startsWith(CURATED_MIX_PREFIX)
    }

    fun all(context: Context): List<DownloadedPlaylist> = synchronized(lock) { read(preferences(context)) }

    fun track(
        context: Context,
        browseId: String?,
        playlistId: String?,
        songIds: List<String>,
    ) {
        if (browseId == null && playlistId == null) return
        if (songIds.isEmpty() || !canTrack(browseId)) return
        val key = keyOf(browseId, playlistId)
        change(context) { playlists ->
            val previous = playlists.firstOrNull { it.key == key }
            playlists.filterNot { it.key == key } +
                DownloadedPlaylist(
                    browseId = browseId?.removePrefix(BROWSE_ID_PREFIX),
                    playlistId = playlistId ?: previous?.playlistId,
                    knownSongIds = songIds.filterNot { it.isLocalMediaId() }.distinct(),
                    trackedAtMs = System.currentTimeMillis(),
                )
        }
    }

    fun untrack(
        context: Context,
        browseId: String?,
        playlistId: String?,
    ) {
        val key = keyOf(browseId, playlistId)
        change(context) { playlists -> playlists.filterNot { it.key == key } }
    }

    /** Replaces the known songs of a playlist, unless it stopped being tracked in the meantime. */
    fun updateKnownSongs(
        context: Context,
        key: String,
        songIds: List<String>,
    ) {
        change(context) { playlists ->
            playlists.map { playlist -> if (playlist.key == key) playlist.copy(knownSongIds = songIds) else playlist }
        }
    }

    /** Whether playlists downloaded before they were recorded have been looked for already. */
    fun hasAdoptedExisting(context: Context): Boolean = preferences(context).getBoolean(KEY_ADOPTED, false)

    fun setAdoptedExisting(context: Context) = preferences(context).edit { putBoolean(KEY_ADOPTED, true) }

    fun lastCheckAt(context: Context): Long = preferences(context).getLong(KEY_LAST_CHECK_AT, 0L)

    fun setLastCheckAt(
        context: Context,
        timeMs: Long,
    ) = preferences(context).edit { putLong(KEY_LAST_CHECK_AT, timeMs) }

    /** Called when the setting is off, so turning it on again starts with a fresh check. */
    fun resetChecks(context: Context) {
        val preferences = preferences(context)
        if (!preferences.contains(KEY_ADOPTED) && !preferences.contains(KEY_LAST_CHECK_AT)) return
        preferences.edit {
            remove(KEY_ADOPTED)
            remove(KEY_LAST_CHECK_AT)
        }
    }

    private fun change(
        context: Context,
        transform: (List<DownloadedPlaylist>) -> List<DownloadedPlaylist>,
    ) {
        synchronized(lock) {
            val preferences = preferences(context)
            val current = read(preferences)
            val updated = transform(current)
            if (updated == current) return
            preferences.edit { putString(KEY_PLAYLISTS, json.encodeToString(serializer, updated)) }
        }
    }

    private fun read(preferences: SharedPreferences): List<DownloadedPlaylist> {
        val value = preferences.getString(KEY_PLAYLISTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, value) }
            .onFailure { error -> Timber.w(error, "Downloaded playlists could not be read") }
            .getOrDefault(emptyList())
    }

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}
