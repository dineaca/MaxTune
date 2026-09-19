/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri

/** Stores the user-selected artwork URI for an Android Auto folder. */
object AutoArtworkRepository {
    private const val PREFERENCES = "android_auto_artwork"

    fun artworkUri(context: Context, key: String): Uri? =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(key, null)
            ?.let(Uri::parse)

    /**
     * Persists [uri] as the artwork for [key], but only if it decodes to a raster bitmap.
     *
     * Android Auto icons are rendered through [android.graphics.BitmapFactory] (see
     * [moe.rukamori.archivetune.utils.CoilBitmapLoader]), which handles PNG/JPG/WebP/etc. but not
     * vector formats such as SVG. Rejecting undecodable images here avoids storing an artwork that
     * would silently fail to show on the head unit.
     *
     * @return the persisted [uri] on success, or `null` when the image cannot be decoded.
     */
    fun importArtwork(context: Context, key: String, uri: Uri): Uri? {
        if (!canDecode(context, uri)) return null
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

    /** True when [uri] points to an image the platform bitmap decoder can read. */
    private fun canDecode(context: Context, uri: Uri): Boolean =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, bounds)
                bounds.outWidth > 0 && bounds.outHeight > 0
            } ?: false
        }.getOrDefault(false)

    fun resetArtwork(context: Context, key: String) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .remove(key)
            .apply()
    }
}
