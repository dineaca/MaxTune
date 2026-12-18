/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */




package moe.rukamori.archivetune.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.R

@Composable
fun buildSettingsGroups(
    navController: NavController,
    isAndroid12OrLater: Boolean,
    hasUpdate: Boolean,
    context: Context,
): List<SettingsGroup> {
    val account =
        SettingsItem(
            key = "account",
            icon = painterResource(R.drawable.account),
            title = stringResource(R.string.account),
            subtitle = stringResource(R.string.settings_account_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "settings/account",
            onClick = { navController.navigate("settings/account") },
        )
    val stats =
        SettingsItem(
            key = "stats",
            icon = painterResource(R.drawable.stats),
            title = stringResource(R.string.settings_stats_title),
            subtitle = stringResource(R.string.settings_stats_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "stats",
            onClick = { navController.navigate("stats") },
        )
    val appearance =
        SettingsItem(
            key = "appearance",
            icon = painterResource(R.drawable.palette),
            title = stringResource(R.string.appearance),
            subtitle = stringResource(R.string.settings_appearance_subtitle),
            accentColor = MaterialTheme.colorScheme.secondary,
            route = "settings/appearance",
            onClick = { navController.navigate("settings/appearance") },
        )
    val playerScreen =
        SettingsItem(
            key = "player_screen",
            icon = painterResource(R.drawable.music_note),
            title = stringResource(R.string.settings_player_screen_title),
            subtitle = stringResource(R.string.settings_player_screen_subtitle),
            accentColor = MaterialTheme.colorScheme.tertiary,
            route = "settings/player_screen",
            onClick = { navController.navigate("settings/player_screen") },
        )
    val homeLibrary =
        SettingsItem(
            key = "home_library",
            icon = painterResource(R.drawable.library_music),
            title = stringResource(R.string.settings_home_library_title),
            subtitle = stringResource(R.string.settings_home_library_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "settings/home_library",
            onClick = { navController.navigate("settings/home_library") },
        )
    val lyrics =
        SettingsItem(
            key = "lyrics",
            icon = painterResource(R.drawable.lyrics),
            title = stringResource(R.string.lyrics),
            subtitle = stringResource(R.string.settings_lyrics_subtitle),
            accentColor = MaterialTheme.colorScheme.secondary,
            route = "settings/lyrics",
            onClick = { navController.navigate("settings/lyrics") },
        )
    val playback =
        SettingsItem(
            key = "playback",
            icon = painterResource(R.drawable.graphic_eq),
            title = stringResource(R.string.settings_playback_audio_title),
            subtitle = stringResource(R.string.settings_playback_subtitle),
            accentColor = MaterialTheme.colorScheme.tertiary,
            route = "settings/player",
            onClick = { navController.navigate("settings/player") },
        )
    val autoPause =
        SettingsItem(
            key = "auto_pause",
            icon = painterResource(R.drawable.pause),
            title = stringResource(R.string.settings_auto_pause_title),
            subtitle = stringResource(R.string.settings_auto_pause_subtitle),
            accentColor = MaterialTheme.colorScheme.tertiary,
            route = "settings/auto_pause",
            onClick = { navController.navigate("settings/auto_pause") },
        )
    val androidAuto =
        SettingsItem(
            key = "android_auto",
            icon = painterResource(R.drawable.directions_car),
            title = stringResource(R.string.android_auto),
            subtitle = stringResource(R.string.settings_android_auto_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "settings/android_auto",
            onClick = { navController.navigate("settings/android_auto") },
        )
    val musicTogether =
        SettingsItem(
            key = "music_together",
            icon = painterResource(R.drawable.fire),
            title = stringResource(R.string.music_together),
            subtitle = stringResource(R.string.settings_music_together_subtitle),
            accentColor = MaterialTheme.colorScheme.secondary,
            route = "settings/music_together",
            onClick = { navController.navigate("settings/music_together") },
        )
    val content =
        SettingsItem(
            key = "content",
            icon = painterResource(R.drawable.language),
            title = stringResource(R.string.settings_content_language_title),
            subtitle = stringResource(R.string.settings_content_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "settings/content",
            onClick = { navController.navigate("settings/content") },
        )
    val integration =
        SettingsItem(
            key = "integration",
            icon = painterResource(R.drawable.integration),
            title = stringResource(R.string.settings_connected_services_title),
            subtitle = stringResource(R.string.settings_integration_subtitle),
            accentColor = MaterialTheme.colorScheme.secondary,
            route = "settings/integration",
            onClick = { navController.navigate("settings/integration") },
        )
    val aiIntegration =
        SettingsItem(
            key = "ai_integration",
            icon = painterResource(R.drawable.ai),
            title = stringResource(R.string.settings_ai_features_title),
            subtitle = stringResource(R.string.settings_ai_subtitle),
            accentColor = MaterialTheme.colorScheme.secondary,
            route = "settings/ai_integration",
            onClick = { navController.navigate("settings/ai_integration") },
        )
    val modules =
        SettingsItem(
            key = "modules",
            icon = painterResource(R.drawable.extension),
            title = stringResource(R.string.modules_title),
            subtitle = stringResource(R.string.modules_subtitle),
            accentColor = MaterialTheme.colorScheme.secondary,
            route = "settings/modules",
            onClick = { navController.navigate("settings/modules") },
        )
    val privacy =
        SettingsItem(
            key = "behavior",
            icon = painterResource(R.drawable.security),
            title = stringResource(R.string.settings_privacy_history_title),
            subtitle = stringResource(R.string.settings_behavior_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "settings/privacy",
            onClick = { navController.navigate("settings/privacy") },
        )
    val storage =
        SettingsItem(
            key = "storage",
            icon = painterResource(R.drawable.storage),
            title = stringResource(R.string.settings_storage_downloads_title),
            subtitle = stringResource(R.string.settings_storage_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "settings/storage",
            onClick = { navController.navigate("settings/storage") },
        )
    val backupRestore =
        SettingsItem(
            key = "backup_restore",
            icon = painterResource(R.drawable.backup),
            title = stringResource(R.string.backup_restore),
            subtitle = stringResource(R.string.settings_backup_restore_subtitle),
            accentColor = MaterialTheme.colorScheme.primary,
            route = "settings/backup_restore",
            onClick = { navController.navigate("settings/backup_restore") },
        )
    val network =
        SettingsItem(
            key = "internet",
            icon = painterResource(R.drawable.wifi_proxy),
            title = stringResource(R.string.settings_network_title),
            subtitle = stringResource(R.string.settings_internet_subtitle),
            accentColor = MaterialTheme.colorScheme.tertiary,
            route = "settings/internet",
            onClick = { navController.navigate("settings/internet") },
        )
    val defaultLinks =
        if (isAndroid12OrLater) {
            SettingsItem(
                key = "default_links",
                icon = painterResource(R.drawable.link),
                title = stringResource(R.string.default_links),
                subtitle = stringResource(R.string.open_supported_links),
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = {
                    try {
                        val intent =
                            Intent(
                                Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        when (e) {
                            is ActivityNotFoundException,
                            is SecurityException,
                            -> {
                                Toast
                                    .makeText(
                                        context,
                                        R.string.open_app_settings_error,
                                        Toast.LENGTH_LONG,
                                    ).show()
                            }

                            else -> {
                                Toast
                                    .makeText(
                                        context,
                                        R.string.open_app_settings_error,
                                        Toast.LENGTH_LONG,
                                    ).show()
                            }
                        }
                    }
                },
            )
        } else {
            null
        }
    val updates =
        if (BuildConfig.UPDATER_AVAILABLE) {
            SettingsItem(
                key = "updates",
                icon = painterResource(R.drawable.update),
                title = stringResource(R.string.updates),
                subtitle =
                    if (hasUpdate) {
                        stringResource(R.string.new_version_available)
                    } else {
                        stringResource(R.string.settings_updates_subtitle)
                    },
                showUpdateIndicator = hasUpdate,
                accentColor =
                    if (hasUpdate) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                badge = if (hasUpdate) "v${BuildConfig.VERSION_NAME}" else BuildConfig.VERSION_NAME,
                route = "settings/update",
                onClick = { navController.navigate("settings/update") },
            )
        } else {
            null
        }
    val developerOptions =
        SettingsItem(
            key = "developer_options",
            icon = painterResource(R.drawable.experiment),
            title = stringResource(R.string.settings_developer_options_title),
            subtitle = stringResource(R.string.settings_developer_options_subtitle),
            accentColor = MaterialTheme.colorScheme.tertiary,
            route = "settings/misc",
            onClick = { navController.navigate("settings/misc") },
        )
    val about =
        SettingsItem(
            key = "about",
            icon = painterResource(R.drawable.info),
            title = stringResource(R.string.about),
            subtitle = stringResource(R.string.settings_about_subtitle),
            accentColor = MaterialTheme.colorScheme.secondary,
            route = "settings/about",
            onClick = { navController.navigate("settings/about") },
        )

    return listOf(
        // The account block opens the list without a section label.
        SettingsGroup(
            title = null,
            items = listOf(account, stats),
        ),
        SettingsGroup(
            title = stringResource(R.string.settings_section_look_feel),
            items = listOf(appearance, playerScreen, homeLibrary, lyrics),
        ),
        SettingsGroup(
            title = stringResource(R.string.settings_section_listening),
            items = listOf(playback, autoPause, androidAuto, musicTogether),
        ),
        SettingsGroup(
            title = stringResource(R.string.settings_section_content_services),
            items = listOf(content, integration, aiIntegration, modules),
        ),
        SettingsGroup(
            title = stringResource(R.string.settings_section_data_privacy),
            items = listOf(privacy, storage, backupRestore, network),
        ),
        SettingsGroup(
            title = stringResource(R.string.settings_section_system),
            items =
                buildList {
                    add(developerOptions)
                    updates?.let(::add)
                    defaultLinks?.let(::add)
                    add(about)
                },
        ),
    )
}
