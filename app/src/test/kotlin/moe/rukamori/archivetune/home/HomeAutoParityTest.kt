/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import com.google.common.collect.ImmutableList
import moe.rukamori.archivetune.constants.AutoCustomFolder
import moe.rukamori.archivetune.constants.AutoFolderChild
import moe.rukamori.archivetune.constants.AutoItemKeys
import moe.rukamori.archivetune.constants.AutoTopLevelEntry
import moe.rukamori.archivetune.constants.HomeSectionKeys
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.constants.QuickPicksDisplayMode
import moe.rukamori.archivetune.constants.isHomeShelfKey
import moe.rukamori.archivetune.constants.withCurrentHomeSections
import moe.rukamori.archivetune.constants.visibleHomeSections
import moe.rukamori.archivetune.constants.orderedHomeSections
import moe.rukamori.archivetune.constants.persistHomeSectionOrder
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Artist as LocalArtist
import moe.rukamori.archivetune.innertube.models.Artist
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.library.LibraryTopMix
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.SimilarRecommendation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android Auto mirrors the phone's Home feed. These pin the rules that keep the two in step, after
 * the car listed shelves the phone never draws (an empty "Your YouTube playlists") and opened them
 * onto nothing.
 */
class HomeAutoParityTest {
    @Test
    fun accountPlaylistsShelf_isAbsent_whenTheAccountHasNone() {
        val snapshot =
            homeContentSnapshot(
                uiState = uiState(),
                quickPicksLabel = QUICK_PICKS_LABEL,
                reservedTitles = emptySet(),
            )

        assertTrue(snapshot.none { it.key == HomeSectionKeys.ACCOUNT_PLAYLISTS })
    }

    @Test
    fun accountPlaylistsShelf_carriesItsPlaylists_whenTheAccountHasThem() {
        val snapshot =
            homeContentSnapshot(
                uiState = uiState(accountPlaylists = listOf(playlistItem("PL1", "Road trip"))),
                quickPicksLabel = QUICK_PICKS_LABEL,
                reservedTitles = emptySet(),
            )

        val section = snapshot.single { it.key == HomeSectionKeys.ACCOUNT_PLAYLISTS }
        val item = section.items.single()
        assertEquals(HomeSnapshotItemType.ONLINE_PLAYLIST, item.type)
        assertEquals("PL1", item.id)
        assertEquals("Road trip", item.title)
    }

    @Test
    fun emptyShelves_areNeverRecorded() {
        // A recorded shelf is a row the car draws, and a row with nothing behind it is the "folder is
        // empty" report this whole mechanism exists to prevent.
        val snapshot =
            homeContentSnapshot(
                uiState = uiState(accountPlaylists = listOf(playlistItem("PL1", "Road trip"))),
                quickPicksLabel = QUICK_PICKS_LABEL,
                reservedTitles = emptySet(),
            )

        assertTrue(snapshot.all { it.items.isNotEmpty() || it.children.isNotEmpty() })
    }

    @Test
    fun nestedSnapshot_roundTripsMixedItemsAndChildren() {
        val song = HomeSnapshotItem(HomeSnapshotItemType.ONLINE_SONG, "song1", "Song")
        val playlist = HomeSnapshotItem(
            HomeSnapshotItemType.ONLINE_PLAYLIST, "PL1", "Mix",
            playEndpoint = WatchEndpoint(
                videoId = "seed", playlistId = "personalized", params = "context",
                index = 0, playlistSetVideoId = "set-video",
            ),
        )
        val child = HomeSnapshotSection(
            key = "${HomeSectionKeys.SIMILAR_RECOMMENDATIONS}/LOCAL_ARTIST/UC1",
            title = "Similar to Artist",
            items = listOf(playlist, song),
        )
        val snapshot = listOf(
            HomeSnapshotSection(
                key = HomeSectionKeys.SIMILAR_RECOMMENDATIONS,
                title = null,
                items = emptyList(),
                children = listOf(child),
            ),
        )

        assertEquals(snapshot, deserializeHomeContentSnapshot(serializeHomeContentSnapshot(snapshot)))
    }

    @Test
    fun legacySnapshot_withoutChildren_keepsItsItems() {
        val raw = """[{"k":"similar_recommendations/0","t":"Similar to Artist","i":[{"y":"ONLINE_PLAYLIST","id":"PL1","n":"Mix"}]}]"""
        val section = deserializeHomeContentSnapshot(raw).single()

        assertEquals("similar_recommendations/0", section.key)
        assertTrue(section.children.isEmpty())
        assertEquals(HomeSnapshotItemType.ONLINE_PLAYLIST, section.items.single().type)
        assertEquals("PL1", section.items.single().id)
        assertEquals(null, section.items.single().playEndpoint)
    }

    @Test
    fun accountPlaylist_preservesPersonalizedPlayEndpoint() {
        val endpoint = WatchEndpoint(playlistId = "personalized", params = "context")
        val snapshot = homeContentSnapshot(
            uiState = uiState(accountPlaylists = listOf(playlistItem("PL1", "Mix").copy(playEndpoint = endpoint))),
            quickPicksLabel = QUICK_PICKS_LABEL,
            reservedTitles = emptySet(),
        )
        val item = snapshot.single().items.single()
        assertEquals(endpoint, item.playEndpoint)
        val restored = deserializeHomeContentSnapshot(serializeHomeContentSnapshot(snapshot)).single().items.single()
        assertEquals(endpoint, restored.playEndpoint)
        assertEquals(null, restored.playEndpoint?.index)
    }

    @Test
    fun similarRecommendations_keepMixedItemsSeparatedByArtist_andSkipEmptyChildren() {
        val endpoint = WatchEndpoint(playlistId = "personalized", params = "artist-context")
        val playlist = playlistItem("PL1", "Artist mix").copy(playEndpoint = endpoint)
        val song = SongItem("song1", "Song", listOf(Artist("Artist", "UC1")), thumbnail = "art")
        val state = uiState().copy(
            similarRecommendations = ImmutableList.of(
                SimilarRecommendation(LocalArtist(ArtistEntity("UC1", "First"), 0), listOf(playlist, song)),
                SimilarRecommendation(LocalArtist(ArtistEntity("UC2", "Empty"), 0), emptyList()),
                SimilarRecommendation(LocalArtist(ArtistEntity("UC3", "Third"), 0), listOf(song)),
            ),
        )
        val snapshot = homeContentSnapshot(state, QUICK_PICKS_LABEL, emptySet())
        val parent = snapshot.single()

        assertEquals(HomeSectionKeys.SIMILAR_RECOMMENDATIONS, parent.key)
        assertTrue(parent.items.isEmpty())
        assertEquals(listOf("Similar to First", "Similar to Third"), parent.children.map { it.title })
        assertEquals(listOf("similar_recommendations/LOCAL_ARTIST/UC1", "similar_recommendations/LOCAL_ARTIST/UC3"), parent.children.map { it.key })
        assertEquals(listOf("PL1", "song1"), parent.children[0].items.map { it.id })
        assertEquals(listOf(HomeSnapshotItemType.ONLINE_PLAYLIST, HomeSnapshotItemType.ONLINE_SONG), parent.children[0].items.map { it.type })
        assertEquals(endpoint, parent.children[0].items[0].playEndpoint)
        assertEquals(listOf("song1"), parent.children[1].items.map { it.id })
        assertEquals(snapshot, deserializeHomeContentSnapshot(serializeHomeContentSnapshot(snapshot)))
        val reordered = homeContentSnapshot(
            state.copy(similarRecommendations = ImmutableList.copyOf(state.similarRecommendations.reversed())),
            QUICK_PICKS_LABEL, emptySet(),
        ).single()
        assertEquals(parent.children.associateBy { it.key }, reordered.children.associateBy { it.key })
    }

    @Test
    fun similarRecommendations_withOnlyEmptyChildren_areAbsent() {
        val state = uiState().copy(
            similarRecommendations = ImmutableList.of(
                SimilarRecommendation(LocalArtist(ArtistEntity("UC1", "Empty"), 0), emptyList()),
            ),
        )
        assertTrue(homeContentSnapshot(state, QUICK_PICKS_LABEL, emptySet()).isEmpty())
    }

    @Test
    fun visibility_preservesOrderAndNewShelves_whileHidingRemoteAndBuiltInShelves() {
        val live = "remote:Live performances"
        val fresh = "remote:New discoveries"
        val available = listOf(HomeSectionKeys.QUICK_PICKS, live, HomeSectionKeys.ACCOUNT_PLAYLISTS, fresh)
        val order = listOf(live, HomeSectionKeys.ACCOUNT_PLAYLISTS, HomeSectionKeys.QUICK_PICKS).joinToString("\n")

        assertEquals(
            listOf(HomeSectionKeys.ACCOUNT_PLAYLISTS, fresh),
            visibleHomeSections(order, setOf(live, HomeSectionKeys.QUICK_PICKS), available),
        )
        assertTrue(visibleHomeSections(order, available.toSet(), available).isEmpty())
        assertEquals(listOf(live, HomeSectionKeys.ACCOUNT_PLAYLISTS, HomeSectionKeys.QUICK_PICKS, fresh),
            visibleHomeSections(order, emptySet(), available))
    }

    @Test
    fun visibility_hidesAllRemoteTitleOccurrences_despiteCaseSpacingAndOrderChanges() {
        val available = listOf("remote: LIVE   PERFORMANCES #2", "remote:Live performances", "remote:Other")
        assertEquals(listOf("remote:Other"), visibleHomeSections(null, setOf("remote:Live performances#1"), available))
        assertEquals(available, visibleHomeSections(null, emptySet(), available))
    }

    @Test
    fun hidingBaseLivePerformances_alsoHidesGeneratedDuplicateSibling() {
        val keys = HomeSectionKeys.remoteKeys(listOf("Live performances", "Other", "Live performances"))
        assertEquals(listOf("remote:Live performances", "remote:Other", "remote:Live performances#1"), keys)

        assertEquals(listOf("remote:Other"), visibleHomeSections(null, setOf(keys[0]), keys))
        assertEquals(listOf("remote:Other"), visibleHomeSections(null, setOf(keys[2]), keys.reversed()))
        assertEquals(keys, visibleHomeSections(null, emptySet(), keys))
    }

    @Test
    fun ordering_movesAllLogicalSiblingsTogether_preservingTheirFeedOrder() {
        val available = listOf("remote:Other", "remote: MIX #1", "remote:New", "remote:Mix")
        val order = "remote:mix\nremote:Other\nremote:Mix#1\nremote:Missing"
        assertEquals(
            listOf("remote: MIX #1", "remote:Mix", "remote:Other", "remote:New"),
            orderedHomeSections(order, available),
        )
        assertEquals(available, orderedHomeSections(null, available))
    }

    @Test
    fun persistingOrder_keepsMissingKeysAndLegacySiblingEntries() {
        val persisted = persistHomeSectionOrder(
            "remote:Missing\nremote:Mix#1\nremote:Other",
            listOf("remote:Mix", "remote:Other"),
        )
        assertEquals("remote:Mix\nremote:Other\nremote:Missing\nremote:Mix#1", persisted)
        assertEquals(
            listOf("remote:Mix#1", "remote:Mix", "remote:Other", "remote:Missing"),
            orderedHomeSections(persisted, listOf("remote:Other", "remote:Mix#1", "remote:Missing", "remote:Mix")),
        )
    }

    @Test
    fun shelfKeys_areDistinguishedFromLibraryAndPlaylistEntries() {
        assertTrue(isHomeShelfKey(HomeSectionKeys.ACCOUNT_PLAYLISTS))
        assertTrue(isHomeShelfKey("${HomeSectionKeys.REMOTE_PREFIX}Mixed for you"))
        assertFalse(isHomeShelfKey(AutoItemKeys.topLevel(AutoTopLevelEntry.LIKED)))
        assertFalse(isHomeShelfKey(AutoItemKeys.playlist("abc123")))
    }

    @Test
    fun browseTree_dropsShelvesTheFeedNoLongerReports_butKeepsLibraryEntries() {
        val tree =
            listOf(
                AutoCustomFolder(
                    id = AutoCustomFolder.HOME_FOLDER_ID,
                    title = "Home",
                    children =
                        listOf(
                            item("a", HomeSectionKeys.QUICK_PICKS),
                            item("b", HomeSectionKeys.ACCOUNT_PLAYLISTS),
                            item("c", AutoItemKeys.topLevel(AutoTopLevelEntry.LIKED)),
                            item("d", AutoItemKeys.playlist("abc123")),
                        ),
                ),
            )

        val keys = tree.withCurrentHomeSections(listOf(HomeSectionKeys.QUICK_PICKS)).childKeys()

        assertTrue(HomeSectionKeys.QUICK_PICKS in keys)
        assertFalse(HomeSectionKeys.ACCOUNT_PLAYLISTS in keys)
        assertTrue(AutoItemKeys.topLevel(AutoTopLevelEntry.LIKED) in keys)
        assertTrue(AutoItemKeys.playlist("abc123") in keys)
    }

    @Test
    fun browseTree_isUntouched_beforeTheFeedHasReported() {
        // A fresh install can pair a car before Home has ever been opened; filtering against an empty
        // report would hand the car an empty Home folder instead of a not-yet-known one.
        val tree =
            listOf(
                AutoCustomFolder(
                    id = AutoCustomFolder.HOME_FOLDER_ID,
                    title = "Home",
                    children = listOf(item("a", HomeSectionKeys.QUICK_PICKS)),
                ),
            )

        assertEquals(tree, tree.withCurrentHomeSections(emptyList()))
    }

    @Test
    fun browseTree_listsNoHomeShelves_whenHomeReportedItselfEmpty() {
        // Logged out with nothing listened to, Home is empty. The car listed its default shelves
        // then, because an empty Home was treated like a Home that had never been opened.
        val tree =
            listOf(
                AutoCustomFolder(
                    id = AutoCustomFolder.HOME_FOLDER_ID,
                    title = "Home",
                    children =
                        listOf(
                            item("a", HomeSectionKeys.LIBRARY_TOP_MIXES),
                            item("b", HomeSectionKeys.QUICK_PICKS),
                            item("c", AutoItemKeys.topLevel(AutoTopLevelEntry.LIKED)),
                        ),
                ),
            )

        val reconciled = tree.withCurrentHomeSections(emptyList(), reported = true)

        assertEquals(listOf(AutoItemKeys.topLevel(AutoTopLevelEntry.LIKED)), reconciled.childKeys())
    }

    @Test
    fun browseTree_listsTopMixes_onlyWhenHomeReportsThem() {
        val tree =
            listOf(
                AutoCustomFolder(
                    id = AutoCustomFolder.HOME_FOLDER_ID,
                    title = "Home",
                    children =
                        listOf(
                            item("a", HomeSectionKeys.LIBRARY_TOP_MIXES),
                            item("b", HomeSectionKeys.QUICK_PICKS),
                        ),
                ),
            )

        // Before Home has reported, nothing says whether there are mixes.
        assertEquals(listOf(HomeSectionKeys.QUICK_PICKS), tree.withCurrentHomeSections(emptyList()).childKeys())
        assertEquals(
            listOf(HomeSectionKeys.QUICK_PICKS),
            tree.withCurrentHomeSections(listOf(HomeSectionKeys.QUICK_PICKS)).childKeys(),
        )
        assertEquals(
            listOf(HomeSectionKeys.LIBRARY_TOP_MIXES, HomeSectionKeys.QUICK_PICKS),
            tree
                .withCurrentHomeSections(listOf(HomeSectionKeys.LIBRARY_TOP_MIXES, HomeSectionKeys.QUICK_PICKS))
                .childKeys(),
        )
    }

    @Test
    fun topMixesShelf_holdsOnePlayableEntryPerMix_andIsAbsentWithoutMixes() {
        assertEquals(null, topMixesSnapshotSection(emptyList()))
        assertEquals(null, topMixesSnapshotSection(listOf(topMix("empty", "Empty mix"))))

        val shelf = topMixesSnapshotSection(listOf(topMix("m1", "Morning", "s1", "s2"), topMix("empty", "Empty mix")))!!

        assertEquals(HomeSectionKeys.LIBRARY_TOP_MIXES, shelf.key)
        assertTrue(shelf.items.isEmpty())
        assertEquals(listOf("${HomeSectionKeys.LIBRARY_TOP_MIXES}/m1"), shelf.children.map { it.key })
        val mix = shelf.children.single()
        assertEquals("Morning", mix.title)
        assertEquals(listOf("s1", "s2"), mix.items.map { it.id })
        assertTrue(mix.items.all { it.type == HomeSnapshotItemType.LOCAL_SONG })
        // Recorded and read back unchanged, so the car plays the songs the phone lists.
        assertEquals(listOf(shelf), deserializeHomeContentSnapshot(serializeHomeContentSnapshot(listOf(shelf))))
    }

    @Test
    fun emptyHome_isRecordedAsReported() {
        // A blank preference means Home never reported; an empty Home must not look like that.
        assertTrue(serializeHomeContentSnapshot(emptyList()).isNotBlank())
        assertTrue(deserializeHomeContentSnapshot(serializeHomeContentSnapshot(emptyList())).isEmpty())
    }

    @Test
    fun androidAutoOnlyLabels_doNotSuppressTheMatchingYouTubeShelf() {
        // Reserving a label deletes the shelf of that name from the feed. Reserving one that only
        // Android Auto renders removed it from both surfaces at once.
        val reserved = reservedHomeSectionTitles { res -> "string-$res" }
        val autoOnlyLabels =
            HomeSectionKeys.AUTO_ONLY
                .mapNotNull(::homeSectionTitleRes)
                .map { "string-$it".normalizedShelfTitle() }

        assertTrue(autoOnlyLabels.none { it in reserved })
    }

    private fun List<AutoCustomFolder>.childKeys(): List<String> =
        flatMap { folder ->
            folder.children.filterIsInstance<AutoFolderChild.Item>().map { it.key }
        }

    private fun item(
        id: String,
        key: String,
    ) = AutoFolderChild.Item(id = id, key = key)

    private fun topMix(
        id: String,
        title: String,
        vararg songIds: String,
    ) = LibraryTopMix(
        id = id,
        title = title,
        description = "",
        tracks =
            ImmutableList.copyOf(
                songIds.map { songId ->
                    MediaMetadata(id = songId, title = "Song $songId", artists = emptyList(), duration = 0)
                },
            ),
    )

    private fun playlistItem(
        id: String,
        title: String,
    ) = PlaylistItem(
        id = id,
        title = title,
        author = Artist(name = "Someone", id = null),
        songCountText = "12 songs",
        thumbnail = null,
        playEndpoint = null,
        shuffleEndpoint = null,
        radioEndpoint = null,
    )

    private fun uiState(accountPlaylists: List<PlaylistItem> = emptyList()) =
        HomeUiState(
            quickPicks = ImmutableList.of(),
            speedDialItems = ImmutableList.of(),
            forgottenFavorites = ImmutableList.of(),
            keepListening = ImmutableList.of(),
            similarRecommendations = ImmutableList.of(),
            accountPlaylists = ImmutableList.copyOf(accountPlaylists),
            homePage = null,
            remoteQuickPicks = null,
            selectedChip = null,
            accountName = "",
            accountImageUrl = null,
            quickPicksMode = QuickPicks.QUICK_PICKS,
            quickPicksDisplayMode = QuickPicksDisplayMode.CARD,
            showCategoryChips = false,
            showTonalBackdrop = false,
            isRefreshing = false,
            isLoadingMore = false,
        )

    private companion object {
        const val QUICK_PICKS_LABEL = "Quick picks"
    }
}
