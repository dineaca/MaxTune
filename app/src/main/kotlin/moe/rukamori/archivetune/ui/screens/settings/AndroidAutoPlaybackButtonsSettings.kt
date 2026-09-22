/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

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
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AutoPlaybackButton
import moe.rukamori.archivetune.constants.AutoPlaybackButtonsHiddenKey
import moe.rukamori.archivetune.constants.AutoPlaybackButtonsOrderKey
import moe.rukamori.archivetune.constants.PlayerPlaybackButtonsHiddenKey
import moe.rukamori.archivetune.constants.PlayerPlaybackButtonsOrderKey
import moe.rukamori.archivetune.constants.deserializePlaybackButtonsOrder
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.backToMain

/** The media (and lock screen) notification only surfaces this many custom action buttons. */
private const val MediaPlayerButtonsMaxActive = 2

@Composable
fun AndroidAutoPlaybackButtonsSettings(navController: NavController) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.android_auto_playback_buttons)) },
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
            orderKey = AutoPlaybackButtonsOrderKey,
            hiddenKey = AutoPlaybackButtonsHiddenKey,
            defaults = AutoPlaybackButton.entries,
            titleResFor = ::autoPlaybackButtonTitleRes,
            iconResFor = ::autoPlaybackButtonIconRes,
            deserializeOrder = ::deserializePlaybackButtonsOrder,
        )
    }
}

/**
 * Same button set and behaviour as [AndroidAutoPlaybackButtonsSettings], but for the media
 * playback (including lock screen) notification, ordered and hidden independently.
 */
@Composable
fun MediaPlaybackButtonsSettings(navController: NavController) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.media_playback_buttons)) },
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
            orderKey = PlayerPlaybackButtonsOrderKey,
            hiddenKey = PlayerPlaybackButtonsHiddenKey,
            defaults = AutoPlaybackButton.entries,
            titleResFor = ::autoPlaybackButtonTitleRes,
            iconResFor = ::autoPlaybackButtonIconRes,
            deserializeOrder = ::deserializePlaybackButtonsOrder,
            // The media notification only surfaces two custom actions, so keep the activated set in
            // step with what actually appears on the player.
            maxVisible = MediaPlayerButtonsMaxActive,
        )
    }
}

internal fun autoPlaybackButtonTitleRes(entry: AutoPlaybackButton): Int =
    when (entry) {
        AutoPlaybackButton.LIKE -> R.string.android_auto_button_like
        AutoPlaybackButton.REPEAT -> R.string.android_auto_button_repeat
        AutoPlaybackButton.SHUFFLE -> R.string.android_auto_button_shuffle
        AutoPlaybackButton.RADIO -> R.string.android_auto_button_radio
        AutoPlaybackButton.CONTINUOUS -> R.string.android_auto_button_continuous
    }

internal fun autoPlaybackButtonIconRes(entry: AutoPlaybackButton): Int =
    when (entry) {
        AutoPlaybackButton.LIKE -> R.drawable.favorite
        AutoPlaybackButton.REPEAT -> R.drawable.repeat
        AutoPlaybackButton.SHUFFLE -> R.drawable.shuffle
        AutoPlaybackButton.RADIO -> R.drawable.radio
        AutoPlaybackButton.CONTINUOUS -> R.drawable.all_inclusive
    }
