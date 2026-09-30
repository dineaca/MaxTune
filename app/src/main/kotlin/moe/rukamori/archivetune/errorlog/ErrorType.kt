/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

import androidx.annotation.StringRes
import moe.rukamori.archivetune.R

/**
 * Category assigned to every archived error so the user can choose which failures are worth
 * persisting. The [key] is written to the database and to preferences, so it must stay stable.
 */
enum class ErrorType(
    val key: String,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
) {
    CRASH("crash", R.string.error_type_crash, R.string.error_type_crash_description),
    PLAYBACK("playback", R.string.error_type_playback, R.string.error_type_playback_description),
    DOWNLOAD("download", R.string.error_type_download, R.string.error_type_download_description),
    NETWORK("network", R.string.error_type_network, R.string.error_type_network_description),
    ANDROID_AUTO("android_auto", R.string.error_type_android_auto, R.string.error_type_android_auto_description),
    ACCOUNT("account", R.string.error_type_account, R.string.error_type_account_description),
    LYRICS("lyrics", R.string.error_type_lyrics, R.string.error_type_lyrics_description),
    DATABASE("database", R.string.error_type_database, R.string.error_type_database_description),
    INTEGRATION("integration", R.string.error_type_integration, R.string.error_type_integration_description),
    AI("ai", R.string.error_type_ai, R.string.error_type_ai_description),
    OTHER("other", R.string.error_type_other, R.string.error_type_other_description),
    ;

    companion object {
        /** Every category is archived until the user narrows the selection down. */
        val DEFAULT_ENABLED: Set<ErrorType> get() = ErrorType.entries.toSet()

        fun fromKey(key: String?): ErrorType? = ErrorType.entries.firstOrNull { it.key == key }

        /**
         * A missing preference means "not configured yet" and enables everything, while an empty
         * stored set is an explicit choice to archive nothing.
         */
        fun fromKeys(keys: Set<String>?): Set<ErrorType> =
            keys?.mapNotNullTo(mutableSetOf()) { fromKey(it) } ?: DEFAULT_ENABLED

        /**
         * Derives a category from the log tag and message. Classification is best effort: an
         * unrecognised failure is archived as [OTHER] rather than dropped.
         */
        fun classify(
            tag: String?,
            message: String,
        ): ErrorType {
            val normalizedTag = tag?.lowercase().orEmpty()
            if (normalizedTag in CRASH_TAGS) return CRASH

            TAG_CATEGORIES.firstOrNull { (fragment, _) -> normalizedTag.contains(fragment) }
                ?.let { (_, type) -> return type }

            val normalizedMessage = message.take(MESSAGE_SCAN_LENGTH).lowercase()
            MESSAGE_CATEGORIES.firstOrNull { (fragment, _) -> normalizedMessage.contains(fragment) }
                ?.let { (_, type) -> return type }

            return OTHER
        }

        private const val MESSAGE_SCAN_LENGTH = 2_000

        private val CRASH_TAGS = setOf("uncaughtexception")

        /** Ordered because the first matching fragment wins. */
        private val TAG_CATEGORIES: List<Pair<String, ErrorType>> =
            listOf(
                // AI tags come first: they also contain fragments claimed by other categories,
                // for example "AiLyricsTranslator" would otherwise be filed under LYRICS.
                "aiintegration" to AI,
                "aitextservice" to AI,
                "ailyrics" to AI,
                "aitopmix" to AI,
                "medialibrarysession" to ANDROID_AUTO,
                "androidauto" to ANDROID_AUTO,
                "audiofocus" to PLAYBACK,
                "musicservice" to PLAYBACK,
                "playerconnection" to PLAYBACK,
                "ytplayerutils" to PLAYBACK,
                "audiostreamresolver" to PLAYBACK,
                "ytdlp" to PLAYBACK,
                "nexttrackcache" to PLAYBACK,
                "exoplayer" to PLAYBACK,
                "download" to DOWNLOAD,
                "lyrics" to LYRICS,
                "database" to DATABASE,
                "room" to DATABASE,
                "innertube" to NETWORK,
                "discord" to INTEGRATION,
                "lastfm" to INTEGRATION,
                "widget" to INTEGRATION,
                "botguard" to ACCOUNT,
                "login" to ACCOUNT,
                "account" to ACCOUNT,
            )

        private val MESSAGE_CATEGORIES: List<Pair<String, ErrorType>> =
            listOf(
                "playback error" to PLAYBACK,
                "playbackexception" to PLAYBACK,
                "unknownhostexception" to NETWORK,
                "sockettimeoutexception" to NETWORK,
                "connectexception" to NETWORK,
                "sslexception" to NETWORK,
                "httpdatasourceexception" to NETWORK,
                "sqliteexception" to DATABASE,
                "login required" to ACCOUNT,
                "bot detection" to ACCOUNT,
            )
    }
}
