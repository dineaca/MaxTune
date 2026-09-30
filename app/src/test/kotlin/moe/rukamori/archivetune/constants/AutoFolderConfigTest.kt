/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.constants

import moe.rukamori.archivetune.home.HomeSnapshotSection
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoFolderConfigTest {
    @Test
    fun nestedReferencesSurviveWithoutBeingAutomaticallyAddedToHome() {
        val childKey = "${HomeSectionKeys.SIMILAR_RECOMMENDATIONS}/artist"
        val deepKey = "$childKey/deeper"
        val snapshot = listOf(
            HomeSnapshotSection(
                HomeSectionKeys.SIMILAR_RECOMMENDATIONS, "Similar", emptyList(),
                children = listOf(
                    HomeSnapshotSection(childKey, "Similar to artist", emptyList(), children = listOf(
                        HomeSnapshotSection(deepKey, "Deeper", emptyList()),
                    )),
                ),
            ),
        )
        val custom = AutoCustomFolder(
            id = "custom", title = "Custom",
            children = listOf(
                AutoFolderChild.Item("child", childKey, hidden = true, tile = true),
                AutoFolderChild.SubFolder("sub", "Sub", listOf(AutoFolderChild.Item("deep", deepKey))),
            ),
        )
        val folders = listOf(
            AutoCustomFolder(AutoCustomFolder.HOME_FOLDER_ID, "Home", emptyList()),
            custom,
        )

        val reconciled = folders.withCurrentHomeSections(
            keys = snapshot.autoHomeSections().map { it.key }.toList(),
            rootKeys = snapshot.map { it.key },
        )

        assertEquals(custom, reconciled[1])
        assertEquals(
            listOf(HomeSectionKeys.SIMILAR_RECOMMENDATIONS),
            reconciled.first().children.filterIsInstance<AutoFolderChild.Item>().map { it.key },
        )
    }
}
