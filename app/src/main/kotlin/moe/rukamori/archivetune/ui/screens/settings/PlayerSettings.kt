/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.annotation.StringRes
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.core.content.ContextCompat
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.ArtistSeparatorsKey
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioOffload
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.AudioFocusBehavior
import moe.rukamori.archivetune.constants.AudioFocusBehaviorKey
import moe.rukamori.archivetune.constants.AudioFocusResumeAfterCallKey
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MAX
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MIN
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MAX
import moe.rukamori.archivetune.constants.AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MIN
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.AutoDownloadOnRepeatKey
import moe.rukamori.archivetune.constants.AutoDownloadOnRepeatPercentageKey
import moe.rukamori.archivetune.constants.AutoDownloadOnRepeatPlayCountKey
import moe.rukamori.archivetune.constants.AutoSkipNextOnErrorKey
import moe.rukamori.archivetune.constants.AutoStartOnBluetoothKey
import moe.rukamori.archivetune.constants.CacheNextTrackKey
import moe.rukamori.archivetune.constants.CrossfadeDurationKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.CrossfadeGaplessKey
import moe.rukamori.archivetune.constants.DeviceMutePlaybackRecoveryVolumeKey
import moe.rukamori.archivetune.constants.ExternalDownloaderEnabledKey
import moe.rukamori.archivetune.constants.ExternalDownloaderPackageKey
import moe.rukamori.archivetune.constants.HISTORY_DURATION_DEFAULT
import moe.rukamori.archivetune.constants.HistoryDuration
import moe.rukamori.archivetune.constants.MaxSongCacheSizeKey
import moe.rukamori.archivetune.constants.PauseOnDeviceMuteKey
import moe.rukamori.archivetune.constants.PermanentShuffleKey
import moe.rukamori.archivetune.constants.PersistentQueueKey
import moe.rukamori.archivetune.constants.PreviousRestartThresholdPercentKey
import moe.rukamori.archivetune.playback.PREVIOUS_RESTART_THRESHOLD_DISABLED
import moe.rukamori.archivetune.playback.PREVIOUS_RESTART_THRESHOLD_MAX
import moe.rukamori.archivetune.playback.PREVIOUS_RESTART_THRESHOLD_MIN
import moe.rukamori.archivetune.constants.SeekExtraSeconds
import moe.rukamori.archivetune.constants.SkipSilenceKey
import moe.rukamori.archivetune.constants.StopMusicOnTaskClearKey
import moe.rukamori.archivetune.constants.WakelockKey
import moe.rukamori.archivetune.sponsorblock.DEFAULT_SPONSOR_BLOCK_API_URL
import moe.rukamori.archivetune.ui.component.ArtistSeparatorsDialog
import moe.rukamori.archivetune.ui.component.CrossfadeSliderPreference
import moe.rukamori.archivetune.ui.component.EnumListPreference
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.ListPreference
import moe.rukamori.archivetune.ui.component.MultiSelectListPreference
import moe.rukamori.archivetune.ui.component.NumberPickerPreference
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.PreferenceGroupScope
import moe.rukamori.archivetune.ui.component.SliderPreference
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.component.TextFieldDialog
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.PlaybackPerformanceSettingsUiState
import moe.rukamori.archivetune.viewmodels.PlaybackPerformanceSettingsViewModel
import moe.rukamori.archivetune.viewmodels.SponsorBlockCategoryUiModel
import moe.rukamori.archivetune.viewmodels.SponsorBlockSettingsScreenState
import moe.rukamori.archivetune.viewmodels.SponsorBlockSettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettings(navController: NavController) {
    val context = LocalContext.current
    val playbackPerformanceSettingsViewModel: PlaybackPerformanceSettingsViewModel =
        hiltViewModel()
    val playbackPerformanceSettingsState by
        playbackPerformanceSettingsViewModel.uiState.collectAsStateWithLifecycle()
    val onLowDataModeChange =
        remember(playbackPerformanceSettingsViewModel) {
            playbackPerformanceSettingsViewModel::onLowDataModeChange
        }
    val onPreloadNextSongChange =
        remember(playbackPerformanceSettingsViewModel) {
            playbackPerformanceSettingsViewModel::onPreloadNextSongChange
        }
    val onPlaybackPerformanceRetry =
        remember(playbackPerformanceSettingsViewModel) {
            playbackPerformanceSettingsViewModel::retry
        }
    val (cacheNextTrack, onCacheNextTrackChange) =
        rememberPreference(
            CacheNextTrackKey,
            defaultValue = false,
        )
    // Read here rather than in Storage settings: caching the next song is pointless without a song
    // cache, and the setting has to say so instead of silently doing nothing.
    val maxSongCacheSize by
        rememberPreference(
            MaxSongCacheSizeKey,
            defaultValue = 1024,
        )
    val playerSettingsSnackbarHostState = remember { SnackbarHostState() }
    val playerSettingsCoroutineScope = rememberCoroutineScope()
    val sponsorBlockSettingsViewModel: SponsorBlockSettingsViewModel = hiltViewModel()
    val sponsorBlockSettingsState by
        sponsorBlockSettingsViewModel.uiState.collectAsStateWithLifecycle()
    val onSponsorBlockEnabledChange =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onEnabledChange
        }
    val onSponsorBlockCategorySheetOpen =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategorySheetOpen
        }
    val onSponsorBlockCategorySheetDismiss =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategorySheetDismiss
        }
    val onSponsorBlockCategoryCheckedChange =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategoryOptionCheckedChange
        }
    val onSponsorBlockCategorySelectionConfirm =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategorySelectionConfirm
        }
    val onSponsorBlockApiUrlEditorOpen =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlEditorOpen
        }
    val onSponsorBlockApiUrlEditorDismiss =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlEditorDismiss
        }
    val onSponsorBlockApiUrlDraftChange =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlDraftChange
        }
    val onSponsorBlockApiUrlConfirm =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlConfirm
        }
    val onSponsorBlockRetry =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::retry
        }
    val (audioQuality, onAudioQualityChange) =
        rememberEnumPreference(
            AudioQualityKey,
            defaultValue = AudioQuality.AUTO,
        )
    val (persistentQueue, onPersistentQueueChange) =
        rememberPreference(
            PersistentQueueKey,
            defaultValue = true,
        )
    val (permanentShuffle, onPermanentShuffleChange) =
        rememberPreference(
            PermanentShuffleKey,
            defaultValue = false,
        )
    val (skipSilence, onSkipSilenceChange) =
        rememberPreference(
            SkipSilenceKey,
            defaultValue = false,
        )
    val (audioNormalization, onAudioNormalizationChange) =
        rememberPreference(
            AudioNormalizationKey,
            defaultValue = true,
        )
    val (audioOffload, onAudioOffloadChange) =
        rememberPreference(
            AudioOffload,
            defaultValue = false,
        )

    val (seekExtraSeconds, onSeekExtraSeconds) =
        rememberPreference(
            SeekExtraSeconds,
            defaultValue = false,
        )

    val (previousRestartThreshold, onPreviousRestartThresholdChange) =
        rememberPreference(
            PreviousRestartThresholdPercentKey,
            defaultValue = PREVIOUS_RESTART_THRESHOLD_DISABLED,
        )

    val (autoDownloadOnLike, onAutoDownloadOnLikeChange) =
        rememberPreference(
            AutoDownloadOnLikeKey,
            defaultValue = false,
        )
    val (likedMoreSongs, onLikedMoreSongsChange) =
        rememberPreference(
            LikedMoreSongsKey,
            defaultValue = false,
        )
    val (autoDownloadOnRepeat, onAutoDownloadOnRepeatChange) =
        rememberPreference(
            AutoDownloadOnRepeatKey,
            defaultValue = false,
        )
    val (autoDownloadOnRepeatPercentage, onAutoDownloadOnRepeatPercentageChange) =
        rememberPreference(
            AutoDownloadOnRepeatPercentageKey,
            defaultValue = AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_DEFAULT,
        )
    val (autoDownloadOnRepeatPlayCount, onAutoDownloadOnRepeatPlayCountChange) =
        rememberPreference(
            AutoDownloadOnRepeatPlayCountKey,
            defaultValue = AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_DEFAULT,
        )
    val (autoSkipNextOnError, onAutoSkipNextOnErrorChange) =
        rememberPreference(
            AutoSkipNextOnErrorKey,
            defaultValue = false,
        )
    val (audioFocusBehavior, onAudioFocusBehaviorChange) =
        rememberEnumPreference(
            AudioFocusBehaviorKey,
            defaultValue = AudioFocusBehavior.LEVEL_4,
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
    val (historyDuration, onHistoryDurationChange) =
        rememberPreference(
            HistoryDuration,
            defaultValue = HISTORY_DURATION_DEFAULT,
        )

    val (crossfadeEnabled, onCrossfadeEnabledChange) =
        rememberPreference(
            CrossfadeEnabledKey,
            defaultValue = false,
        )
    val (crossfadeDurationSeconds, onCrossfadeDurationSecondsChange) =
        rememberPreference(
            CrossfadeDurationKey,
            defaultValue = 5f,
        )
    val (crossfadeGapless, onCrossfadeGaplessChange) =
        rememberPreference(
            CrossfadeGaplessKey,
            defaultValue = true,
        )

    val (artistSeparators, onArtistSeparatorsChange) =
        rememberPreference(
            ArtistSeparatorsKey,
            defaultValue = ",;/&",
        )
    val (externalDownloaderEnabled, onExternalDownloaderEnabledChange) =
        rememberPreference(
            ExternalDownloaderEnabledKey,
            defaultValue = false,
        )
    val (externalDownloaderPackage, onExternalDownloaderPackageChange) =
        rememberPreference(
            ExternalDownloaderPackageKey,
            defaultValue = "",
        )

    val (wakelockEnabled, onWakelockChange) =
        rememberPreference(
            WakelockKey,
            defaultValue = false,
        )
    var showArtistSeparatorsDialog by remember { mutableStateOf(false) }
    var showExternalDownloaderPackageDialog by remember { mutableStateOf(false) }
    val phoneStatePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val requestPhoneStatePermissionIfNeeded: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    if (showArtistSeparatorsDialog) {
        ArtistSeparatorsDialog(
            currentSeparators = artistSeparators,
            onDismiss = { showArtistSeparatorsDialog = false },
            onSave = { newSeparators ->
                onArtistSeparatorsChange(newSeparators)
                showArtistSeparatorsDialog = false
            },
        )
    }

    if (showExternalDownloaderPackageDialog) {
        TextFieldDialog(
            initialTextFieldValue =
                androidx.compose.ui.text.input
                    .TextFieldValue(externalDownloaderPackage),
            onDone = { pkg ->
                onExternalDownloaderPackageChange(pkg.trim())
                showExternalDownloaderPackageDialog = false
            },
            onDismiss = { showExternalDownloaderPackageDialog = false },
            singleLine = true,
            maxLines = 1,
        )
    }

    SponsorBlockApiUrlDialog(
        state = sponsorBlockSettingsState,
        onValueChange = onSponsorBlockApiUrlDraftChange,
        onConfirm = onSponsorBlockApiUrlConfirm,
        onDismiss = onSponsorBlockApiUrlEditorDismiss,
    )

    Scaffold(
        snackbarHost = { SnackbarHost(playerSettingsSnackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.player_and_audio)) },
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
            PreferenceGroup(title = stringResource(R.string.player)) {
                item {
                    // Named after the YouTube account tier each choice is meant for, with the most
                    // the app can fetch for it: YouTube caps accounts without Premium at 160 kbps
                    // server side, whatever is selected here.
                    ListPreference(
                        title = { Text(stringResource(R.string.audio_quality)) },
                        description = stringResource(R.string.audio_quality_account_note),
                        icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                        selectedValue = audioQuality,
                        values = listOf(AudioQuality.AUTO, AudioQuality.LOW, AudioQuality.HIGH, AudioQuality.HIGHEST),
                        onValueSelected = onAudioQualityChange,
                        valueText = {
                            when (it) {
                                AudioQuality.HIGHEST -> stringResource(R.string.audio_quality_premium)
                                AudioQuality.HIGH -> stringResource(R.string.audio_quality_standard)
                                AudioQuality.AUTO -> stringResource(R.string.audio_quality_auto)
                                AudioQuality.LOW -> stringResource(R.string.audio_quality_data_saver)
                            }
                        },
                        valueDescription = {
                            when (it) {
                                AudioQuality.HIGHEST -> stringResource(R.string.audio_quality_premium_desc)
                                AudioQuality.HIGH -> stringResource(R.string.audio_quality_standard_desc)
                                AudioQuality.AUTO -> stringResource(R.string.audio_quality_auto_desc)
                                AudioQuality.LOW -> stringResource(R.string.audio_quality_data_saver_desc)
                            }
                        },
                    )
                }

                playbackPerformancePreferences(
                    state = playbackPerformanceSettingsState,
                    cacheNextSong = cacheNextTrack,
                    songCacheSizeMb = maxSongCacheSize,
                    onLowDataModeChange = onLowDataModeChange,
                    onPreloadNextSongChange = onPreloadNextSongChange,
                    onCacheNextSongChange = onCacheNextTrackChange,
                    onNotice = { message ->
                        playerSettingsCoroutineScope.launch {
                            playerSettingsSnackbarHostState.currentSnackbarData?.dismiss()
                            playerSettingsSnackbarHostState.showSnackbar(message)
                        }
                    },
                    onRetry = onPlaybackPerformanceRetry,
                )

                item {
                    SliderPreference(
                        title = { Text(stringResource(R.string.history_duration)) },
                        icon = { Icon(painterResource(R.drawable.history), null) },
                        value = historyDuration,
                        onValueChange = onHistoryDurationChange,
                    )
                }

                item {
                    ListPreference(
                        title = { Text(stringResource(R.string.audio_focus)) },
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

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.audio_crossfade_title)) },
                        description = stringResource(R.string.audio_crossfade_description),
                        icon = { Icon(painterResource(R.drawable.animation), null) },
                        checked = crossfadeEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                onAudioOffloadChange(false)
                            }
                            onCrossfadeEnabledChange(enabled)
                        },
                    )
                }

                item {
                    CrossfadeSliderPreference(
                        valueSeconds = crossfadeDurationSeconds,
                        onValueChange = onCrossfadeDurationSecondsChange,
                        isEnabled = crossfadeEnabled,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.crossfade_gapless_title)) },
                        description = stringResource(R.string.crossfade_gapless_description),
                        icon = { Icon(painterResource(R.drawable.fast_forward), null) },
                        checked = crossfadeGapless,
                        onCheckedChange = onCrossfadeGaplessChange,
                        isEnabled = crossfadeEnabled,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.skip_silence)) },
                        icon = { Icon(painterResource(R.drawable.fast_forward), null) },
                        checked = skipSilence,
                        onCheckedChange = onSkipSilenceChange,
                        isEnabled = !audioOffload,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.audio_normalization)) },
                        icon = { Icon(painterResource(R.drawable.volume_up), null) },
                        checked = audioNormalization,
                        onCheckedChange = onAudioNormalizationChange,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.audio_offload)) },
                        description = stringResource(R.string.audio_offload_desc),
                        icon = { Icon(painterResource(R.drawable.speed), null) },
                        checked = audioOffload,
                        onCheckedChange = { enabled ->
                            onAudioOffloadChange(enabled)
                            if (enabled) {
                                onSkipSilenceChange(false)
                                onCrossfadeEnabledChange(false)
                            }
                        },
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.seek_seconds_addup)) },
                        description = stringResource(R.string.seek_seconds_addup_description),
                        icon = { Icon(painterResource(R.drawable.arrow_forward), null) },
                        checked = seekExtraSeconds,
                        onCheckedChange = onSeekExtraSeconds,
                    )
                }

                item {
                    val itemContext = LocalContext.current
                    val disabledLabel = stringResource(R.string.previous_restart_threshold_disabled)
                    val thresholdText =
                        remember(itemContext, disabledLabel) {
                            { value: Int ->
                                if (value == PREVIOUS_RESTART_THRESHOLD_DISABLED) {
                                    disabledLabel
                                } else {
                                    itemContext.getString(R.string.previous_restart_threshold_value, value)
                                }
                            }
                        }
                    NumberPickerPreference(
                        title = { Text(stringResource(R.string.previous_restart_threshold)) },
                        icon = { Icon(painterResource(R.drawable.skip_previous), null) },
                        value = previousRestartThreshold,
                        onValueChange = onPreviousRestartThresholdChange,
                        minValue = PREVIOUS_RESTART_THRESHOLD_MIN,
                        maxValue = PREVIOUS_RESTART_THRESHOLD_MAX,
                        valueText = thresholdText,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.pause_on_device_mute)) },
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
                        title = { Text(stringResource(R.string.device_mute_recovery_volume)) },
                        icon = { Icon(painterResource(R.drawable.volume_up), null) },
                        value = deviceMutePlaybackRecoveryVolume,
                        onValueChange = onDeviceMutePlaybackRecoveryVolumeChange,
                        minValue = 0,
                        maxValue = 100,
                        valueText = recoveryVolumeText,
                        isEnabled = pauseOnDeviceMute,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.auto_start_on_bluetooth)) },
                        description = stringResource(R.string.auto_start_on_bluetooth_desc),
                        icon = { Icon(painterResource(R.drawable.bluetooth), null) },
                        checked = autoStartOnBluetooth,
                        onCheckedChange = onAutoStartOnBluetoothChange,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.sponsor_block_group)) {
                sponsorBlockPreferences(
                    state = sponsorBlockSettingsState,
                    onEnabledChange = onSponsorBlockEnabledChange,
                    onCategorySheetOpen = onSponsorBlockCategorySheetOpen,
                    onCategorySheetDismiss = onSponsorBlockCategorySheetDismiss,
                    onCategoryCheckedChange = onSponsorBlockCategoryCheckedChange,
                    onCategorySelectionConfirm = onSponsorBlockCategorySelectionConfirm,
                    onApiUrlEditorOpen = onSponsorBlockApiUrlEditorOpen,
                    onRetry = onSponsorBlockRetry,
                )
            }

            PreferenceGroup(title = stringResource(R.string.queue)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.persistent_queue)) },
                        description = stringResource(R.string.persistent_queue_desc),
                        icon = { Icon(painterResource(R.drawable.queue_music), null) },
                        checked = persistentQueue,
                        onCheckedChange = onPersistentQueueChange,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.permanent_shuffle)) },
                        description = stringResource(R.string.permanent_shuffle_desc),
                        icon = { Icon(painterResource(R.drawable.shuffle), null) },
                        checked = permanentShuffle,
                        onCheckedChange = onPermanentShuffleChange,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.auto_download_on_like)) },
                        description = stringResource(R.string.auto_download_on_like_desc),
                        icon = { Icon(painterResource(R.drawable.download), null) },
                        checked = autoDownloadOnLike,
                        onCheckedChange = onAutoDownloadOnLikeChange,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.liked_more_songs)) },
                        description = stringResource(R.string.liked_more_songs_desc),
                        icon = { Icon(painterResource(R.drawable.favorite_add), null) },
                        checked = likedMoreSongs,
                        onCheckedChange = onLikedMoreSongsChange,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.auto_download_on_repeat)) },
                        description = stringResource(R.string.auto_download_on_repeat_desc),
                        icon = { Icon(painterResource(R.drawable.download), null) },
                        checked = autoDownloadOnRepeat,
                        onCheckedChange = onAutoDownloadOnRepeatChange,
                    )
                }

                item(visible = autoDownloadOnRepeat) {
                    val itemContext = LocalContext.current
                    val percentageText =
                        remember(itemContext) {
                            { value: Int -> itemContext.getString(R.string.percentage_format, value) }
                        }
                    NumberPickerPreference(
                        title = { Text(stringResource(R.string.auto_download_on_repeat_percentage)) },
                        icon = { Icon(painterResource(R.drawable.play), null) },
                        value = autoDownloadOnRepeatPercentage,
                        onValueChange = onAutoDownloadOnRepeatPercentageChange,
                        minValue = AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MIN,
                        maxValue = AUTO_DOWNLOAD_ON_REPEAT_PERCENTAGE_MAX,
                        valueText = percentageText,
                    )
                }

                item(visible = autoDownloadOnRepeat) {
                    val itemContext = LocalContext.current
                    val playCountText =
                        remember(itemContext) {
                            { value: Int ->
                                itemContext.resources.getQuantityString(
                                    R.plurals.auto_download_on_repeat_plays,
                                    value,
                                    value,
                                )
                            }
                        }
                    NumberPickerPreference(
                        title = { Text(stringResource(R.string.auto_download_on_repeat_play_count)) },
                        icon = { Icon(painterResource(R.drawable.replay), null) },
                        value = autoDownloadOnRepeatPlayCount,
                        onValueChange = onAutoDownloadOnRepeatPlayCountChange,
                        minValue = AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MIN,
                        maxValue = AUTO_DOWNLOAD_ON_REPEAT_PLAY_COUNT_MAX,
                        valueText = playCountText,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.auto_skip_next_on_error)) },
                        description = stringResource(R.string.auto_skip_next_on_error_desc),
                        icon = { Icon(painterResource(R.drawable.skip_next), null) },
                        checked = autoSkipNextOnError,
                        onCheckedChange = onAutoSkipNextOnErrorChange,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.misc)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.stop_music_on_task_clear)) },
                        icon = { Icon(painterResource(R.drawable.clear_all), null) },
                        checked = stopMusicOnTaskClear,
                        onCheckedChange = onStopMusicOnTaskClearChange,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.wakelock)) },
                        description = stringResource(R.string.wakelock_desc),
                        icon = { Icon(painterResource(R.drawable.bolt), null) },
                        checked = wakelockEnabled,
                        onCheckedChange = onWakelockChange,
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.artist_separators)) },
                        description = artistSeparators.map { "\"$it\"" }.joinToString("  "),
                        icon = { Icon(painterResource(R.drawable.artist), null) },
                        onClick = { showArtistSeparatorsDialog = true },
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.external_downloader)) },
                        description = stringResource(R.string.external_downloader_desc),
                        icon = { Icon(painterResource(R.drawable.download), null) },
                        checked = externalDownloaderEnabled,
                        onCheckedChange = onExternalDownloaderEnabledChange,
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.external_downloader_package)) },
                        description = externalDownloaderPackage.ifEmpty { stringResource(R.string.external_downloader_package_desc) },
                        icon = { Icon(painterResource(R.drawable.integration), null) },
                        onClick = { showExternalDownloaderPackageDialog = true },
                        isEnabled = externalDownloaderEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun SponsorBlockApiUrlDialog(
    state: SponsorBlockSettingsScreenState,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val data = (state as? SponsorBlockSettingsScreenState.Success)?.data ?: return
    if (!data.isApiUrlEditorVisible) return
    val isInputValid =
        remember(data.isApiUrlDraftValid) {
            { _: String -> data.isApiUrlDraftValid }
        }
    val confirmValue =
        remember(onConfirm) {
            { _: String -> onConfirm() }
        }

    TextFieldDialog(
        title = { Text(stringResource(R.string.sponsor_block_api_url)) },
        textFieldValue = data.apiUrlDraft,
        onTextFieldValueChange = onValueChange,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
        isInputValid = isInputValid,
        dismissOnDone = false,
        onDone = confirmValue,
        onDismiss = onDismiss,
    )
}

private fun PreferenceGroupScope.sponsorBlockPreferences(
    state: SponsorBlockSettingsScreenState,
    onEnabledChange: (Boolean) -> Unit,
    onCategorySheetOpen: () -> Unit,
    onCategorySheetDismiss: () -> Unit,
    onCategoryCheckedChange: (SponsorBlockCategoryUiModel, Boolean) -> Unit,
    onCategorySelectionConfirm: () -> Unit,
    onApiUrlEditorOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    val data = (state as? SponsorBlockSettingsScreenState.Success)?.data
    val controlsEnabled = data != null
    val configurationEnabled = controlsEnabled && data?.enabled == true
    val categoryOptions = data?.categoryOptions ?: EMPTY_SPONSOR_BLOCK_CATEGORY_OPTIONS
    val draftCategoryOptions = data?.draftCategoryOptions ?: EMPTY_SPONSOR_BLOCK_CATEGORY_OPTIONS

    item {
        SwitchPreference(
            title = { Text(stringResource(R.string.sponsor_block_use)) },
            icon = { Icon(painterResource(R.drawable.block), null) },
            checked = data?.enabled ?: false,
            onCheckedChange = onEnabledChange,
            isEnabled = controlsEnabled,
        )
    }

    item {
        val selectedCount = data?.selectedCategoryOptions?.size ?: 0
        MultiSelectListPreference(
            title = { Text(stringResource(R.string.sponsor_block_categories)) },
            description = stringResource(R.string.sponsor_block_categories_desc),
            icon = { Icon(painterResource(R.drawable.fast_forward), null) },
            values = categoryOptions,
            checkedValues = draftCategoryOptions,
            selectionText =
                androidx.compose.ui.res.pluralStringResource(
                    R.plurals.n_selected,
                    selectedCount,
                    selectedCount,
                ),
            valueText = { option -> stringResource(option.labelRes) },
            isBottomSheetVisible = data?.isCategorySheetVisible == true,
            onOpen = onCategorySheetOpen,
            onDismiss = onCategorySheetDismiss,
            onValueCheckedChange = onCategoryCheckedChange,
            onConfirm = onCategorySelectionConfirm,
            isEnabled = configurationEnabled,
        )
    }

    item {
        PreferenceEntry(
            title = { Text(stringResource(R.string.sponsor_block_api_url)) },
            description = data?.apiUrl ?: DEFAULT_SPONSOR_BLOCK_API_URL,
            icon = { Icon(painterResource(R.drawable.link), null) },
            onClick = onApiUrlEditorOpen,
            isEnabled = configurationEnabled,
        )
    }

    if (state is SponsorBlockSettingsScreenState.Error) {
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.retry)) },
                description = stringResource(state.messageRes),
                onClick = onRetry,
            )
        }
    }
}

private val EMPTY_SPONSOR_BLOCK_CATEGORY_OPTIONS: ImmutableList<SponsorBlockCategoryUiModel> =
    ImmutableList.of()

private enum class NextSongCacheMode(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
) {
    NONE(R.string.next_song_cache_none, R.string.next_song_cache_none_description),
    STREAM_LINK(
        R.string.next_song_cache_stream_link,
        R.string.next_song_cache_stream_link_description,
    ),
    WHOLE_SONG(R.string.next_song_cache_whole_song, R.string.next_song_cache_whole_song_description),
}

private fun PreferenceGroupScope.playbackPerformancePreferences(
    state: PlaybackPerformanceSettingsUiState,
    cacheNextSong: Boolean,
    songCacheSizeMb: Int,
    onLowDataModeChange: (Boolean) -> Unit,
    onPreloadNextSongChange: (Boolean) -> Unit,
    onCacheNextSongChange: (Boolean) -> Unit,
    onNotice: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val data = (state as? PlaybackPerformanceSettingsUiState.Success)?.data

    val lowDataModeEnabled = data?.lowDataModeEnabled ?: false
    val preloadNextSongEnabled = data?.preloadNextSongEnabled ?: false
    val lowDataModeControlEnabled =
        when (state) {
            PlaybackPerformanceSettingsUiState.Loading,
            is PlaybackPerformanceSettingsUiState.Error -> false
            PlaybackPerformanceSettingsUiState.Empty,
            is PlaybackPerformanceSettingsUiState.Success -> true
        }
    val preloadNextSongControlEnabled =
        lowDataModeControlEnabled && (data?.preloadNextSongAvailable ?: true)

    item {
        SwitchPreference(
            title = { Text(stringResource(R.string.low_data_mode_title)) },
            description = stringResource(R.string.low_data_mode_description),
            icon = { Icon(painterResource(R.drawable.android_cell), null) },
            checked = lowDataModeEnabled,
            onCheckedChange = onLowDataModeChange,
            isEnabled = lowDataModeControlEnabled,
        )
    }

    item {
        val needsCache = stringResource(R.string.cache_next_song_needs_cache)
        val selectedMode =
            when {
                cacheNextSong -> NextSongCacheMode.WHOLE_SONG
                preloadNextSongEnabled -> NextSongCacheMode.STREAM_LINK
                else -> NextSongCacheMode.NONE
            }
        val modes = remember { NextSongCacheMode.entries.toList() }

        ListPreference(
            title = { Text(stringResource(R.string.next_song_cache_title)) },
            description = stringResource(R.string.next_song_cache_description),
            icon = { Icon(painterResource(R.drawable.download), null) },
            selectedValue = selectedMode,
            values = modes,
            valueText = { mode -> stringResource(mode.titleRes) },
            valueDescription = { mode -> stringResource(mode.descriptionRes) },
            // Preloading the stream link is the one strategy Low Data Mode switches off outright,
            // so it must not be offered while that mode is on.
            isValueEnabled = { mode ->
                mode != NextSongCacheMode.STREAM_LINK || preloadNextSongControlEnabled
            },
            onValueSelected = { mode ->
                // Nowhere to write means the choice would read as active while doing nothing at all.
                if (mode == NextSongCacheMode.WHOLE_SONG && songCacheSizeMb == 0) {
                    onNotice(needsCache)
                } else {
                    onPreloadNextSongChange(mode == NextSongCacheMode.STREAM_LINK)
                    onCacheNextSongChange(mode == NextSongCacheMode.WHOLE_SONG)
                }
            },
            isEnabled = lowDataModeControlEnabled,
        )
    }

    if (state is PlaybackPerformanceSettingsUiState.Error) {
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.retry)) },
                description = stringResource(R.string.error_unknown),
                onClick = onRetry,
            )
        }
    }
}
