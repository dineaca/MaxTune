/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.content.Context
import android.net.Uri

/** Stores the user-selected artwork URI for an Android Auto folder. */
object AutoArtworkRepository {
    private const val PREFERENCES = "android_auto_artwork"

    fun artworkUri(context: Context, key: String): Uri? =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(key, null)
            ?.let(Uri::parse)

    fun importArtwork(context: Context, key: String, uri: Uri): Uri {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(key, uri.toString())
            .apply()
        return uri
    }

    fun resetArtwork(context: Context, key: String) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .remove(key)
            .apply()
    }
}
