/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.content.SharedPreferences

/**
 * The songs liked by "Auto like frequently played".
 *
 * A song is auto-liked at most once: when the listener later removes that like, the song stays in
 * this list so its next qualifying play does not like it again.
 */
object AutoLikedSongs {
    private const val PREFERENCES_NAME = "auto_liked_songs"
    private const val KEY_SONG_IDS = "song_ids"

    private val lock = Any()

    fun contains(
        context: Context,
        songId: String,
    ): Boolean =
        synchronized(lock) {
            preferences(context).getStringSet(KEY_SONG_IDS, null)?.contains(songId) == true
        }

    fun mark(
        context: Context,
        songId: String,
    ) {
        if (songId.isBlank()) return
        synchronized(lock) {
            val preferences = preferences(context)
            // The set returned by SharedPreferences must not be modified, so a copy is changed.
            val marked = HashSet(preferences.getStringSet(KEY_SONG_IDS, null).orEmpty())
            if (!marked.add(songId)) return
            preferences.edit().putStringSet(KEY_SONG_IDS, marked).apply()
        }
    }

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}
