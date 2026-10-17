/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.appVersionLabel
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Periodically moves buffered log records into the persistent error log database. */
@Singleton
class ErrorLogRecorder
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val repository: ErrorLogArchiveRepository,
    ) {
        private val started = AtomicBoolean(false)

        fun start(scope: CoroutineScope) {
            if (!started.compareAndSet(false, true)) return
            scope.launch(Dispatchers.IO) {
                runCatching { repository.ingestPendingCrashes() }
                runCatching { recordPreviousProcessExits() }
                // Exporting on day change keeps a long running session from holding a completed day
                // in the database until the next launch.
                var lastSeenDay = LocalDate.now()
                while (isActive) {
                    runCatching { repository.append(ErrorLogBuffer.drain()) }
                    val today = LocalDate.now()
                    if (today != lastSeenDay) {
                        lastSeenDay = today
                        runCatching { repository.exportStoredLogs() }
                    }
                    delay(FLUSH_INTERVAL_MILLIS)
                }
            }
        }

        /** Persists a fatal error synchronously because the process is about to be terminated. */
        fun recordCrash(
            throwable: Throwable,
            threadName: String,
        ) {
            runCatching {
                val buffered = ErrorLogBuffer.drain()
                val staged = buffered.all(repository::appendCrashBlocking)
                if (!staged) {
                    ErrorLogBuffer.restore(buffered)
                    return@runCatching
                }
                repository.appendCrashBlocking(
                    ErrorLogEntry(
                        timeMillis = System.currentTimeMillis(),
                        level = Log.ASSERT,
                        tag = "UncaughtException",
                        message = "Crash on thread $threadName\n${Log.getStackTraceString(throwable)}",
                        type = ErrorType.CRASH,
                        appVersion = appVersionLabel.takeIf(String::isNotBlank),
                    ),
                )
            }
        }

        /**
         * Archives how earlier processes of the app ended when the ending was abnormal.
         *
         * The uncaught exception handler only sees Java exceptions. A process killed for not
         * responding (ANR), by a native crash, or by the system for its memory or resource use dies
         * without running it, so those endings are read back from the platform on the next start.
         */
        private suspend fun recordPreviousProcessExits() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val preferences = context.getSharedPreferences(EXIT_PREFERENCES_NAME, Context.MODE_PRIVATE)
            // Native crashes used to be archived without their backtrace. Those the platform still
            // holds are archived once more, now with it; endings with nothing new are not repeated.
            val archivedWithoutDetails = preferences.getLong(KEY_LAST_EXIT_TIMESTAMP, 0L)
            val lastRecorded = preferences.getLong(KEY_LAST_DETAILED_EXIT_TIMESTAMP, 0L)
            val exits =
                context
                    .getSystemService(ActivityManager::class.java)
                    ?.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXIT_REASONS)
                    .orEmpty()
                    .filter { exit -> exit.timestamp > lastRecorded }
            if (exits.isEmpty()) return
            val newest = exits.maxOf { it.timestamp }
            preferences
                .edit()
                .putLong(KEY_LAST_EXIT_TIMESTAMP, newest)
                .putLong(KEY_LAST_DETAILED_EXIT_TIMESTAMP, newest)
                .apply()
            val entries =
                exits
                    .filter { exit -> exit.reason in ABNORMAL_EXIT_REASONS }
                    .filterNot { exit -> exit.isRoutineLowMemoryKill() }
                    .sortedBy { exit -> exit.timestamp }
                    .mapNotNull { exit ->
                        val details = exit.readDetails()
                        if (exit.timestamp <= archivedWithoutDetails && details == null) {
                            null
                        } else {
                            exit.toErrorLogEntry(details)
                        }
                    }
            repository.append(entries)
        }

        /**
         * A low-memory kill the system makes as part of normal process management: the app was
         * cached in the background (nothing playing, no visible UI), or the process was a helper such
         * as the WebView sandbox rather than the app itself. Neither is a failure the app can act on.
         * A kill of the app's own process while it was in use (e.g. playing in the foreground
         * service) is still archived.
         */
        @RequiresApi(Build.VERSION_CODES.R)
        private fun ApplicationExitInfo.isRoutineLowMemoryKill(): Boolean =
            reason == ApplicationExitInfo.REASON_LOW_MEMORY &&
                (processName != context.packageName ||
                    importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED)

        /**
         * What the platform kept about the ending: the start of the ANR trace, or, from Android 12,
         * the decoded tombstone of a native crash (signal, cause, crashing thread's backtrace, last logs).
         */
        @RequiresApi(Build.VERSION_CODES.R)
        private fun ApplicationExitInfo.readDetails(): String? =
            when (reason) {
                ApplicationExitInfo.REASON_ANR -> readTraceExcerpt()
                ApplicationExitInfo.REASON_CRASH_NATIVE ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        readTrace(MAX_TOMBSTONE_BYTES)?.let(NativeCrashReport::format)
                    } else {
                        null
                    }
                else -> null
            }

        @RequiresApi(Build.VERSION_CODES.R)
        private fun ApplicationExitInfo.toErrorLogEntry(details: String?): ErrorLogEntry {
            val message =
                buildString {
                    append("Process ").append(processName).append(" ended: ").append(reasonName(reason))
                    append(" (status=").append(status)
                    append(", importance=").append(importance)
                    append(", pss=").append(pss).append(" kB")
                    append(", rss=").append(rss).append(" kB)")
                    description?.takeIf(String::isNotBlank)?.let { append('\n').append(it) }
                    details?.let { append('\n').append(it) }
                }
            return ErrorLogEntry(
                timeMillis = timestamp,
                level = Log.ASSERT,
                tag = PROCESS_EXIT_TAG,
                message = message,
                type = ErrorType.CRASH,
                appVersion = appVersionLabel.takeIf(String::isNotBlank),
            )
        }

        /** The start of a plain-text ANR trace; it opens with the main thread, the part that explains the freeze. */
        @RequiresApi(Build.VERSION_CODES.R)
        private fun ApplicationExitInfo.readTraceExcerpt(): String? =
            readTrace(MAX_TRACE_BYTES)
                ?.let { bytes -> String(bytes, Charsets.UTF_8) }
                ?.takeIf(String::isNotBlank)

        /** Reads at most [maxBytes] of the trace the platform kept, or null when there is none. */
        @RequiresApi(Build.VERSION_CODES.R)
        private fun ApplicationExitInfo.readTrace(maxBytes: Int): ByteArray? =
            runCatching {
                traceInputStream?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(16 * 1024)
                    while (output.size() < maxBytes) {
                        val read = input.read(chunk, 0, minOf(chunk.size, maxBytes - output.size()))
                        if (read <= 0) break
                        output.write(chunk, 0, read)
                    }
                    output.toByteArray()
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }

        private fun reasonName(reason: Int): String =
            when (reason) {
                ApplicationExitInfo.REASON_ANR -> "ANR (not responding)"
                ApplicationExitInfo.REASON_CRASH -> "Java crash"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency died"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive resource usage"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "initialization failure"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "killed for low memory"
                else -> "reason $reason"
            }

        private companion object {
            const val FLUSH_INTERVAL_MILLIS = 5_000L
            const val EXIT_PREFERENCES_NAME = "error_log_process_exits"
            const val KEY_LAST_EXIT_TIMESTAMP = "last_recorded_exit_timestamp"
            const val KEY_LAST_DETAILED_EXIT_TIMESTAMP = "last_recorded_detailed_exit_timestamp"
            const val PROCESS_EXIT_TAG = "ProcessExit"
            const val MAX_EXIT_REASONS = 16
            const val MAX_TRACE_BYTES = 24 * 1024

            // Tombstones also carry memory maps and dumps. The signal and the threads come before them,
            // so a tombstone cut off at this size still decodes.
            const val MAX_TOMBSTONE_BYTES = 8 * 1024 * 1024

            val ABNORMAL_EXIT_REASONS =
                setOf(
                    ApplicationExitInfo.REASON_ANR,
                    ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_CRASH_NATIVE,
                    ApplicationExitInfo.REASON_DEPENDENCY_DIED,
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
                    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
                    ApplicationExitInfo.REASON_LOW_MEMORY,
                )
        }
    }
