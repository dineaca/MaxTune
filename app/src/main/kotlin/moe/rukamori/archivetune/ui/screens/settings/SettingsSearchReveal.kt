/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.animation.ValueAnimator
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.animation.doOnEnd
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.ui.component.PreferenceHighlightHandle
import moe.rukamori.archivetune.ui.component.PreferenceHighlightKey
import moe.rukamori.archivetune.ui.component.PreferenceHighlightPeakAlpha
import timber.log.Timber
import kotlin.math.roundToInt

/** How long the opened screen may take to finish its enter transition. */
private const val ResumeTimeoutMs = 3_000L

/** Passes spent waiting for the screen's content before paging through a lazy list. */
private const val SettleScanPasses = 6

/** Upper bound of scans, so a setting that is not on screen (e.g. hidden) ends the search. */
private const val MaxScanPasses = 40

/** Share of the viewport scrolled per page while looking for a row a lazy list has not composed. */
private const val PageFraction = 0.8f

/** Bottom share of the viewport treated as covered (mini player, navigation bar). */
private const val BottomObstructionFraction = 0.2f

/** Wait after a non-suspending scroll action, which only starts its animation. */
private const val ScrollSettleMs = 450L

/** Duration of the fallback overlay blink drawn over rows that are not preference entries. */
private const val OverlayBlinkMs = 1_600L
private const val OverlayBlinkCount = 3

/**
 * After the settings search navigated to the screen hosting a setting, scrolls that setting's row
 * into view and blinks it.
 *
 * The row is found by its [title] in the semantics tree of [view]'s composition, the same tree
 * accessibility services read, so no settings screen needs to know about the search. Rows built on
 * PreferenceEntry blink themselves through their [PreferenceHighlightHandle]; any other row gets a
 * short overlay blink drawn over it. Nothing happens when the row cannot be found, e.g. because the
 * setting is only shown while another one is on.
 *
 * Call right after `navigate`, while the new destination is the current back stack entry.
 */
internal fun NavController.revealSettingAfterNavigation(
    view: View,
    title: String,
    highlightColor: Int,
    animationsDisabled: Boolean,
) {
    val root = view as? RootForTest ?: return
    val entry = currentBackStackEntry ?: return
    val target = title.normalizedSettingTitle().takeIf(String::isNotEmpty) ?: return
    // The destination's own scope: the search ends when the user leaves the screen. The UI
    // dispatcher brings the frame clock that the scroll animations need.
    entry.lifecycleScope.launch(AndroidUiDispatcher.Main) {
        try {
            withTimeoutOrNull(ResumeTimeoutMs) {
                entry.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            } ?: return@launch
            revealSetting(root, view, target, highlightColor, animationsDisabled)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // A presentation nicety: never let it take the settings screen down.
            Timber.w(error, "Revealing the searched setting failed")
        }
    }
}

private suspend fun revealSetting(
    root: RootForTest,
    view: View,
    target: String,
    highlightColor: Int,
    animationsDisabled: Boolean,
) {
    for (pass in 0 until MaxScanPasses) {
        awaitFrames(2)
        val scan = SettingScan(target).apply { visit(root.semanticsOwner.unmergedRootSemanticsNode) }
        val match = scan.bestMatch()
        if (match != null) {
            match.scroller?.let { scroller -> scroller.scrollIntoView(match.rowNode) }
            awaitFrames(2)
            val handle = match.highlight
            if (handle != null) {
                handle.blink()
            } else {
                view.blinkOverlay(match.rowNode.boundsInRoot, highlightColor, animationsDisabled)
            }
            return
        }
        // Give the screen a moment to compose and load its preferences before paging.
        if (pass < SettleScanPasses) continue
        // A lazy list only composes the rows near its viewport: page forward until the row
        // appears or the end of the list is reached.
        val scroller = scan.mainScroller ?: return
        if (!scroller.pageForward()) return
    }
}

private class SettingMatch(
    /** The node to scroll into view and to blink: the whole row when known, else the title. */
    val rowNode: SemanticsNode,
    val highlight: PreferenceHighlightHandle?,
    val scroller: SemanticsNode?,
)

private class SettingScan(
    private val target: String,
) {
    private val matches = mutableListOf<SettingMatch>()

    /** The largest vertically scrollable container on screen: the settings screen's list. */
    var mainScroller: SemanticsNode? = null
        private set
    private var mainScrollerArea = 0f

    fun visit(
        node: SemanticsNode,
        highlightNode: SemanticsNode? = null,
        highlight: PreferenceHighlightHandle? = null,
        mergingAncestor: SemanticsNode? = null,
        scroller: SemanticsNode? = null,
    ) {
        if (!node.layoutInfo.isPlaced) return
        val config = node.config

        val ownHighlight = config.getOrNull(PreferenceHighlightKey)
        val nodeHighlightNode = if (ownHighlight != null) node else highlightNode
        val nodeHighlight = ownHighlight ?: highlight
        val nodeMergingAncestor = if (config.isMergingSemanticsOfDescendants) node else mergingAncestor
        val isScroller =
            SemanticsProperties.VerticalScrollAxisRange in config &&
                (SemanticsActions.ScrollByOffset in config || SemanticsActions.ScrollBy in config)
        val nodeScroller = if (isScroller) node else scroller
        if (isScroller) {
            val bounds = node.boundsInRoot
            val area = bounds.width * bounds.height
            if (area > mainScrollerArea) {
                mainScroller = node
                mainScrollerArea = area
            }
        }

        val texts = config.getOrNull(SemanticsProperties.Text)
        if (texts != null && texts.any { it.text.normalizedSettingTitle() == target }) {
            matches +=
                SettingMatch(
                    rowNode = nodeHighlightNode ?: nodeMergingAncestor ?: node,
                    highlight = nodeHighlight,
                    scroller = nodeScroller,
                )
        }

        node.children.forEach { child ->
            visit(child, nodeHighlightNode, nodeHighlight, nodeMergingAncestor, nodeScroller)
        }
    }

    /** Prefers a preference row inside the screen's list over the same text anywhere else. */
    fun bestMatch(): SettingMatch? =
        matches.firstOrNull { it.highlight != null && it.scroller != null }
            ?: matches.firstOrNull { it.scroller != null }
            ?: matches.firstOrNull()
}

/** Scrolls [node] to the middle of this container, unless it is already fully visible. */
private suspend fun SemanticsNode.scrollIntoView(node: SemanticsNode) {
    val viewport = boundsInRoot
    if (viewport.height <= 0f) return
    val top = node.positionInRoot.y
    val bottom = top + node.size.height
    val visibleBottom = viewport.bottom - viewport.height * BottomObstructionFraction
    if (top >= viewport.top && bottom <= visibleBottom) return
    scrollVerticallyBy((top + bottom) / 2f - viewport.center.y)
}

/** Scrolls this container forward by most of a page; false once it is at its end. */
private suspend fun SemanticsNode.pageForward(): Boolean {
    val range = config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: return false
    if (range.value() >= range.maxValue() - 1f) return false
    val page = boundsInRoot.height * PageFraction
    if (page <= 0f) return false
    return scrollVerticallyBy(page)
}

/** Positive [dy] reveals content further down, like the accessibility scroll actions. */
private suspend fun SemanticsNode.scrollVerticallyBy(dy: Float): Boolean {
    config.getOrNull(SemanticsActions.ScrollByOffset)?.let { scrollByOffset ->
        scrollByOffset(Offset(0f, dy))
        return true
    }
    val scrollBy = config.getOrNull(SemanticsActions.ScrollBy)?.action ?: return false
    if (!scrollBy(0f, dy)) return false
    delay(ScrollSettleMs)
    return true
}

private suspend fun awaitFrames(count: Int) {
    repeat(count) { withFrameNanos { } }
}

/** Blinks a rounded highlight over [bounds] (in the composition's coordinates) of this view. */
private fun View.blinkOverlay(
    bounds: Rect,
    color: Int,
    animationsDisabled: Boolean,
) {
    if (bounds.isEmpty) return
    val peak = (PreferenceHighlightPeakAlpha * 255).roundToInt()
    val drawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 16f * resources.displayMetrics.density
            setColor(color)
            setBounds(
                bounds.left.roundToInt(),
                bounds.top.roundToInt(),
                bounds.right.roundToInt(),
                bounds.bottom.roundToInt(),
            )
            alpha = 0
        }
    overlay.add(drawable)
    val keyframes =
        if (animationsDisabled) {
            intArrayOf(peak, peak)
        } else {
            IntArray(OverlayBlinkCount * 2 + 1) { index -> if (index % 2 == 0) 0 else peak }
        }
    ValueAnimator.ofInt(*keyframes).apply {
        duration = OverlayBlinkMs
        addUpdateListener { animator ->
            drawable.alpha = animator.animatedValue as Int
            invalidate()
        }
        doOnEnd { overlay.remove(drawable) }
        start()
    }
}

/** Case- and whitespace-insensitive form of a setting title, for matching on-screen text. */
private fun String.normalizedSettingTitle(): String =
    trim()
        .replace(Regex("\\s+"), " ")
        .lowercase()
