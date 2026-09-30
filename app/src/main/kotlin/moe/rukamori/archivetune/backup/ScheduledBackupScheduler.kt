/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules the automatic backups.
 *
 * Daily, weekly and monthly backups run as one periodic work: WorkManager keeps rescheduling it by
 * itself, even after a run failed, was retried too often or the process was killed. The previous
 * design chained one-shot works, each run enqueuing the next one, so a single run that failed,
 * was cancelled or never finished ended the schedule for good. A custom date stays a one-shot work.
 */
@Singleton
class ScheduledBackupScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /** Applies changed settings, restarting the schedule from the next run. */
        fun replace(settings: ScheduledBackupSettings) {
            schedule(settings, keepExisting = false)
        }

        /**
         * Makes sure the saved settings are scheduled, without moving a schedule that already exists,
         * and runs a backup right away when the last one is overdue (the device was off, the app was
         * force-stopped or a battery saver held the work back).
         */
        fun ensureScheduled(
            settings: ScheduledBackupSettings?,
            lastSuccessfulRunAtMillis: Long?,
        ) {
            val workManager = WorkManager.getInstance(context)
            if (settings == null || !settings.isActive()) {
                cancelAll(workManager)
                return
            }
            schedule(settings, keepExisting = true)
            val period = settings.frequency.period() ?: return
            // Treat a missing last-run timestamp (backup has never succeeded) the same as an
            // epoch-zero run: it is always "overdue", so the catch-up fires on the next app start
            // rather than waiting until the next 2 AM window.
            val lastRun = lastSuccessfulRunAtMillis ?: 0L
            val overdueAfter = period.plus(OVERDUE_GRACE)
            if (System.currentTimeMillis() - lastRun > overdueAfter.toMillis()) {
                workManager.enqueueUniqueWork(
                    CATCH_UP_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<ScheduledBackupWorker>()
                        .setConstraints(constraints())
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                        .build(),
                )
            }
        }

        private fun schedule(
            settings: ScheduledBackupSettings,
            keepExisting: Boolean,
        ) {
            val workManager = WorkManager.getInstance(context)
            if (!settings.isActive()) {
                cancelAll(workManager)
                return
            }
            val period = settings.frequency.period()
            if (period == null) {
                // Custom date: one backup on that day.
                workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
                val runAt = customRunAt(settings)
                if (runAt == null) {
                    workManager.cancelUniqueWork(ONE_TIME_WORK_NAME)
                    return
                }
                // On app start a finished custom backup is not pending any more; only a run that is
                // still ahead may be scheduled again, or today's backup would repeat on every start.
                if (keepExisting && !runAt.isAfter(ZonedDateTime.now())) return
                workManager.enqueueUniqueWork(
                    ONE_TIME_WORK_NAME,
                    if (keepExisting) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<ScheduledBackupWorker>()
                        .setConstraints(constraints())
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                        .setInitialDelay(delayUntil(runAt), TimeUnit.MILLISECONDS)
                        .build(),
                )
                return
            }

            // Drops the one-shot chain left by earlier versions, which would otherwise keep running
            // next to the periodic work.
            workManager.cancelUniqueWork(ONE_TIME_WORK_NAME)
            val request =
                // No flex window: with one, WorkManager would push the first run a whole period
                // minus the flex past the initial delay.
                PeriodicWorkRequestBuilder<ScheduledBackupWorker>(period.toMillis(), TimeUnit.MILLISECONDS)
                    .setConstraints(constraints())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                    .setInitialDelay(delayUntil(firstPeriodicRunAt(settings.frequency)), TimeUnit.MILLISECONDS)
                    .build()
            workManager.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                if (keepExisting) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                request,
            )
        }

        private fun cancelAll(workManager: WorkManager) {
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            workManager.cancelUniqueWork(ONE_TIME_WORK_NAME)
            workManager.cancelUniqueWork(CATCH_UP_WORK_NAME)
        }

        private fun constraints(): Constraints =
            Constraints
                .Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresStorageNotLow(true)
                .build()

        private fun delayUntil(runAt: ZonedDateTime): Long =
            Duration.between(ZonedDateTime.now(), runAt).toMillis().coerceAtLeast(MINIMUM_DELAY_MS)

        /**
         * First run of a periodic schedule: the next [BACKUP_HOUR] o'clock for daily backups, one
         * week or one month from today at that hour otherwise.
         */
        private fun firstPeriodicRunAt(frequency: ScheduledBackupFrequency): ZonedDateTime {
            val now = ZonedDateTime.now()
            val today = now.toLocalDate()
            val date =
                when (frequency) {
                    ScheduledBackupFrequency.DAILY -> {
                        val todayRun = today.atTime(BACKUP_HOUR, 0).atZone(now.zone)
                        return if (todayRun.isAfter(now)) todayRun else todayRun.plusDays(1)
                    }

                    ScheduledBackupFrequency.WEEKLY -> today.plusWeeks(1)
                    ScheduledBackupFrequency.MONTHLY -> today.plusMonths(1)
                    ScheduledBackupFrequency.CUSTOM -> today.plusDays(1)
                }
            return date.atTime(BACKUP_HOUR, 0).atZone(now.zone)
        }

        private fun customRunAt(settings: ScheduledBackupSettings): ZonedDateTime? {
            val epochDay = settings.customDateEpochDay ?: return null
            val now = ZonedDateTime.now()
            val date = LocalDate.ofEpochDay(epochDay).takeUnless { it.isBefore(now.toLocalDate()) } ?: return null
            return date.atTime(BACKUP_HOUR, 0).atZone(now.zone)
        }

        private fun ScheduledBackupSettings.isActive(): Boolean = enabled && directoryUri != null

        private fun ScheduledBackupFrequency.period(): Duration? =
            when (this) {
                ScheduledBackupFrequency.DAILY -> Duration.ofDays(1)
                ScheduledBackupFrequency.WEEKLY -> Duration.ofDays(7)
                ScheduledBackupFrequency.MONTHLY -> Duration.ofDays(30)
                ScheduledBackupFrequency.CUSTOM -> null
            }

        companion object {
            /** One-shot work: a custom date, and the chained runs of earlier versions. */
            private const val ONE_TIME_WORK_NAME = "scheduled_auto_backup"
            private const val PERIODIC_WORK_NAME = "scheduled_auto_backup_periodic"
            private const val CATCH_UP_WORK_NAME = "scheduled_auto_backup_catch_up"
            private const val BACKUP_HOUR = 2
            private const val MINIMUM_DELAY_MS = 1_000L
            private const val BACKOFF_MINUTES = 15L

            /**
             * Extra time after a missed period before a backup is run on app start. Kept short: OEM
             * battery managers often drop the periodic run, and a 6 hour grace meant a daily backup
             * that was skipped overnight was not caught up when the app was opened in the morning.
             */
            private val OVERDUE_GRACE: Duration = Duration.ofHours(1)
        }
    }
