/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsPropertyKey
import kotlinx.coroutines.delay
import moe.rukamori.archivetune.LocalAnimationsDisabled

/**
 * Lets something outside a preference row ask it to draw attention to itself, e.g. the settings
 * search after it opened the screen hosting the setting the user picked.
 *
 * Each row publishes its handle in the semantics tree under [PreferenceHighlightKey], so whoever
 * found the row's title there can reach the row without knowing anything else about it.
 */
@Stable
class PreferenceHighlightHandle {
    internal var requests by mutableIntStateOf(0)
        private set

    /** Blinks the row a few times. */
    fun blink() {
        requests++
    }
}

/** Semantics property under which a preference row exposes its [PreferenceHighlightHandle]. */
val PreferenceHighlightKey = SemanticsPropertyKey<PreferenceHighlightHandle>("PreferenceHighlight")

/** Strongest alpha of the highlight drawn over the row. */
const val PreferenceHighlightPeakAlpha = 0.24f

private const val BlinkCount = 3
private const val BlinkInMs = 220
private const val BlinkOutMs = 320
private const val StaticHighlightMs = 1200L

/**
 * Alpha, from 0 to [PreferenceHighlightPeakAlpha], of the highlight [handle] currently asks for.
 * Blinks [BlinkCount] times per request; with animations disabled it is shown steadily instead.
 */
@Composable
fun rememberPreferenceHighlightAlpha(handle: PreferenceHighlightHandle): State<Float> {
    val alpha = remember { Animatable(0f) }
    val animationsDisabled = LocalAnimationsDisabled.current
    val requests = handle.requests
    LaunchedEffect(handle, requests) {
        if (requests == 0) return@LaunchedEffect
        if (animationsDisabled) {
            alpha.snapTo(PreferenceHighlightPeakAlpha)
            delay(StaticHighlightMs)
            alpha.snapTo(0f)
            return@LaunchedEffect
        }
        alpha.snapTo(0f)
        repeat(BlinkCount) {
            alpha.animateTo(PreferenceHighlightPeakAlpha, tween(BlinkInMs))
            alpha.animateTo(0f, tween(BlinkOutMs))
        }
    }
    return alpha.asState()
}
