/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp

val LocalMenuState = compositionLocalOf { MenuState() }

class MenuReturnPoint internal constructor(
    internal val backStackEntryId: String,
    internal val content: @Composable ColumnScope.() -> Unit,
    internal val listState: LazyListState,
    internal val isFullyExpanded: Boolean,
    internal val canReopen: () -> Boolean,
)

@Stable
class MenuState(
    isVisible: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    var isVisible by mutableStateOf(isVisible)
    var content by mutableStateOf(content)
    internal var dialogContent by mutableStateOf<(@Composable () -> Unit)?>(null)
        private set

    var listState by mutableStateOf(LazyListState())
        private set
    internal var opensFullyExpanded by mutableStateOf(false)
        private set
    internal var isFullyExpanded = false
    private val returnPoints = mutableListOf<MenuReturnPoint>()

    @OptIn(ExperimentalMaterial3Api::class)
    fun show(content: @Composable ColumnScope.() -> Unit) {
        if (!isVisible) opensFullyExpanded = false
        listState = LazyListState()
        dialogContent = null
        isVisible = true
        this.content = content
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun dismiss() {
        isVisible = false
    }

    fun showDialog(content: @Composable () -> Unit) {
        isVisible = false
        dialogContent = content
    }

    fun dismissDialog() {
        dialogContent = null
    }

    fun saveReturnPoint(
        backStackEntryId: String,
        canReopen: () -> Boolean = { true },
    ) {
        if (!isVisible) return
        returnPoints +=
            MenuReturnPoint(
                backStackEntryId = backStackEntryId,
                content = content,
                listState = listState,
                isFullyExpanded = isFullyExpanded,
                canReopen = canReopen,
            )
    }

    fun takeReturnPoint(backStackEntryId: String): MenuReturnPoint? {
        val returnPoint = returnPoints.lastOrNull { it.backStackEntryId == backStackEntryId } ?: return null
        val firstIndex = returnPoints.indexOfFirst { it.backStackEntryId == backStackEntryId }
        returnPoints.subList(firstIndex, returnPoints.size).clear()
        return returnPoint
    }

    fun reopen(returnPoint: MenuReturnPoint) {
        if (!returnPoint.canReopen()) return
        opensFullyExpanded = returnPoint.isFullyExpanded
        listState = returnPoint.listState
        dialogContent = null
        content = returnPoint.content
        isVisible = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheetMenu(
    modifier: Modifier = Modifier,
    state: MenuState,
    background: Color = MaterialTheme.colorScheme.surface,
) {
    val focusManager = LocalFocusManager.current

    state.dialogContent?.invoke()

    if (state.isVisible) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = state.opensFullyExpanded)

        LaunchedEffect(state, sheetState) {
            snapshotFlow { sheetState.currentValue }.collect { value ->
                state.isFullyExpanded = value == SheetValue.Expanded
            }
        }

        ModalBottomSheet(
            sheetState = sheetState,
            onDismissRequest = {
                focusManager.clearFocus()
                state.isVisible = false
            },
            containerColor = background,
            contentColor = MaterialTheme.colorScheme.onSurface,
            dragHandle = {
                Box(
                    modifier =
                        Modifier
                            .padding(vertical = 12.dp)
                            .size(width = 40.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                )
            },
            modifier = modifier.fillMaxHeight(),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
            ) {
                state.content(this)
            }
        }
    }
}
