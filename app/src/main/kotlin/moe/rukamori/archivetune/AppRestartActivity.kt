/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity

/**
 * Restarts the app in a fresh process.
 *
 * Starting [MainActivity] and then exiting from the same process is unreliable: the launch is
 * queued for the dying process, so the system usually drops it and the app simply closes. Instead
 * the restart is handed to [AppRestartActivity], which lives in its own `:restart` process, so it
 * survives the main process exiting and can launch [MainActivity] into a brand-new process.
 */
object AppRestarter {
    fun restart(context: Context) {
        val appContext = context.applicationContext
        appContext.startActivity(
            Intent(appContext, AppRestartActivity::class.java)
                .putExtra(AppRestartActivity.EXTRA_MAIN_PROCESS_PID, Process.myPid())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        Runtime.getRuntime().exit(0)
    }
}

/** Declared with `android:process=":restart"`; see [AppRestarter]. */
class AppRestartActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Make sure the old main process is gone, so the launch below starts a fresh one that reads the
        // restored database and settings from disk.
        val mainProcessPid = intent.getIntExtra(EXTRA_MAIN_PROCESS_PID, -1)
        if (mainProcessPid > 0 && mainProcessPid != Process.myPid()) {
            Process.killProcess(mainProcessPid)
        }

        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
        Runtime.getRuntime().exit(0)
    }

    companion object {
        const val PROCESS_SUFFIX = ":restart"
        const val EXTRA_MAIN_PROCESS_PID = "main_process_pid"
    }
}
