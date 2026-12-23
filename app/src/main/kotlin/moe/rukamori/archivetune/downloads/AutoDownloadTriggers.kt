/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.media3.exoplayer.offline.Download
import moe.rukamori.archivetune.R

/** The setting that started a download on its own; [settingName] is the title the setting has in the app. */
enum class AutoDownloadTrigger(
    @StringRes val settingName: Int,
) {
    ON_LIKE(R.string.auto_download_on_like),
    FREQUENTLY_PLAYED(R.string.auto_download_on_repeat),
    PLAYLIST_SYNC(R.string.sync_downloaded_playlists),
}

/** How many songs of the current run of automatic downloads are downloaded, out of how many it holds. */
data class AutoDownloadProgress(
    val completedCount: Int,
    val totalCount: Int,
)

/**
 * The downloads an automation setting started, so the download notification can name that setting.
 *
 * Kept in memory only: a download that continues in a new process is shown like any other download.
 * A run holds every song marked while an earlier one of it is still downloading, and starts over
 * with the first song marked after all of them ended.
 */
object AutoDownloadTriggers {
    /** A just-marked song reaches the download manager a moment later; until then it counts as downloading. */
    private const val HAND_OVER_GRACE_MS = 10_000L

    private class Entry(
        val trigger: AutoDownloadTrigger,
        val markedAtMs: Long,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()

    /** Records that [trigger] is about to download [songId]; [downloads] is the current state of every download. */
    fun mark(
        songId: String,
        trigger: AutoDownloadTrigger,
        downloads: Map<String, Download>,
    ) {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (entries.all { (id, entry) -> isOver(entry, downloads[id], now) }) entries.clear()
            // Removed first, so a song marked again moves to the end of the run.
            entries.remove(songId)
            entries[songId] = Entry(trigger, now)
        }
    }

    /** Called when the download of [songId] is removed: a later download of it is no longer an automatic one. */
    fun forget(songId: String) {
        synchronized(lock) { entries.remove(songId) }
    }

    /** The setting that started the download of [songId], or null when it was not started by one. */
    fun triggerOf(songId: String): AutoDownloadTrigger? = synchronized(lock) { entries[songId]?.trigger }

    fun progress(downloads: Map<String, Download>): AutoDownloadProgress =
        synchronized(lock) {
            AutoDownloadProgress(
                completedCount = entries.keys.count { songId -> downloads[songId]?.state == Download.STATE_COMPLETED },
                totalCount = entries.size,
            )
        }

    private fun isOver(
        entry: Entry,
        download: Download?,
        now: Long,
    ): Boolean =
        when (download?.state) {
            Download.STATE_COMPLETED -> true

            // Not in the download manager (yet, or removed again), or failed (possibly a failure from
            // before the song was marked): over only once the hand-over time has passed.
            null, Download.STATE_FAILED, Download.STATE_REMOVING -> now - entry.markedAtMs > HAND_OVER_GRACE_MS

            else -> false
        }
}
