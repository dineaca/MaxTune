/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.content.res.Configuration
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.util.Locale

private const val APP_PACKAGE_PREFIX = "moe.rukamori.archivetune"

/**
 * Routes a caught exception through Timber so it reaches the in-app Debug Logs and the error
 * archive. Printing the stack trace alone left every one of these call sites invisible to both.
 */
fun reportException(throwable: Throwable) {
    // Normal coroutine cancellation is not an error; logging it as one fills the error archive
    // with noise and makes real failures harder to spot.
    if (throwable is CancellationException) return
    Timber.tag(throwable.originTag()).e(throwable, "Reported exception")
}

/**
 * True when [this] or one of its causes means the device could not reach the network at all: the
 * host name did not resolve or no connection could be opened. These are expected while offline and
 * are not app failures, so they are kept out of the error archive.
 */
fun Throwable.isConnectivityFailure(): Boolean =
    generateSequence(this) { it.cause }
        .take(16)
        .any { cause ->
            cause is java.net.UnknownHostException ||
                cause is java.net.ConnectException ||
                cause is java.net.NoRouteToHostException
        }

/**
 * Names the reporting site from the first app frame in the stack, because that tag is what the
 * error archive classifies the entry by.
 */
private fun Throwable.originTag(): String {
    val frame =
        stackTrace.firstOrNull { element ->
            element.className.startsWith(APP_PACKAGE_PREFIX) &&
                !element.className.startsWith("$APP_PACKAGE_PREFIX.utils.UtilsKt")
        } ?: return javaClass.simpleName.ifBlank { "ReportedException" }
    return frame.className.substringAfterLast('.').substringBefore('$').ifBlank { "ReportedException" }
}

@Suppress("DEPRECATION")
fun setAppLocale(
    context: Context,
    locale: Locale,
) {
    val config = Configuration(context.resources.configuration)
    config.setLocale(locale)
    context.resources.updateConfiguration(config, context.resources.displayMetrics)
}
