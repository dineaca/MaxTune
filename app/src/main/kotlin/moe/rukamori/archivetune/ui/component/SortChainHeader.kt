/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.StoredSongSortType
import moe.rukamori.archivetune.utils.StoredSongSortKey
import moe.rukamori.archivetune.utils.defaultDescending
import moe.rukamori.archivetune.utils.labelRes

/**
 * Edits a chained sort: each chip is one level (criterion + direction), applied in order, so
 * later levels only break ties left by earlier ones. "Then by" appends another level.
 */
@Composable
fun SortChainHeader(
    chain: List<StoredSongSortKey>,
    onChainChange: (List<StoredSongSortKey>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chain.forEachIndexed { index, key ->
            val usedByOtherLevels =
                chain.filterIndexed { otherIndex, _ -> otherIndex != index }.mapTo(mutableSetOf()) { it.type }
            SortLevelChip(
                key = key,
                position = if (chain.size > 1) index + 1 else null,
                isPrimary = index == 0,
                selectableTypes = StoredSongSortType.entries.filterNot { it in usedByOtherLevels },
                onTypeChange = { type ->
                    onChainChange(
                        chain.mapIndexed { levelIndex, level ->
                            if (levelIndex == index) StoredSongSortKey(type, type.defaultDescending()) else level
                        },
                    )
                },
                onToggleDirection = {
                    onChainChange(
                        chain.mapIndexed { levelIndex, level ->
                            if (levelIndex == index) level.copy(descending = !level.descending) else level
                        },
                    )
                },
                onRemove =
                    if (chain.size > 1) {
                        { onChainChange(chain.filterIndexed { levelIndex, _ -> levelIndex != index }) }
                    } else {
                        null
                    },
            )
        }

        val unusedTypes = StoredSongSortType.entries.filterNot { type -> chain.any { it.type == type } }
        if (unusedTypes.isNotEmpty()) {
            AddSortLevelChip(
                types = unusedTypes,
                onAdd = { type -> onChainChange(chain + StoredSongSortKey(type, type.defaultDescending())) },
            )
        }
    }
}

@Composable
private fun SortLevelChip(
    key: StoredSongSortKey,
    position: Int?,
    isPrimary: Boolean,
    selectableTypes: List<StoredSongSortType>,
    onTypeChange: (StoredSongSortType) -> Unit,
    onToggleDirection: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val label = stringResource(key.type.labelRes())

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color =
            if (isPrimary) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        contentColor =
            if (isPrimary) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                Text(
                    text = if (position != null) "$position. $label" else label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .clip(MaterialTheme.shapes.extraLarge)
                            .clickable { menuExpanded = true }
                            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.widthIn(min = 172.dp),
                ) {
                    selectableTypes.forEach { type ->
                        DropdownMenuItem(
                            text = { Text(stringResource(type.labelRes())) },
                            trailingIcon = {
                                Icon(
                                    painter =
                                        painterResource(
                                            if (type == key.type) {
                                                R.drawable.radio_button_checked
                                            } else {
                                                R.drawable.radio_button_unchecked
                                            },
                                        ),
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                if (type != key.type) onTypeChange(type)
                            },
                        )
                    }
                }
            }
            IconButton(onClick = onToggleDirection, modifier = Modifier.size(36.dp)) {
                Icon(
                    painter = painterResource(R.drawable.arrow_downward),
                    contentDescription =
                        stringResource(
                            if (key.descending) R.string.sort_order_descending else R.string.sort_order_ascending,
                        ),
                    modifier =
                        Modifier
                            .size(18.dp)
                            .rotate(if (key.descending) 0f else 180f),
                )
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.close),
                        contentDescription = stringResource(R.string.sort_remove_level),
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Box(Modifier.size(width = 8.dp, height = 36.dp))
            }
        }
    }
}

@Composable
private fun AddSortLevelChip(
    types: List<StoredSongSortType>,
    onAdd: (StoredSongSortType) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { menuExpanded = true },
            label = { Text(stringResource(R.string.sort_then_by)) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.add),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
        )
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier.widthIn(min = 172.dp),
        ) {
            types.forEach { type ->
                DropdownMenuItem(
                    text = { Text(stringResource(type.labelRes())) },
                    onClick = {
                        menuExpanded = false
                        onAdd(type)
                    },
                )
            }
        }
    }
}
