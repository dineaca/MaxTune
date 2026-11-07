/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets

/**
 * A [SnackbarHost] that keeps its snackbars above the mini-player and the floating navigation bar,
 * which are drawn over every screen's bottom edge.
 *
 * @param alreadyAppliedInsets insets the parent already offsets the host by, such as a `Scaffold`'s
 * `contentWindowInsets`, so that they are not counted twice.
 */
@Composable
fun PlayerAwareSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    alreadyAppliedInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
) {
    SnackbarHost(
        hostState = hostState,
        modifier =
            modifier.windowInsetsPadding(
                LocalPlayerAwareWindowInsets.current
                    .only(WindowInsetsSides.Bottom)
                    .exclude(alreadyAppliedInsets),
            ),
    )
}
