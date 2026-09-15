/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.os.Bundle

/**
 * A spoken request, split into the part that decides what to do with it.
 *
 * @param isResume the request carries no searchable intent and means "carry on playing". A blank
 *   query counts, because both a bare `MEDIA_PLAY_FROM_SEARCH` and a browse tap arrive that way and
 *   searching for nothing would otherwise clear the queue.
 * @param name what the resulting queue should be called, or `null` when there is nothing to name.
 */
internal data class VoiceSearchRequest(
    val query: String,
    val isResume: Boolean,
    val name: String?,
) {
    companion object {
        private const val EXTRA_RESUME_PLAYBACK = "android.media.extra.RESUME_PLAYBACK"

        fun from(
            query: String,
            extras: Bundle? = null,
        ): VoiceSearchRequest {
            val normalized = query.trim()
            val isResume =
                normalized.isBlank() ||
                    extras?.getBoolean(EXTRA_RESUME_PLAYBACK, false) == true ||
                    normalized.equals("resume", ignoreCase = true) ||
                    normalized.equals("continue", ignoreCase = true)
            return VoiceSearchRequest(
                query = normalized,
                isResume = isResume,
                name = if (isResume) null else normalized.takeIf(String::isNotBlank),
            )
        }
    }
}
