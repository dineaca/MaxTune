/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.utils.reportException
import kotlin.coroutines.cancellation.CancellationException

/**
 * "Title - Artist" of a song, as the download notifications show it. [requestTitle] is the title its
 * download was requested with; the artist is read from the library and left out when it has none.
 */
internal suspend fun downloadSongLabel(
    database: MusicDatabase,
    songId: String,
    requestTitle: String,
): String {
    val song =
        try {
            withContext(Dispatchers.IO) { database.song(songId).first() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportException(e)
            null
        }
    val title = requestTitle.ifBlank { song?.song?.title.orEmpty() }
    val artists = song?.artists?.joinToString { it.name }.orEmpty()
    return if (artists.isBlank()) title else "$title - $artists"
}
