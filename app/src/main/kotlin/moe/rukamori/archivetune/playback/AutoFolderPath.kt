/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import moe.rukamori.archivetune.constants.AutoCustomFolder
import moe.rukamori.archivetune.constants.AutoFolderChild

internal data class AutoFolderPath(
    val folder: AutoCustomFolder,
    val child: AutoFolderChild? = null,
    val remainingSegments: List<String> = emptyList(),
) {
    companion object {
        const val PREFIX = "auto_folder"

        // Retain aliases already issued by the shipped browser, but never resolve hidden nodes.
        fun resolve(mediaId: String, folders: List<AutoCustomFolder>): AutoFolderPath? {
            val path = AutoMediaId.segments(mediaId)
            if (path.firstOrNull() != PREFIX) return null
            val folderId = path.getOrNull(1)?.let(AutoMediaId::decode) ?: return null
            val folder = folders.firstOrNull { it.id == folderId && !it.hidden && it.hasVisibleChildren }
                ?: return null
            if (path.size == 2) return AutoFolderPath(folder)
            val childId = AutoMediaId.decode(path[2])
            val child = folder.children.firstOrNull { it.id == childId && !it.hidden } ?: return null
            if (child is AutoFolderChild.Item) return AutoFolderPath(folder, child, path.drop(3))
            child as AutoFolderChild.SubFolder
            if (child.items.none { !it.hidden }) return null
            if (path.size == 3) return AutoFolderPath(folder, child)
            val itemId = AutoMediaId.decode(path[3])
            val item = child.items.firstOrNull { it.id == itemId && !it.hidden } ?: return null
            return AutoFolderPath(folder, item, path.drop(4))
        }
    }
}
