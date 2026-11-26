/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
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
import moe.rukamori.archivetune.constants.AutoCheckUpdatesKey
import moe.rukamori.archivetune.constants.AvailableUpdateVersionKey
import moe.rukamori.archivetune.constants.LastUpdateCheckKey
import moe.rukamori.archivetune.constants.UpdateCheckFrequency
import moe.rukamori.archivetune.constants.UpdateCheckFrequencyKey
import moe.rukamori.archivetune.constants.UpdateWifiOnlyKey
import moe.rukamori.archivetune.extensions.toEnum
import java.util.concurrent.TimeUnit

/**
 * Automatic update checks against the latest stable GitHub release.
 *
 * When "Automatically check for updates" is enabled, a check runs on app start once the chosen
 * [UpdateCheckFrequency] has elapsed since the previous one, and a periodic background job runs on
 * the same schedule. A newer version is only recorded in [AvailableUpdateVersionKey] and announced
 * inside the app (Settings badge and banner); no system notification is posted.
 */
object UpdateNotificationManager {
    // Channel and id of the update notification posted by earlier versions; only used for cleanup.
    private const val LEGACY_CHANNEL_ID = "update_notification_channel"
    private const val LEGACY_NOTIFICATION_ID = 9999
    private const val WORK_NAME = "update_check_work"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Schedules the background check with the interval of [frequency]. With [wifiOnly] the job only
     * runs on unmetered networks. [replaceExisting] re-creates the job, which is needed when the
     * frequency or the network requirement changed.
     */
    fun schedulePeriodicUpdateCheck(
        context: Context,
        frequency: UpdateCheckFrequency,
        wifiOnly: Boolean,
        replaceExisting: Boolean = false,
    ) {
        if (!BuildConfig.UPDATER_AVAILABLE) {
            cancelPeriodicUpdateCheck(context)
            return
        }

        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

        val updateCheckRequest =
            PeriodicWorkRequestBuilder<UpdateCheckWorker>(
                frequency.intervalHours,
                TimeUnit.HOURS,
            ).setConstraints(constraints)
                .setInitialDelay(frequency.intervalHours, TimeUnit.HOURS)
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

    /** Whether the active network is metered (mobile data, metered Wi-Fi) or there is no network. */
    fun isOnMeteredNetwork(context: Context): Boolean {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return connectivityManager.isActiveNetworkMetered
    }

    /** Called on app start: runs the automatic check when it is enabled and due. */
    fun checkForUpdates(context: Context) {
        val appContext = context.applicationContext
        removeLegacyNotification(appContext)
        if (!BuildConfig.UPDATER_AVAILABLE) {
            cancelPeriodicUpdateCheck(appContext)
            return
        }

        scope.launch {
            runCatching {
                val preferences = appContext.dataStore.data.first()

                // An update that has been installed in the meantime is no longer pending.
                val knownVersion = preferences[AvailableUpdateVersionKey].orEmpty()
                if (knownVersion.isNotBlank() && !Updater.isUpdateAvailable(knownVersion, BuildConfig.VERSION_NAME)) {
                    appContext.dataStore.edit { it.remove(AvailableUpdateVersionKey) }
                }

                // Enabled by default: only an explicit "off" disables the automatic check.
                if (preferences[AutoCheckUpdatesKey] == false) {
                    cancelPeriodicUpdateCheck(appContext)
                    return@launch
                }

                val storedFrequency = preferences[UpdateCheckFrequencyKey]
                val frequency = storedFrequency.toEnum(UpdateCheckFrequency.Default)
                // A frequency that is no longer offered (e.g. every 6/12 hours) is replaced by the
                // default, and its background job is re-created with the new interval.
                val isRemovedFrequency =
                    storedFrequency != null && UpdateCheckFrequency.entries.none { it.name == storedFrequency }
                if (isRemovedFrequency) {
                    appContext.dataStore.edit { it[UpdateCheckFrequencyKey] = frequency.name }
                }
                val wifiOnly = preferences[UpdateWifiOnlyKey] ?: false
                schedulePeriodicUpdateCheck(appContext, frequency, wifiOnly, replaceExisting = isRemovedFrequency)

                val lastCheck = preferences[LastUpdateCheckKey] ?: 0L
                if (System.currentTimeMillis() - lastCheck < frequency.intervalMillis) return@launch
                // The background job catches up once an unmetered network is available.
                if (wifiOnly && isOnMeteredNetwork(appContext)) return@launch

                runAutomaticCheck(appContext)
            }
        }
    }

    /**
     * Fetches the latest stable release and records it for the in-app update indicators.
     * Returns false when the release could not be fetched.
     */
    suspend fun runAutomaticCheck(context: Context): Boolean {
        if (!BuildConfig.UPDATER_AVAILABLE) return true

        val result = Updater.getLatestVersionName()
        val latestVersion = result.getOrNull() ?: return false

        context.dataStore.edit { it[LastUpdateCheckKey] = System.currentTimeMillis() }
        recordLatestVersion(context, latestVersion)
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
    }

    /** Removes the update notification and its channel left behind by earlier versions of the app. */
    private fun removeLegacyNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(LEGACY_NOTIFICATION_ID)
            context.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        }
    }
}
