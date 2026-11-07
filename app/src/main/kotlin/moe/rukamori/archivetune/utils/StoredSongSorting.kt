/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.datastore.preferences.core.Preferences
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.StoredSongSortType
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongPlayedShare
import moe.rukamori.archivetune.db.entities.averagePlayedFraction
import java.time.LocalDateTime

/** One level of a chained sort: the criterion and its direction. */
@Immutable
data class StoredSongSortKey(
    val type: StoredSongSortType,
    val descending: Boolean,
)

/** Newest first, matching the order these lists had before sorting was configurable. */
val DefaultStoredSongSortChain: List<StoredSongSortKey> =
    listOf(StoredSongSortKey(StoredSongSortType.DATE_ADDED, descending = true))

@StringRes
fun StoredSongSortType.labelRes(): Int =
    when (this) {
        StoredSongSortType.DATE_ADDED -> R.string.sort_by_create_date
        StoredSongSortType.NAME -> R.string.sort_by_name
        StoredSongSortType.ARTIST -> R.string.sort_by_artist
        StoredSongSortType.PLAY_COUNT -> R.string.sort_by_play_count
        StoredSongSortType.PLAY_TIME -> R.string.sort_by_play_time
        StoredSongSortType.AVERAGE_PLAYED -> R.string.sort_by_average_played
        StoredSongSortType.SIZE -> R.string.sort_by_size
        StoredSongSortType.DURATION -> R.string.sort_by_duration
        StoredSongSortType.BITRATE -> R.string.sort_by_bitrate
    }

/** Text criteria read naturally A→Z; numeric and date criteria are most useful largest first. */
fun StoredSongSortType.defaultDescending(): Boolean =
    when (this) {
        StoredSongSortType.NAME, StoredSongSortType.ARTIST -> false
        else -> true
    }

/** Serialises a chain as `TYPE:asc|desc` levels joined by commas. */
fun List<StoredSongSortKey>.serializeSortChain(): String =
    joinToString(",") { key -> "${key.type.name}:${if (key.descending) "desc" else "asc"}" }

/**
 * Parses a chain written by [serializeSortChain]. Unknown or repeated criteria are skipped,
 * and an empty or unreadable value falls back to [DefaultStoredSongSortChain].
 */
fun String?.toStoredSongSortChain(): List<StoredSongSortKey> {
    if (isNullOrBlank()) return DefaultStoredSongSortChain
    val chain =
        split(',')
            .mapNotNull { level ->
                val type =
                    runCatching { StoredSongSortType.valueOf(level.substringBefore(':').trim()) }
                        .getOrNull()
                        ?: return@mapNotNull null
                StoredSongSortKey(type, descending = level.substringAfter(':', "desc").trim() != "asc")
            }.distinctBy { it.type }
    return chain.ifEmpty { DefaultStoredSongSortChain }
}

/**
 * Builds one comparator from a sort chain: each level only decides between items the
 * previous levels consider equal. [tieBreak] runs last so the order stays stable while the
 * underlying list refreshes.
 */
fun <T> List<StoredSongSortKey>.toComparator(
    criterion: (StoredSongSortType) -> Comparator<T>,
    tieBreak: Comparator<T>,
): Comparator<T> {
    val levels =
        map { key ->
            val comparator = criterion(key.type)
            if (key.descending) comparator.reversed() else comparator
        }
    return (levels + tieBreak).reduce { chained, next -> chained.then(next) }
}

/** The persisted sort chain for [key] and a setter that stores a new chain. */
@Composable
fun rememberStoredSongSortChain(
    key: Preferences.Key<String>,
): Pair<List<StoredSongSortKey>, (List<StoredSongSortKey>) -> Unit> {
    val (serialized, onSerializedChange) = rememberPreference(key, "")
    val chain = remember(serialized) { serialized.toStoredSongSortChain() }
    return chain to { newChain -> onSerializedChange(newChain.serializeSortChain()) }
}

/**
 * Value [StoredSongSortType.AVERAGE_PLAYED] compares when an item has no recorded play: below
 * every real share (0 to 1), so unplayed items sit after played ones in descending order.
 */
const val NotPlayedSortValue: Double = -1.0

/**
 * Sorts songs held on the device by the given chain of criteria. [playCounts] and
 * [playedShares] are keyed by song id; songs missing from them count as never played.
 */
fun List<Song>.sortedForStorage(
    chain: List<StoredSongSortKey>,
    playCounts: Map<String, Long>,
    playedShares: Map<String, SongPlayedShare>,
): List<Song> {
    val comparator =
        chain.toComparator(
            criterion = { type -> songComparator(type, playCounts, playedShares) },
            tieBreak = compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.song.title },
        )
    return sortedWith(comparator)
}

private fun songComparator(
    type: StoredSongSortType,
    playCounts: Map<String, Long>,
    playedShares: Map<String, SongPlayedShare>,
): Comparator<Song> =
    when (type) {
        StoredSongSortType.DATE_ADDED -> compareBy<Song> { it.song.dateDownload ?: LocalDateTime.MIN }
        StoredSongSortType.NAME -> compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.song.title }
        StoredSongSortType.ARTIST ->
            compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { song ->
                song.artists.joinToString { artist -> artist.name }
            }
        StoredSongSortType.PLAY_COUNT -> compareBy<Song> { playCounts[it.id] ?: 0L }
        StoredSongSortType.PLAY_TIME -> compareBy<Song> { it.song.totalPlayTime }
        StoredSongSortType.AVERAGE_PLAYED ->
            compareBy<Song> { playedShares[it.id].averagePlayedFraction() ?: NotPlayedSortValue }
        StoredSongSortType.SIZE -> compareBy<Song> { it.format?.contentLength ?: 0L }
        StoredSongSortType.DURATION -> compareBy<Song> { it.song.duration }
        StoredSongSortType.BITRATE -> compareBy<Song> { it.format?.bitrate ?: 0 }
    }
