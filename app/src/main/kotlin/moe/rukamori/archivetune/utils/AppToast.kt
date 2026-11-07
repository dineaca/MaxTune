/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes

/**
 * Shows toasts so they stay readable above the mini-player and the floating navigation bar.
 *
 * A platform text toast is always drawn near the bottom of the screen, which is exactly where the
 * mini-player sits, and since Android 11 [Toast.setGravity] is ignored for text toasts. While
 * MainActivity is in the foreground it reports the height of its bottom chrome through
 * [setBottomObstruction]; toasts are then drawn with their own view and offset above that chrome.
 * When nothing is reported (the player is expanded, or the activity is not visible) a plain
 * platform text toast is shown, as before.
 */
object AppToast {
    private const val TOAST_GAP_DP = 12f
    private const val DEFAULT_CONTAINER_COLOR = 0xFF323232.toInt()
    private const val DEFAULT_CONTENT_COLOR = Color.WHITE

    @Volatile
    private var bottomObstructionPx: Int = 0

    @Volatile
    private var containerColor: Int = DEFAULT_CONTAINER_COLOR

    @Volatile
    private var contentColor: Int = DEFAULT_CONTENT_COLOR

    /**
     * Records the height, in pixels and measured from the top of the system navigation bar, of the
     * app UI that covers the bottom of the screen (mini-player, floating navigation bar).
     */
    fun setBottomObstruction(heightPx: Int) {
        bottomObstructionPx = heightPx.coerceAtLeast(0)
    }

    /** Records the ARGB colors used for offset toasts, so they follow the app theme. */
    fun setColors(
        containerColor: Int,
        contentColor: Int,
    ) {
        this.containerColor = containerColor
        this.contentColor = contentColor
    }

    fun clearBottomObstruction() {
        bottomObstructionPx = 0
    }

    fun show(
        context: Context,
        text: CharSequence?,
        duration: Int = Toast.LENGTH_SHORT,
    ) {
        val obstructionPx = bottomObstructionPx
        if (obstructionPx <= 0 || text.isNullOrEmpty()) {
            Toast.makeText(context, text, duration).show()
            return
        }
        runCatching { buildOffsetToast(context, text, duration, obstructionPx).show() }
            .onFailure { Toast.makeText(context, text, duration).show() }
    }

    fun show(
        context: Context,
        @StringRes resId: Int,
        duration: Int = Toast.LENGTH_SHORT,
    ) {
        show(context, context.getText(resId), duration)
    }

    // Toast.view is deprecated, but custom-view toasts are still shown while the app is in the
    // foreground, which is the only time an obstruction is reported. They are the only toasts
    // whose gravity and offset are honoured, and they draw above dialogs and bottom sheets too.
    @Suppress("DEPRECATION")
    private fun buildOffsetToast(
        context: Context,
        text: CharSequence,
        duration: Int,
        obstructionPx: Int,
    ): Toast {
        val metrics = context.resources.displayMetrics

        fun dp(value: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, metrics).toInt()

        val messageView =
            TextView(context).apply {
                this.text = text
                setTextColor(contentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = metrics.widthPixels - dp(48f)
                setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(20f).toFloat()
                        setColor(containerColor)
                    }
            }

        return Toast(context).apply {
            this.duration = duration
            view = messageView
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, obstructionPx + dp(TOAST_GAP_DP))
        }
    }
}
