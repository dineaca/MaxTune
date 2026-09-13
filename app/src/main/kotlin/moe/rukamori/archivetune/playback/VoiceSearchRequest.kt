/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.os.Bundle

internal data class VoiceSearchRequest(
    val query: String,
    val isResume: Boolean,
) {
    companion object {
        fun from(query: String, extras: Bundle? = null): VoiceSearchRequest {
            val normalized = query.trim()
            return VoiceSearchRequest(
                query = normalized,
                isResume = extras?.getBoolean("android.media.extra.RESUME_PLAYBACK", false) == true ||
                    normalized.equals("resume", ignoreCase = true) ||
                    normalized.equals("continue", ignoreCase = true),
            )
        }
    }
}
