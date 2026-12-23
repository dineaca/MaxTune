/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.MediaItem
import moe.rukamori.archivetune.extensions.metadata
import java.util.Locale

/**
 * The songs played lately, so autoplay does not add them again. Kept in memory only. A song is known
 * by its id and by its title and artist, so its video and its audio version count as the same song
 * while a remix or a live version does not. Main thread only.
 */
internal class AutoplayHistory {
    private val playedKeys = LinkedHashSet<String>()

    fun record(item: MediaItem) {
        for (key in keysOf(item)) {
            // Removed first, so a song played again counts as the most recent one.
            playedKeys.remove(key)
            playedKeys.add(key)
        }
        val iterator = playedKeys.iterator()
        while (playedKeys.size > MAX_KEYS && iterator.hasNext()) {
            iterator.next()
            iterator.remove()
        }
    }

    /**
     * Splits [candidates] into songs autoplay may add and songs that were played lately or are in
     * [queued] already. A song that appears twice in [candidates] is new only once.
     */
    fun partition(
        candidates: List<MediaItem>,
        queued: List<MediaItem>,
    ): Pair<List<MediaItem>, List<MediaItem>> {
        if (candidates.isEmpty()) return candidates to emptyList()
        val seen = HashSet(playedKeys)
        queued.forEach { item -> seen.addAll(keysOf(item)) }
        return candidates.partition { item ->
            val keys = keysOf(item)
            val isNew = keys.none(seen::contains)
            seen.addAll(keys)
            isNew
        }
    }

    private fun keysOf(item: MediaItem): List<String> {
        val idKey = "id:${item.mediaId}"
        val metadata = item.metadata ?: return listOf(idKey)
        val title = normalizedTitle(metadata.title)
        val artist =
            metadata.artists
                .firstOrNull()
                ?.name
                .orEmpty()
                .lowercase(Locale.ROOT)
                .trim()
        if (title.isBlank() || artist.isBlank()) return listOf(idKey)
        return listOf(idKey, "song:$title|$artist")
    }

    private fun normalizedTitle(title: String): String =
        title
            .lowercase(Locale.ROOT)
            .replace(UPLOAD_LABEL) { match -> if (VERSION_WORD.containsMatchIn(match.value)) match.value else " " }
            .replace(WHITESPACE, " ")
            .trim()

    private companion object {
        /** Two keys per song. */
        const val MAX_KEYS = 1_000

        /** A bracketed part that names the kind of upload or a guest, not another version of the song. */
        val UPLOAD_LABEL =
            Regex("""[(\[][^()\[\]]*\b(?:official|video|audio|lyrics?|visuali[sz]er|mv|m/v|hd|hq|4k|feat|ft)\b[^()\[\]]*[)\]]""")
        val VERSION_WORD =
            Regex("""\b(?:remix|mix|live|acoustic|instrumental|karaoke|cover|version|edit|demo|slowed|sped|reverb|remaster(?:ed)?)\b""")
        val WHITESPACE = Regex("""\s+""")
    }
}
