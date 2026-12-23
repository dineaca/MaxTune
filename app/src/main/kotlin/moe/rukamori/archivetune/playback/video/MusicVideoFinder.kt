/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.video

import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_OMV
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.TitleArtistSeparator
import moe.rukamori.archivetune.playback.comparable
import moe.rukamori.archivetune.playback.comparableTitle
import moe.rukamori.archivetune.playback.withoutGuests
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** Finds the official music video of a song and remembers the answer, including that there is none. */
@Singleton
class MusicVideoFinder
    @Inject
    constructor() {
        private class Answer(
            val video: SongItem?,
        )

        private val answers = LruCache<String, Answer>(MAX_REMEMBERED_SONGS)

        fun markUnavailable(songId: String) {
            answers.put(songId, Answer(null))
        }

        suspend fun find(song: MediaMetadata): SongItem? {
            answers.get(song.id)?.let { return it.video }
            val artist = song.artists.firstOrNull()?.name?.takeIf(String::isNotBlank) ?: return null
            val results =
                withContext(Dispatchers.IO) {
                    YouTube.search(
                        query = "${song.title.withoutGuests()} $artist",
                        filter = YouTube.SearchFilter.FILTER_VIDEO,
                        useAccountContext = false,
                    )
                }.getOrElse { failure ->
                    if (failure is CancellationException) throw failure
                    Timber.tag("MusicVideo").w(failure, "Music video lookup failed for %s", song.id)
                    return null
                }
            val video =
                results.items
                    .filterIsInstance<SongItem>()
                    .firstOrNull { it.isOfficialVideoOf(song) }
            answers.put(song.id, Answer(video))
            return video
        }

        private fun SongItem.isOfficialVideoOf(song: MediaMetadata): Boolean {
            val type =
                endpoint
                    ?.watchEndpointMusicSupportedConfigs
                    ?.watchEndpointMusicConfig
                    ?.musicVideoType
            if (id == song.id || type != MUSIC_VIDEO_TYPE_OMV || !hasPlausibleLengthFor(song)) return false

            val songTitle = song.title.withoutGuests().comparableTitle()
            if (songTitle.isEmpty()) return false
            val videoTitle = title.withoutGuests().comparableTitle()
            val songArtistNames = song.artists.mapTo(HashSet()) { it.name.comparable() }
            val songArtistIds = song.artists.mapNotNullTo(HashSet()) { it.id }
            val isSameArtist =
                artists.any { artist ->
                    (artist.id != null && artist.id in songArtistIds) || artist.name.comparable() in songArtistNames
                }
            if (isSameArtist && videoTitle == songTitle) return true

            val separator = TitleArtistSeparator.find(videoTitle) ?: return false
            val titledArtist = videoTitle.substring(0, separator.range.first).trim()
            val titledSong = videoTitle.substring(separator.range.last + 1).trim()
            return titledSong == songTitle &&
                (isSameArtist || songArtistNames.any { titledArtist == it || titledArtist.startsWith("$it,") })
        }

        private fun SongItem.hasPlausibleLengthFor(song: MediaMetadata): Boolean {
            val videoSeconds = duration ?: return true
            if (song.duration <= 0) return true
            return videoSeconds in (song.duration / 2)..(song.duration * 3)
        }

        private companion object {
            const val MAX_REMEMBERED_SONGS = 256
        }
    }
