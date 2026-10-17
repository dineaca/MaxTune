/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AudioFocusBehavior
import moe.rukamori.archivetune.constants.AUDIO_FOCUS_BEHAVIOR_DEFAULT
import moe.rukamori.archivetune.constants.AudioFocusBehaviorKey
import moe.rukamori.archivetune.constants.AudioFocusResumeAfterCallKey
import moe.rukamori.archivetune.constants.AutoStartOnBluetoothKey
import moe.rukamori.archivetune.constants.DeviceMutePlaybackRecoveryVolumeKey
import moe.rukamori.archivetune.constants.PauseOnDeviceMuteKey
import moe.rukamori.archivetune.constants.StopMusicOnTaskClearKey
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.ListPreference
import moe.rukamori.archivetune.ui.component.NumberPickerPreference
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference

/**
 * Every rule that pauses, resumes or stops playback on its own: calls and other apps taking audio
 * focus, the device volume reaching 0, a Bluetooth device connecting, and the app being swiped away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoPauseSettings(navController: NavController) {
    val context = LocalContext.current
    val (audioFocusBehavior, onAudioFocusBehaviorChange) =
        rememberEnumPreference(
            AudioFocusBehaviorKey,
            defaultValue = AudioFocusBehavior.entries[AUDIO_FOCUS_BEHAVIOR_DEFAULT],
        )
    val (audioFocusResumeAfterCall, onAudioFocusResumeAfterCallChange) =
        rememberPreference(
            AudioFocusResumeAfterCallKey,
            defaultValue = true,
        )
    val (pauseOnDeviceMute, onPauseOnDeviceMuteChange) =
        rememberPreference(
            PauseOnDeviceMuteKey,
            defaultValue = false,
        )
    val (
        deviceMutePlaybackRecoveryVolume,
        onDeviceMutePlaybackRecoveryVolumeChange,
    ) =
        rememberPreference(
            DeviceMutePlaybackRecoveryVolumeKey,
            defaultValue = 0,
        )
    val (autoStartOnBluetooth, onAutoStartOnBluetoothChange) =
        rememberPreference(
            AutoStartOnBluetoothKey,
            defaultValue = false,
        )
    val (stopMusicOnTaskClear, onStopMusicOnTaskClearChange) =
        rememberPreference(
            StopMusicOnTaskClearKey,
            defaultValue = false,
        )
    val phoneStatePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val requestPhoneStatePermissionIfNeeded: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_auto_pause_title)) },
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
        val topPadding = innerPadding.calculateTopPadding()

        Column(
            Modifier
                .padding(top = topPadding)
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .verticalScroll(rememberScrollState())
                .padding(bottom = SettingsDimensions.ScreenBottomPadding),
        ) {
            Text(
                text = stringResource(R.string.settings_auto_pause_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding)
                        .padding(horizontal = SettingsDimensions.SectionHeaderHorizontalPadding, vertical = 8.dp),
            )

            PreferenceGroup(title = stringResource(R.string.settings_group_calls_other_apps)) {
                item {
                    ListPreference(
                        title = { Text(stringResource(R.string.audio_focus_calls_other_apps)) },
                        description = stringResource(R.string.audio_focus_desc),
                        icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                        selectedValue = audioFocusBehavior,
                        values = AudioFocusBehavior.entries,
                        valueText = { behavior ->
                            stringResource(
                                when (behavior) {
                                    AudioFocusBehavior.LEVEL_0 -> R.string.audio_focus_level_0
                                    AudioFocusBehavior.LEVEL_1 -> R.string.audio_focus_level_1
                                    AudioFocusBehavior.LEVEL_2 -> R.string.audio_focus_level_2
                                    AudioFocusBehavior.LEVEL_3 -> R.string.audio_focus_level_3
                                    AudioFocusBehavior.LEVEL_4 -> R.string.audio_focus_level_4
                                },
                            )
                        },
                        valueExtraContent = { behavior, selected ->
                            val description =
                                stringResource(
                                    when (behavior) {
                                        AudioFocusBehavior.LEVEL_0 -> R.string.audio_focus_level_0_desc
                                        AudioFocusBehavior.LEVEL_1 -> R.string.audio_focus_level_1_desc
                                        AudioFocusBehavior.LEVEL_2 -> R.string.audio_focus_level_2_desc
                                        AudioFocusBehavior.LEVEL_3 -> R.string.audio_focus_level_3_desc
                                        AudioFocusBehavior.LEVEL_4 -> R.string.audio_focus_level_4_desc
                                    },
                                )
                            val lines = description.split("\n")
                            Spacer(Modifier.height(4.dp))
                            lines.forEachIndexed { index, line ->
                                // The icon mirrors what playback actually does in that situation and is
                                // derived from the level ordinal, so it stays correct in every locale
                                // (see MusicService.handleAudioFocusChange).
                                val iconRes =
                                    when (index) {
                                        0 ->
                                            if (behavior.ordinal >= AudioFocusBehavior.LEVEL_1.ordinal) {
                                                R.drawable.pause
                                            } else {
                                                R.drawable.play
                                            }

                                        1 ->
                                            if (behavior.ordinal >= AudioFocusBehavior.LEVEL_2.ordinal) {
                                                R.drawable.pause
                                            } else {
                                                R.drawable.play
                                            }

                                        else ->
                                            when {
                                                behavior.ordinal >= AudioFocusBehavior.LEVEL_4.ordinal -> R.drawable.pause
                                                behavior.ordinal == AudioFocusBehavior.LEVEL_3.ordinal -> R.drawable.volume_off
                                                else -> R.drawable.play
                                            }
                                    }
                                Row(verticalAlignment = Alignment.Top) {
                                    Icon(
                                        painter = painterResource(iconRes),
                                        contentDescription = null,
                                        modifier =
                                            Modifier
                                                .padding(top = 2.dp)
                                                .size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                if (index < lines.lastIndex) {
                                    Spacer(Modifier.height(4.dp))
                                }
                            }
                            if (behavior.ordinal >= AudioFocusBehavior.LEVEL_1.ordinal) {
                                val checkColor =
                                    if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val newValue = !audioFocusResumeAfterCall
                                                onAudioFocusResumeAfterCallChange(newValue)
                                                if (newValue) {
                                                    requestPhoneStatePermissionIfNeeded()
                                                }
                                            },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = audioFocusResumeAfterCall,
                                        onCheckedChange = { newValue ->
                                            onAudioFocusResumeAfterCallChange(newValue)
                                            if (newValue) {
                                                requestPhoneStatePermissionIfNeeded()
                                            }
                                        },
                                        colors =
                                            CheckboxDefaults.colors(
                                                checkedColor = checkColor,
                                                uncheckedColor = checkColor,
                                                checkmarkColor =
                                                    if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onPrimary
                                                    },
                                            ),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.audio_focus_resume_after_call),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        },
                        onValueSelected = { behavior ->
                            onAudioFocusBehaviorChange(behavior)
                            if (behavior.ordinal >= AudioFocusBehavior.LEVEL_1.ordinal) {
                                requestPhoneStatePermissionIfNeeded()
                            }
                        },
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.volume)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.pause_when_volume_zero)) },
                        description = stringResource(R.string.pause_on_device_mute_desc),
                        icon = { Icon(painterResource(R.drawable.volume_off), null) },
                        checked = pauseOnDeviceMute,
                        onCheckedChange = onPauseOnDeviceMuteChange,
                    )
                }

                item(visible = pauseOnDeviceMute) {
                    val context = LocalContext.current
                    val disabledLabel = stringResource(R.string.device_mute_recovery_volume_disabled)
                    val recoveryVolumeText =
                        remember(context, disabledLabel) {
                            { value: Int ->
                                if (value == 0) {
                                    disabledLabel
                                } else {
                                    context.getString(R.string.percentage_format, value)
                                }
                            }
                        }
                    NumberPickerPreference(
                        title = { Text(stringResource(R.string.raise_volume_when_play_at_zero)) },
                        icon = { Icon(painterResource(R.drawable.volume_up), null) },
                        value = deviceMutePlaybackRecoveryVolume,
                        onValueChange = onDeviceMutePlaybackRecoveryVolumeChange,
                        minValue = 0,
                        maxValue = 100,
                        valueText = recoveryVolumeText,
                        isEnabled = pauseOnDeviceMute,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_group_bluetooth)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.resume_on_bluetooth_connect)) },
                        description = stringResource(R.string.auto_start_on_bluetooth_desc),
                        icon = { Icon(painterResource(R.drawable.bluetooth), null) },
                        checked = autoStartOnBluetooth,
                        onCheckedChange = onAutoStartOnBluetoothChange,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_group_closing_app)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.stop_when_swiped_from_recents)) },
                        icon = { Icon(painterResource(R.drawable.clear_all), null) },
                        checked = stopMusicOnTaskClear,
                        onCheckedChange = onStopMusicOnTaskClearChange,
                    )
                }
            }
        }
    }
}
