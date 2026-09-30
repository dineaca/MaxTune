/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

import android.util.Log
import moe.rukamori.archivetune.appVersionLabel

/**
 * Lock-free hand-off between the logging tree and [ErrorLogRecorder].
 *
 * Logging must never block or fail, so entries are buffered in memory and the oldest records are
 * dropped once the buffer is full.
 */
object ErrorLogBuffer {
    private const val MAX_BUFFERED_ENTRIES = 512

    private val lock = Any()
    private val entries = ArrayDeque<ErrorLogEntry>(MAX_BUFFERED_ENTRIES)

    fun offer(
        priority: Int,
        tag: String?,
        message: String,
    ) {
        // Only failures are archived; warnings would bury real errors in noise.
        if (priority < Log.ERROR) return
        if (message.isBlank()) return

        val entry =
            ErrorLogEntry(
                timeMillis = System.currentTimeMillis(),
                level = priority,
                tag = tag,
                message = message,
                type = ErrorType.classify(tag, message),
                appVersion = appVersionLabel.takeIf(String::isNotBlank),
            )
        synchronized(lock) {
            if (entries.size >= MAX_BUFFERED_ENTRIES) {
                entries.removeFirstOrNull()
            }
            entries.addLast(entry)
        }
    }

    fun drain(): List<ErrorLogEntry> =
        synchronized(lock) {
            if (entries.isEmpty()) {
                emptyList()
            } else {
                val drained = entries.toList()
                entries.clear()
                drained
            }
        }

    fun restore(entriesToRestore: List<ErrorLogEntry>) {
        if (entriesToRestore.isEmpty()) return
        synchronized(lock) {
            entriesToRestore.asReversed().forEach { entry ->
                if (entries.size >= MAX_BUFFERED_ENTRIES) entries.removeLastOrNull()
                entries.addFirst(entry)
            }
        }
    }
}
