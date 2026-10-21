/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.datastore.preferences.core.edit
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.MainActivity
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoCheckUpdatesKey
import moe.rukamori.archivetune.constants.AvailableUpdateVersionKey
import moe.rukamori.archivetune.constants.DismissedUpdateVersionKey
import moe.rukamori.archivetune.constants.LastUpdateCheckKey
import moe.rukamori.archivetune.constants.UpdateCheckFrequency
import moe.rukamori.archivetune.constants.UpdateCheckFrequencyKey
import moe.rukamori.archivetune.extensions.toEnum
import java.util.concurrent.TimeUnit

/**
 * Automatic update checks against the latest stable GitHub release.
 *
 * When "Automatically check for updates" is enabled, a check runs on app start once the chosen
 * [UpdateCheckFrequency] has elapsed since the previous one, and a periodic background job runs on
 * the same schedule. A newer version is announced with a notification, unless the user already
 * dismissed the notification for that same version.
 */
object UpdateNotificationManager {
    private const val CHANNEL_ID = "update_notification_channel"
    private const val NOTIFICATION_ID = 9999
    private const val WORK_NAME = "update_check_work"

    const val ACTION_UPDATE_NOTIFICATION_DISMISSED = "moe.rukamori.archivetune.action.UPDATE_NOTIFICATION_DISMISSED"
    const val EXTRA_UPDATE_VERSION = "update_version"

    /** Route of the Updates screen that immediately starts downloading and installing the update. */
    const val UPDATE_NOW_ROUTE = "settings/update?autoInstall=true"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun createNotificationChannel(context: Context) {
        if (!BuildConfig.UPDATER_AVAILABLE) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = context.getString(R.string.update_notification_channel_name)
            val descriptionText = context.getString(R.string.update_notification_channel_desc)
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel =
                NotificationChannel(CHANNEL_ID, name, importance).apply {
                    description = descriptionText
                }
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            notificationManager?.createNotificationChannel(channel)
        }
    }

    /**
     * Schedules the background check with the interval of [frequency].
     * [replaceExisting] re-creates the job, which is needed when the frequency changed.
     */
    fun schedulePeriodicUpdateCheck(
        context: Context,
        frequency: UpdateCheckFrequency,
        replaceExisting: Boolean = false,
    ) {
        if (!BuildConfig.UPDATER_AVAILABLE) {
            cancelPeriodicUpdateCheck(context)
            return
        }

        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

        val updateCheckRequest =
            PeriodicWorkRequestBuilder<UpdateCheckWorker>(
                frequency.intervalDays,
                TimeUnit.DAYS,
            ).setConstraints(constraints)
                .setInitialDelay(frequency.intervalDays, TimeUnit.DAYS)
                .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            if (replaceExisting) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
            updateCheckRequest,
        )
    }

    fun cancelPeriodicUpdateCheck(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /** Called on app start: runs the automatic check when it is enabled and due. */
    fun checkForUpdates(context: Context) {
        val appContext = context.applicationContext
        if (!BuildConfig.UPDATER_AVAILABLE) {
            cancelPeriodicUpdateCheck(appContext)
            cancelUpdateNotification(appContext)
            return
        }

        scope.launch {
            runCatching {
                val preferences = appContext.dataStore.data.first()

                // An update that has been installed in the meantime is no longer pending.
                val knownVersion = preferences[AvailableUpdateVersionKey].orEmpty()
                if (knownVersion.isNotBlank() && !Updater.isUpdateAvailable(knownVersion, BuildConfig.VERSION_NAME)) {
                    appContext.dataStore.edit { it.remove(AvailableUpdateVersionKey) }
                    cancelUpdateNotification(appContext)
                }

                if (preferences[AutoCheckUpdatesKey] != true) {
                    cancelPeriodicUpdateCheck(appContext)
                    return@launch
                }

                val frequency =
                    preferences[UpdateCheckFrequencyKey].toEnum(UpdateCheckFrequency.Default)
                schedulePeriodicUpdateCheck(appContext, frequency)

                val lastCheck = preferences[LastUpdateCheckKey] ?: 0L
                if (System.currentTimeMillis() - lastCheck < frequency.intervalMillis) return@launch

                runAutomaticCheck(appContext)
            }
        }
    }

    /**
     * Fetches the latest stable release, records it, and notifies about it unless the user dismissed
     * the notification for that version. Returns false when the release could not be fetched.
     */
    suspend fun runAutomaticCheck(context: Context): Boolean {
        if (!BuildConfig.UPDATER_AVAILABLE) return true

        val result = Updater.getLatestVersionName()
        val latestVersion = result.getOrNull() ?: return false

        context.dataStore.edit { it[LastUpdateCheckKey] = System.currentTimeMillis() }
        recordLatestVersion(context, latestVersion)

        if (Updater.isUpdateAvailable(latestVersion, BuildConfig.VERSION_NAME)) {
            notifyIfNotDismissed(context, latestVersion)
        }
        return true
    }

    /**
     * Stores [latestVersion] as the pending update when it is newer than the installed build,
     * or clears the pending update otherwise. Used by both manual and automatic checks.
     */
    suspend fun recordLatestVersion(
        context: Context,
        latestVersion: String,
    ) {
        val isNewer = Updater.isUpdateAvailable(latestVersion, BuildConfig.VERSION_NAME)
        context.dataStore.edit { preferences ->
            if (isNewer) {
                preferences[AvailableUpdateVersionKey] = latestVersion
            } else {
                preferences.remove(AvailableUpdateVersionKey)
            }
        }
        if (!isNewer) {
            cancelUpdateNotification(context)
        }
    }

    /** Remembers that the notification for [version] was dismissed, so it is not shown again. */
    suspend fun markDismissed(
        context: Context,
        version: String,
    ) {
        if (version.isBlank()) return
        context.dataStore.edit { it[DismissedUpdateVersionKey] = version }
    }

    private suspend fun notifyIfNotDismissed(
        context: Context,
        latestVersion: String,
    ) {
        val dismissedVersion = context.dataStore.data.first()[DismissedUpdateVersionKey].orEmpty()
        if (dismissedVersion.isNotBlank() && Updater.isSameVersion(dismissedVersion, latestVersion)) return

        showUpdateNotification(context, latestVersion)
    }

    private fun showUpdateNotification(
        context: Context,
        newVersion: String,
    ) {
        createNotificationChannel(context)

        val openAppIntent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "settings/update")
            }
        val openAppPendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val updateNowIntent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", UPDATE_NOW_ROUTE)
            }
        val updateNowPendingIntent =
            PendingIntent.getActivity(
                context,
                1,
                updateNowIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        // Fired only when the user swipes the notification away (not when it is tapped).
        val dismissIntent =
            Intent(context, UpdateNotificationDismissReceiver::class.java).apply {
                action = ACTION_UPDATE_NOTIFICATION_DISMISSED
                putExtra(EXTRA_UPDATE_VERSION, newVersion)
            }
        val dismissPendingIntent =
            PendingIntent.getBroadcast(
                context,
                2,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.small_icon)
                .setContentTitle(context.getString(R.string.update_notification_title))
                .setContentText(context.getString(R.string.update_notification_text, newVersion))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(openAppPendingIntent)
                .setDeleteIntent(dismissPendingIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .addAction(
                    R.drawable.download,
                    context.getString(R.string.update_now),
                    updateNowPendingIntent,
                ).build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Missing POST_NOTIFICATIONS permission
        }
    }

    fun cancelUpdateNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }
}
