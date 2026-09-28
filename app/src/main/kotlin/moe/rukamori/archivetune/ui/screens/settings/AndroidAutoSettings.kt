/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoShowPlayAllItemKey
import moe.rukamori.archivetune.constants.StopMusicOnAndroidAutoDisconnectKey
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberPreference

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AndroidAutoSettings(navController: NavController) {
    val (stopMusicOnDisconnect, onStopMusicOnDisconnectChange) =
        rememberPreference(
            StopMusicOnAndroidAutoDisconnectKey,
            defaultValue = false,
        )
    val (showPlayAll, onShowPlayAllChange) =
        rememberPreference(
            AutoShowPlayAllItemKey,
            defaultValue = true,
        )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.android_auto)) },
                navigationIcon = {
                    IconButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(
                            painterResource(R.drawable.arrow_back),
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .padding(top = innerPadding.calculateTopPadding())
                .windowInsetsPadding(
                    LocalPlayerAwareWindowInsets.current.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                ).verticalScroll(rememberScrollState())
                .padding(bottom = SettingsDimensions.ScreenBottomPadding),
        ) {
            PreferenceGroup(title = stringResource(R.string.android_auto)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.stop_music_on_android_auto_disconnect)) },
                        description = stringResource(R.string.stop_music_on_android_auto_disconnect_desc),
                        icon = { Icon(painterResource(R.drawable.directions_car), null) },
                        checked = stopMusicOnDisconnect,
                        onCheckedChange = onStopMusicOnDisconnectChange,
                    )
                }
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.android_auto_show_play_all)) },
                        description = stringResource(R.string.android_auto_show_play_all_desc),
                        icon = { Icon(painterResource(R.drawable.play), null) },
                        checked = showPlayAll,
                        onCheckedChange = onShowPlayAllChange,
                    )
                }
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.android_auto_customize_layout)) },
                        description = stringResource(R.string.android_auto_customize_layout_desc),
                        icon = { Icon(painterResource(R.drawable.list), null) },
                        onClick = { navController.navigate("settings/android_auto/layout") },
                    )
                }
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.android_auto_playback_buttons)) },
                        description = stringResource(R.string.android_auto_playback_buttons_desc),
                        icon = { Icon(painterResource(R.drawable.playlist_play), null) },
                        onClick = { navController.navigate("settings/android_auto/playback_buttons") },
                    )
                }
            }
        }
    }
}
