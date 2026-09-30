/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.os.Bundle

/** What the assistant said the user was asking for. */
internal enum class VoiceSearchFocus {
    UNSTRUCTURED,
    SONG,
    ARTIST,
    ALBUM,
    PLAYLIST,
    GENRE,
}

/**
 * The structured form of a spoken media request.
 *
 * The assistant does the hard part of understanding speech and hands over the result already split
 * into fields: "play Bohemian Rhapsody by Queen" arrives as a title plus an artist plus an
 * `EXTRA_MEDIA_FOCUS` saying which one the user actually asked for. Searching the raw spoken
 * sentence throws all of that away, which is why "play the album X" used to return unrelated songs
 * whose titles happened to contain the word "album".
 */
internal data class VoiceSearchQuery(
    val raw: String,
    val focus: VoiceSearchFocus,
    val title: String?,
    val artist: String?,
    val album: String?,
    val genre: String?,
    val playlist: String?,
) {
    /**
     * Search strings to try in order, most specific first.
     *
     * Ordering is the whole point: the narrowest phrase is the one most likely to be what was asked
     * for, and the raw utterance is kept last as the fallback that always has something to match.
     */
    fun searchTerms(): List<String> =
        buildList {
            when (focus) {
                VoiceSearchFocus.SONG -> {
                    addTerm(joinNonBlank(title, artist))
                    addTerm(title)
                }

                VoiceSearchFocus.ARTIST -> {
                    addTerm(artist)
                    addTerm(joinNonBlank(title, artist))
                }

                VoiceSearchFocus.ALBUM -> {
                    addTerm(joinNonBlank(album, artist))
                    addTerm(album)
                }

                VoiceSearchFocus.PLAYLIST -> addTerm(playlist)
                VoiceSearchFocus.GENRE -> addTerm(joinNonBlank(genre, artist))
                VoiceSearchFocus.UNSTRUCTURED -> Unit
            }
            addTerm(raw)
        }.distinct()

    /** The name the resulting queue should carry, when the request identified one. */
    fun queueName(): String? =
        when (focus) {
            VoiceSearchFocus.ARTIST -> artist
            VoiceSearchFocus.ALBUM -> album
            VoiceSearchFocus.PLAYLIST -> playlist
            VoiceSearchFocus.GENRE -> genre
            VoiceSearchFocus.SONG -> title
            VoiceSearchFocus.UNSTRUCTURED -> null
        }?.takeIf { it.isNotBlank() } ?: raw.takeIf { it.isNotBlank() }

    private fun MutableList<String>.addTerm(term: String?) {
        term?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
    }

    companion object {
        // MediaStore's voice search contract. Referenced by name rather than through MediaStore
        // constants so the parsing stays readable next to the focus values it maps to.
        private const val EXTRA_MEDIA_FOCUS = "android.intent.extra.focus"
        private const val EXTRA_MEDIA_TITLE = "android.intent.extra.title"
        private const val EXTRA_MEDIA_ARTIST = "android.intent.extra.artist"
        private const val EXTRA_MEDIA_ALBUM = "android.intent.extra.album"
        private const val EXTRA_MEDIA_GENRE = "android.intent.extra.genre"
        private const val EXTRA_MEDIA_PLAYLIST = "android.intent.extra.playlist"

        private const val FOCUS_SONG = "vnd.android.cursor.item/audio"
        private const val FOCUS_ARTIST = "vnd.android.cursor.item/artist"
        private const val FOCUS_ALBUM = "vnd.android.cursor.item/album"
        private const val FOCUS_PLAYLIST = "vnd.android.cursor.item/playlist"
        private const val FOCUS_GENRE = "vnd.android.cursor.item/genre"

        fun from(
            query: String,
            extras: Bundle? = null,
        ): VoiceSearchQuery {
            val title = extras?.readString(EXTRA_MEDIA_TITLE)
            val artist = extras?.readString(EXTRA_MEDIA_ARTIST)
            val album = extras?.readString(EXTRA_MEDIA_ALBUM)
            val genre = extras?.readString(EXTRA_MEDIA_GENRE)
            val playlist = extras?.readString(EXTRA_MEDIA_PLAYLIST)

            // A declared focus is trusted; otherwise the populated fields imply one, because some
            // assistants fill the fields but omit the focus entirely.
            val focus =
                when (extras?.readString(EXTRA_MEDIA_FOCUS)) {
                    FOCUS_SONG -> VoiceSearchFocus.SONG
                    FOCUS_ARTIST -> VoiceSearchFocus.ARTIST
                    FOCUS_ALBUM -> VoiceSearchFocus.ALBUM
                    FOCUS_PLAYLIST -> VoiceSearchFocus.PLAYLIST
                    FOCUS_GENRE -> VoiceSearchFocus.GENRE
                    else ->
                        when {
                            !playlist.isNullOrBlank() -> VoiceSearchFocus.PLAYLIST
                            !title.isNullOrBlank() -> VoiceSearchFocus.SONG
                            !album.isNullOrBlank() -> VoiceSearchFocus.ALBUM
                            !artist.isNullOrBlank() -> VoiceSearchFocus.ARTIST
                            !genre.isNullOrBlank() -> VoiceSearchFocus.GENRE
                            else -> VoiceSearchFocus.UNSTRUCTURED
                        }
                }

            return VoiceSearchQuery(
                raw = query.trim(),
                focus = focus,
                title = title,
                artist = artist,
                album = album,
                genre = genre,
                playlist = playlist,
            )
        }

        private fun Bundle.readString(key: String): String? =
            runCatching { getString(key) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }

        private fun joinNonBlank(vararg parts: String?): String? =
            parts
                .mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
                .takeIf { it.isNotEmpty() }
                ?.joinToString(" ")
    }
}
