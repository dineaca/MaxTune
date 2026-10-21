/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives the delete intent of the update notification. A notification swiped away without
 * applying the update is not shown again for the same version.
 */
class UpdateNotificationDismissReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != UpdateNotificationManager.ACTION_UPDATE_NOTIFICATION_DISMISSED) return
        val version = intent.getStringExtra(UpdateNotificationManager.EXTRA_UPDATE_VERSION).orEmpty()
        if (version.isBlank()) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        scope.launch {
            try {
                UpdateNotificationManager.markDismissed(appContext, version)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
