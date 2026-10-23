/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.MainActivity
import moe.rukamori.archivetune.R

/**
 * Gets the user back into the app once an update handed to the system installer by
 * [AppUpdateInstaller] has been installed.
 *
 * Installing an update kills every process of the app, so nothing in the old version can act
 * afterwards. Instead [markPending] records, right before the installer opens, that an in-app update
 * is in progress, and [AppUpdateRestartReceiver] (run by the new version on
 * [Intent.ACTION_MY_PACKAGE_REPLACED]) acts on that record:
 *
 * - Android 8 and 9 still let an app start an activity from the background, so the app is reopened
 *   directly.
 * - From Android 10 on that launch is blocked, so the user is asked to reopen the app with a
 *   notification that opens it on tap, or with a toast when notifications are not allowed.
 *
 * Updates installed by other means (store, file manager, adb) leave no record and are ignored.
 */
object AppUpdateRestart {
    private const val PreferencesName = "app_update_restart"
    private const val KeyRequestedAt = "requested_at"
    private const val KeyFromVersionCode = "from_version_code"

    private const val ChannelId = "app_update_installed"
    private const val NotificationTag = "app_update_installed"
    private const val NotificationId = 1

    /** A record older than this is ignored, e.g. when the user left the installer open for hours. */
    private const val MaxPendingAgeMs = 60L * 60L * 1000L

    /** Records that an in-app update is about to be installed by the system installer. */
    fun markPending(context: Context) {
        // commit(), not apply(): the process is killed by the install and must not lose the write.
        context.applicationContext
            .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .edit()
            .putLong(KeyRequestedAt, System.currentTimeMillis())
            .putInt(KeyFromVersionCode, BuildConfig.VERSION_CODE)
            .commit()
    }

    /** Drops the record, e.g. when the installer could not be opened. */
    fun clearPending(context: Context) {
        context.applicationContext
            .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    /**
     * Returns whether the running (new) version was installed by a recent in-app update, and clears
     * the record so the user is prompted at most once per update.
     */
    fun consumePending(context: Context): Boolean {
        val preferences =
            context.applicationContext.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
        if (!preferences.contains(KeyRequestedAt)) return false

        val requestedAt = preferences.getLong(KeyRequestedAt, 0L)
        val fromVersionCode = preferences.getInt(KeyFromVersionCode, Int.MAX_VALUE)
        preferences.edit().clear().commit()

        val age = System.currentTimeMillis() - requestedAt
        return age in 0L..MaxPendingAgeMs && BuildConfig.VERSION_CODE > fromVersionCode
    }

    /** Called by the receiver in the freshly installed version. */
    fun onUpdateInstalled(context: Context) {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (runCatching { launchApp(appContext) }.isSuccess) return
        }
        if (!showReopenNotification(appContext)) {
            Toast.makeText(appContext, R.string.update_installed_reopen_toast, Toast.LENGTH_LONG).show()
        }
    }

    /** Removes the "update installed" notification once the app is open again. */
    fun dismissReopenNotification(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NotificationTag, NotificationId) }
    }

    private fun launchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun launchApp(context: Context) {
        context.startActivity(launchIntent(context).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    /** Returns false when notifications are not allowed, so the caller can fall back to a toast. */
    @SuppressLint("MissingPermission") // Checked through areNotificationsEnabled().
    private fun showReopenNotification(context: Context): Boolean {
        val notificationManager = NotificationManagerCompat.from(context)
        if (!notificationManager.areNotificationsEnabled()) return false

        return runCatching {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    ChannelId,
                    context.getString(R.string.update_installed_channel_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
            val channel = notificationManager.getNotificationChannel(ChannelId)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                return@runCatching false
            }

            val contentIntent =
                PendingIntent.getActivity(
                    context,
                    0,
                    launchIntent(context),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val notification =
                NotificationCompat
                    .Builder(context, ChannelId)
                    .setSmallIcon(R.drawable.small_icon)
                    .setContentTitle(context.getString(R.string.update_installed_title))
                    .setContentText(context.getString(R.string.update_installed_text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .build()
            notificationManager.notify(NotificationTag, NotificationId, notification)
            true
        }.getOrElse { error ->
            reportException(error)
            false
        }
    }
}

/** Declared in the manifest for [Intent.ACTION_MY_PACKAGE_REPLACED]; see [AppUpdateRestart]. */
class AppUpdateRestartReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!AppUpdateRestart.consumePending(context)) return

        AppUpdateRestart.onUpdateInstalled(context)
    }
}
