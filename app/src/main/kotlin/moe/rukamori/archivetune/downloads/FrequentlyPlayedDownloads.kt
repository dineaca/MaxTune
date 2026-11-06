/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.content.Context
import android.content.SharedPreferences

/**
 * The songs downloaded by "Auto download frequently played".
 *
 * A backup records them next to the list of downloaded songs, so a restore downloads them again
 * even when "Auto download on like" would skip them, e.g. a song that is only liked while that
 * setting downloads "liked more" songs only. A song leaves this list when its download is removed.
 */
object FrequentlyPlayedDownloads {
    private const val PREFERENCES_NAME = "frequently_played_downloads"
    private const val KEY_SONG_IDS = "song_ids"

    private val lock = Any()

    /** Every song currently marked as downloaded because it is played often. */
    fun songIds(context: Context): Set<String> =
        synchronized(lock) {
            HashSet(preferences(context).getStringSet(KEY_SONG_IDS, null).orEmpty())
        }

    fun mark(
        context: Context,
        songId: String,
    ) = mark(context, listOf(songId))

    fun mark(
        context: Context,
        songIds: Collection<String>,
    ) {
        val ids = songIds.filter { songId -> songId.isNotBlank() }
        if (ids.isEmpty()) return
        update(context) { marked -> marked.addAll(ids) }
    }

    fun unmark(
        context: Context,
        songId: String,
    ) = update(context) { marked -> marked.remove(songId) }

    private inline fun update(
        context: Context,
        change: (MutableSet<String>) -> Boolean,
    ) {
        synchronized(lock) {
            val preferences = preferences(context)
            // The set returned by SharedPreferences must not be modified, so a copy is changed.
            val marked = HashSet(preferences.getStringSet(KEY_SONG_IDS, null).orEmpty())
            if (!change(marked)) return
            preferences
                .edit()
                .apply {
                    if (marked.isEmpty()) remove(KEY_SONG_IDS) else putStringSet(KEY_SONG_IDS, marked)
                }.apply()
        }
    }

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}
