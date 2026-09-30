/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.backup

import android.net.Uri

enum class ScheduledBackupFrequency {
    DAILY,
    WEEKLY,
    MONTHLY,
    CUSTOM,
}

data class ScheduledBackupSettings(
    val enabled: Boolean = false,
    val frequency: ScheduledBackupFrequency = ScheduledBackupFrequency.WEEKLY,
    val customDateEpochDay: Long? = null,
    val directoryUri: Uri? = null,
    val directoryName: String? = null,
    val overwriteExisting: Boolean = false,
)

/** Whether the chosen backup location can currently be written to. */
enum class ScheduledBackupDirectoryStatus {
    NOT_SET,
    OK,

    /** The persisted write permission is gone (app reinstalled, permission revoked). */
    NO_PERMISSION,

    /** The folder no longer exists or its storage is not mounted. */
    MISSING,
}

/** Outcome of the automatic backups, so the settings can show whether they actually run. */
data class ScheduledBackupRunStatus(
    val lastSuccessAtMillis: Long? = null,
    val lastFailureAtMillis: Long? = null,
    val lastFailureMessage: String? = null,
)
