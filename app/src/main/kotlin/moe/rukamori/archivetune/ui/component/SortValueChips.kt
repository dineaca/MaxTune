/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.ListThumbnailSize
import moe.rukamori.archivetune.constants.StoredSongSortType
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongPlayedShare
import moe.rukamori.archivetune.db.entities.averagePlayedFraction
import moe.rukamori.archivetune.ui.utils.formatFileSize
import moe.rukamori.archivetune.utils.StoredSongSortKey
import moe.rukamori.archivetune.utils.labelRes
import moe.rukamori.archivetune.utils.makeTimeString
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Shows the value an item has for each level of the active sort chain, in chain order, so the
 * position of an item in a chained-sort list can be traced back to the criteria picked in
 * [SortChainHeader]. The primary level uses the same accent as its header chip, and each chip
 * carries the level's direction arrow. Name and artist are omitted: the item's title and
 * supporting line already show exactly the text those levels compare.
 *
 * [valueText] formats the item's value for one criterion.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SortValueChips(
    sortChain: List<StoredSongSortKey>,
    valueText: @Composable (StoredSongSortType) -> String,
    modifier: Modifier = Modifier,
) {
    val levels = sortChain.withIndex().filter { (_, key) -> key.type.hasVisibleSortValue() }
    if (levels.isEmpty()) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        levels.forEach { (index, key) ->
            val isPrimary = index == 0
            Surface(
                shape = MaterialTheme.shapes.small,
                color =
                    if (isPrimary) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                contentColor =
                    if (isPrimary) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_downward),
                        contentDescription =
                            stringResource(
                                if (key.descending) R.string.sort_order_descending else R.string.sort_order_ascending,
                            ),
                        modifier =
                            Modifier
                                .size(12.dp)
                                .rotate(if (key.descending) 0f else 180f),
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text =
                            stringResource(
                                R.string.sort_value_format,
                                stringResource(key.type.labelRes()),
                                valueText(key.type),
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Normal,
                        // Wraps instead of being cut off, so the whole value stays readable.
                        softWrap = true,
                    )
                }
            }
        }
    }
}

/**
 * [SortValueChips] for a song held on the device (cached or downloaded), showing the exact
 * values [moe.rukamori.archivetune.utils.sortedForStorage] compares. [playCounts] and
 * [playedShares] must be the same maps the list was sorted with.
 */
@Composable
fun SongSortValueChips(
    song: Song,
    sortChain: List<StoredSongSortKey>,
    playCounts: Map<String, Long>,
    playedShares: Map<String, SongPlayedShare>,
    modifier: Modifier = Modifier,
) {
    SortValueChips(
        sortChain = sortChain,
        valueText = { type -> song.sortValueText(type, playCounts, playedShares) },
        modifier = modifier,
    )
}

/**
 * Formats an average played share (0 to 1) as a whole percentage in the app's locale, e.g.
 * "75%", or "Unknown" when there is no recorded play ([fraction] null).
 */
@Composable
fun averagePlayedText(fraction: Double?): String {
    if (fraction == null) return stringResource(R.string.unknown)
    val locale = LocalConfiguration.current.locales[0]
    val percentFormat = remember(locale) { NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 0 } }
    return percentFormat.format(fraction)
}

/**
 * Start padding that lines [SongSortValueChips] placed below a [SongListItem] up with the song's
 * title: the row's 8.dp padding, the thumbnail with its 8.dp padding on both sides, and the
 * text column's 6.dp padding.
 */
val SongSortValueChipsStartPadding: Dp = 8.dp + 8.dp + ListThumbnailSize + 8.dp + 6.dp

/** Name and artist are already visible as the item's title and supporting line. */
private fun StoredSongSortType.hasVisibleSortValue(): Boolean =
    this != StoredSongSortType.NAME && this != StoredSongSortType.ARTIST

@Composable
private fun Song.sortValueText(
    type: StoredSongSortType,
    playCounts: Map<String, Long>,
    playedShares: Map<String, SongPlayedShare>,
): String {
    val dateFormatter = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT) }
    return when (type) {
        StoredSongSortType.DATE_ADDED ->
            song.dateDownload?.let(dateFormatter::format) ?: stringResource(R.string.unknown)

        StoredSongSortType.NAME -> song.title
        StoredSongSortType.ARTIST -> artists.joinToString { artist -> artist.name }
        StoredSongSortType.PLAY_COUNT -> {
            val playCount = playCounts[id] ?: 0L
            pluralStringResource(
                R.plurals.n_time,
                playCount.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                playCount,
            )
        }

        StoredSongSortType.PLAY_TIME -> makeTimeString(song.totalPlayTime)
        StoredSongSortType.AVERAGE_PLAYED -> averagePlayedText(playedShares[id].averagePlayedFraction())
        StoredSongSortType.SIZE ->
            format?.contentLength?.takeIf { it > 0L }?.let(::formatFileSize) ?: stringResource(R.string.unknown)

        StoredSongSortType.DURATION -> makeTimeString(song.duration * 1_000L)
        StoredSongSortType.BITRATE ->
            format?.bitrate?.takeIf { it > 0 }?.let { bitrate -> "${bitrate / 1000} kbps" }
                ?: stringResource(R.string.unknown)
    }
}
