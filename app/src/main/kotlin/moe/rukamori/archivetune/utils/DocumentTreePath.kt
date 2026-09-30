/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.net.Uri
import android.provider.DocumentsContract

private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
private const val PRIMARY_STORAGE_ROOT = "/storage/emulated/0"

/**
 * Renders a Storage Access Framework tree URI (from `OpenDocumentTree`) as the file-system path the
 * user recognises, e.g. `/storage/emulated/0/Music/Backups`, instead of the opaque content URI.
 *
 * Only external-storage trees map to a real path; for any other provider [fallbackName] (usually the
 * folder's display name) is returned, and the raw URI as a last resort.
 */
fun Uri.readableTreePath(fallbackName: String? = null): String {
    val documentId =
        runCatching { DocumentsContract.getTreeDocumentId(this) }.getOrNull()
            ?: return fallbackName?.takeIf(String::isNotBlank) ?: toString()

    // Downloads and some OEM providers expose the real path directly.
    if (documentId.startsWith("raw:")) return documentId.removePrefix("raw:")

    if (authority != EXTERNAL_STORAGE_AUTHORITY) {
        return fallbackName?.takeIf(String::isNotBlank) ?: documentId
    }

    val volume = documentId.substringBefore(':', missingDelimiterValue = "")
    val relativePath = documentId.substringAfter(':', missingDelimiterValue = "").trim('/')
    val root =
        when {
            volume.equals("primary", ignoreCase = true) -> PRIMARY_STORAGE_ROOT
            volume.equals("home", ignoreCase = true) -> "$PRIMARY_STORAGE_ROOT/Documents"
            volume.isNotBlank() -> "/storage/$volume"
            else -> return fallbackName?.takeIf(String::isNotBlank) ?: documentId
        }
    return if (relativePath.isEmpty()) root else "$root/$relativePath"
}
