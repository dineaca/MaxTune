/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AudioDetail
import moe.rukamori.archivetune.constants.DefaultHiddenListAudioDetails
import moe.rukamori.archivetune.constants.DefaultHiddenPlayerAudioDetails
import moe.rukamori.archivetune.constants.ListAudioDetailsHiddenKey
import moe.rukamori.archivetune.constants.ListAudioDetailsOrderKey
import moe.rukamori.archivetune.constants.PlayerAudioDetailsHiddenKey
import moe.rukamori.archivetune.constants.PlayerAudioDetailsOrderKey
import moe.rukamori.archivetune.constants.ShowBitrateInListsKey
import moe.rukamori.archivetune.constants.ShowCodecOnPlayerKey
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberPreference

/** "Display audio details on player": the switch, then which details are shown and in what order. */
@Composable
fun PlayerAudioDetailsSettings(navController: NavController) {
    AudioDetailsSettingsScreen(
        navController = navController,
        titleRes = R.string.display_codec_on_player,
        enabledKey = ShowCodecOnPlayerKey,
        enabledDefault = false,
        orderKey = PlayerAudioDetailsOrderKey,
        hiddenKey = PlayerAudioDetailsHiddenKey,
        defaultHidden = DefaultHiddenPlayerAudioDetails,
    )
}

/** "Show audio details in song lists": the switch, then which details are shown and in what order. */
@Composable
fun ListAudioDetailsSettings(navController: NavController) {
    AudioDetailsSettingsScreen(
        navController = navController,
        titleRes = R.string.show_bitrate_in_lists,
        enabledKey = ShowBitrateInListsKey,
        enabledDefault = false,
        orderKey = ListAudioDetailsOrderKey,
        hiddenKey = ListAudioDetailsHiddenKey,
        defaultHidden = DefaultHiddenListAudioDetails,
    )
}

@Composable
private fun AudioDetailsSettingsScreen(
    navController: NavController,
    @StringRes titleRes: Int,
    enabledKey: Preferences.Key<Boolean>,
    enabledDefault: Boolean,
    orderKey: Preferences.Key<String>,
    hiddenKey: Preferences.Key<Set<String>>,
    defaultHidden: Set<String>,
) {
    val (enabled, onEnabledChange) = rememberPreference(enabledKey, defaultValue = enabledDefault)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(titleRes)) },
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
        AutoBrowseReorderList(
            modifier =
                Modifier
                    .padding(top = innerPadding.calculateTopPadding())
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ),
            orderKey = orderKey,
            hiddenKey = hiddenKey,
            defaults = AudioDetail.entries,
            titleResFor = ::audioDetailTitleRes,
            iconResFor = { R.drawable.graphic_eq },
            defaultHidden = defaultHidden,
            header = {
                SwitchPreference(
                    title = { Text(stringResource(titleRes)) },
                    icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                )
            },
        )
    }
}

internal fun audioDetailTitleRes(detail: AudioDetail): Int =
    when (detail) {
        AudioDetail.CODEC -> R.string.audio_detail_codec
        AudioDetail.BITRATE -> R.string.audio_detail_bitrate
        AudioDetail.SAMPLE_RATE -> R.string.audio_detail_sample_rate
        AudioDetail.FILE_SIZE -> R.string.audio_detail_file_size
        AudioDetail.CONTAINER -> R.string.audio_detail_container
        AudioDetail.LOUDNESS -> R.string.audio_detail_loudness
    }
