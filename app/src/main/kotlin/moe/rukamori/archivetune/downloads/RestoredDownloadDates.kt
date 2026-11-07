/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/**
 * When the songs of a restored backup were first downloaded, in epoch milliseconds.
 *
 * Downloading a song again after a restore gives its download a new date, so the date the backup
 * recorded is kept here and shown as the song's "Date added" in Downloads instead. Songs downloaded
 * on this device only use their download's own date. A song leaves this list when its download is
 * removed, so downloading it again later counts as newly added.
 */
object RestoredDownloadDates {
    private const val PREFERENCES_NAME = "restored_download_dates"

    private val lock = Any()

    /** Every restored song with its recorded date. */
    fun dates(context: Context): Map<String, Long> =
        synchronized(lock) {
            preferences(context).all.mapNotNull { (songId, value) ->
                (value as? Long)?.takeIf { it > 0L }?.let { date -> songId to date }
            }.toMap()
        }

    /** [dates], then again after every change. */
    fun observe(context: Context): Flow<Map<String, Long>> =
        callbackFlow {
            val preferences = preferences(context)
            // Held by this flow: SharedPreferences only keeps a weak reference to its listeners.
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(dates(context)) }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            trySend(dates(context))
            awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }.conflate()

    /** Records [dates], keeping the earlier one where a song already has a date. */
    fun keepEarliest(
        context: Context,
        dates: Map<String, Long>,
    ) {
        val valid = dates.filter { (songId, date) -> songId.isNotBlank() && date > 0L }
        if (valid.isEmpty()) return
        synchronized(lock) {
            val preferences = preferences(context)
            val editor = preferences.edit()
            var changed = false
            valid.forEach { (songId, date) ->
                val current = preferences.getLong(songId, 0L)
                if (current <= 0L || date < current) {
                    editor.putLong(songId, date)
                    changed = true
                }
            }
            if (changed) editor.apply()
        }
    }

    fun remove(
        context: Context,
        songId: String,
    ) {
        synchronized(lock) {
            val preferences = preferences(context)
            if (preferences.contains(songId)) preferences.edit().remove(songId).apply()
        }
    }

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}
