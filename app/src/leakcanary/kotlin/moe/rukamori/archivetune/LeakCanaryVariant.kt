/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune

import android.app.Application
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import leakcanary.AppWatcher
import leakcanary.LeakCanary
import leakcanary.ReachabilityWatcher
import moe.rukamori.archivetune.utils.dataStore

/**
 * LeakCanary wiring shared by every variant that bundles the library.
 *
 * Debug and Nightly compile this same file, which is what stops the two copies from drifting apart.
 * The object watcher is installed manually (`leak_canary_watcher_auto_install` is `false` in both
 * variants) so nothing is retained, no heap is dumped, and no analysis notification is posted until
 * the developer option is switched on.
 */
internal object LeakCanaryVariant {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val watchersInstalled = AtomicBoolean(false)
  private val trackingEnabled = AtomicBoolean(false)
  private val leakCanaryEnabledKey = booleanPreferencesKey(LeakCanaryToggle.PREFERENCE_KEY)
  private val gatedReachabilityWatcher = ReachabilityWatcher { watchedObject, description ->
    if (trackingEnabled.get()) {
      AppWatcher.objectWatcher.expectWeaklyReachable(watchedObject, description)
    }
  }

  @JvmStatic
  fun initialize(application: Application) {
    installWatchers(application)
    applyTrackingEnabled(false)
    scope.launch {
      application.dataStore.data
        .map { preferences -> preferences[leakCanaryEnabledKey] ?: false }
        .distinctUntilChanged()
        .collect { enabled ->
          ContextCompat.getMainExecutor(application).execute { applyTrackingEnabled(enabled) }
        }
    }
  }

  @JvmStatic
  fun setEnabled(context: Context, enabled: Boolean) {
    (context.applicationContext as? Application)?.let { application ->
      applyTrackingEnabled(enabled)
      runBlocking { application.dataStore.edit { it[leakCanaryEnabledKey] = enabled } }
    }
  }

  private fun installWatchers(application: Application) {
    if (watchersInstalled.compareAndSet(false, true)) {
      AppWatcher.manualInstall(
        application = application,
        watchersToInstall = AppWatcher.appDefaultWatchers(application, gatedReachabilityWatcher),
      )
    }
  }

  /**
   * Applies the toggle to both halves of the pipeline.
   *
   * `dumpHeap` stops the heap dump and the analysis that follows it, while `showNotifications`
   * stops the progress notification ("Dumping heap" / "Analyzing heap dump" / "Finding dominators")
   * LeakCanary posts from its own event listener. Clearing only the first one leaves a notification
   * that can never reach a result.
   */
  private fun applyTrackingEnabled(enabled: Boolean) {
    trackingEnabled.set(enabled)
    LeakCanary.config = LeakCanary.config.copy(dumpHeap = enabled, showNotifications = enabled)
    if (!enabled) {
      // Objects retained while the switch was on would otherwise trigger a dump as soon as it is
      // turned back on, reporting leaks the developer never asked to look for.
      runCatching { AppWatcher.objectWatcher.clearWatchedObjects() }
    }
  }
}
