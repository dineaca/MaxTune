/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.rukamori.archivetune.errorlog.ErrorLogBuffer
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.*

data class LogEntry(
    val time: Long,
    val level: Int,
    val tag: String?,
    val message: String,
)

object GlobalLog {
    private const val MAX_ENTRIES = 500
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs = _logs.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    fun append(
        level: Int,
        tag: String?,
        message: String,
    ) {
        val entry = LogEntry(System.currentTimeMillis(), level, tag, message)
        val new = (_logs.value + entry).takeLast(MAX_ENTRIES)
        _logs.value = new
    }

    fun clear() {
        _logs.value = emptyList()
    }

    fun format(entry: LogEntry): String {
        val ts = timeFormat.format(Date(entry.time))
        val lvl =
            when (entry.level) {
                android.util.Log.VERBOSE -> "V"
                android.util.Log.DEBUG -> "D"
                android.util.Log.INFO -> "I"
                android.util.Log.WARN -> "W"
                android.util.Log.ERROR -> "E"
                else -> "?"
            }
        val tag = entry.tag ?: ""
        return "[$ts] $lvl/$tag: ${entry.message}"
    }
}

/** Timber Tree that forwards logs to GlobalLog */
class GlobalLogTree : Timber.DebugTree() {
    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        try {
            // Coroutine cancellation is normal flow control, not an error worth archiving.
            if (t is CancellationException) return
            // A host that cannot be resolved or reached means the device is offline (or the
            // network is down), not that the app failed. Every request made while offline used to
            // archive one such "error", burying real failures, so they are kept as warnings.
            val effectivePriority =
                if (priority >= android.util.Log.ERROR && t?.isConnectivityFailure() == true) {
                    android.util.Log.WARN
                } else {
                    priority
                }
            // Timber has already included the throwable's stack trace in message; appending `t`
            // again is what made every archived entry contain the same details twice.
            GlobalLog.append(effectivePriority, tag, message)
            ErrorLogBuffer.offer(effectivePriority, tag, message)
        } catch (_: Exception) {
            // swallow
        }
    }
}
