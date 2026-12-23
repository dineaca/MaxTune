/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PERCENTAGE_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PERCENTAGE_MAX
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PERCENTAGE_MIN
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PLAY_COUNT_DEFAULT
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MAX
import moe.rukamori.archivetune.constants.AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MIN
import moe.rukamori.archivetune.constants.AutoLikeOnRepeatKey
import moe.rukamori.archivetune.constants.AutoLikeOnRepeatPercentageKey
import moe.rukamori.archivetune.constants.AutoLikeOnRepeatPlayCountKey
import moe.rukamori.archivetune.constants.BackdropBlurAmountKey
import moe.rukamori.archivetune.constants.BackdropEnabledKey
import moe.rukamori.archivetune.constants.CropThumbnailToSquareKey
import moe.rukamori.archivetune.constants.HidePlayerThumbnailKey
import moe.rukamori.archivetune.constants.HideStatusBarInPlayerKey
import moe.rukamori.archivetune.constants.HideVideoKey
import moe.rukamori.archivetune.constants.KeepScreenOnInPlayerKey
import moe.rukamori.archivetune.constants.LikedMoreSongsKey
import moe.rukamori.archivetune.constants.LyricsBackgroundStyle
import moe.rukamori.archivetune.constants.LyricsBackgroundStyleKey
import moe.rukamori.archivetune.constants.MiniPlayerBackgroundStyle
import moe.rukamori.archivetune.constants.MiniPlayerBackgroundStyleKey
import moe.rukamori.archivetune.constants.MusicVideoQuality
import moe.rukamori.archivetune.constants.MusicVideoQualityKey
import moe.rukamori.archivetune.constants.MusicVideosWifiOnlyKey
import moe.rukamori.archivetune.constants.PlayerBackgroundStyle
import moe.rukamori.archivetune.constants.PlayerBackgroundStyleKey
import moe.rukamori.archivetune.constants.PlayerButtonsStyle
import moe.rukamori.archivetune.constants.PlayerButtonsStyleKey
import moe.rukamori.archivetune.constants.PlayerDesignStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyleKey
import moe.rukamori.archivetune.constants.PlayerLyricLineKey
import moe.rukamori.archivetune.constants.PreviousRestartThresholdPercentKey
import moe.rukamori.archivetune.constants.SeekExtraSeconds
import moe.rukamori.archivetune.constants.ShowMusicVideosKey
import moe.rukamori.archivetune.constants.ShowPlayerVolumeBarKey
import moe.rukamori.archivetune.constants.SliderStyle
import moe.rukamori.archivetune.constants.SliderStyleKey
import moe.rukamori.archivetune.constants.SwipeSensitivityKey
import moe.rukamori.archivetune.constants.SwipeThumbnailKey
import moe.rukamori.archivetune.playback.PREVIOUS_RESTART_THRESHOLD_DEFAULT
import moe.rukamori.archivetune.playback.PREVIOUS_RESTART_THRESHOLD_DISABLED
import moe.rukamori.archivetune.playback.PREVIOUS_RESTART_THRESHOLD_MAX
import moe.rukamori.archivetune.playback.PREVIOUS_RESTART_THRESHOLD_MIN
import moe.rukamori.archivetune.ui.component.DefaultDialog
import moe.rukamori.archivetune.ui.component.EnumListPreference
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.ListPreference
import moe.rukamori.archivetune.ui.component.NumberPickerPreference
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.component.ThumbnailCornerRadiusSelectorButton
import moe.rukamori.archivetune.ui.player.StyledPlaybackSlider
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.roundToInt

/**
 * Everything about how the player looks and reacts to touch: layout, background, artwork, the
 * behaviour of its buttons and gestures, and the player surfaces outside the app (notification,
 * always-on display).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreenSettings(navController: NavController) {
    val (playerDesignStyle, onPlayerDesignStyleChange) =
        rememberEnumPreference(
            PlayerDesignStyleKey,
            defaultValue = PlayerDesignStyle.V4,
        )
    val (showPlayerVolumeBar, onShowPlayerVolumeBarChange) =
        rememberPreference(
            ShowPlayerVolumeBarKey,
            defaultValue = true,
        )
    val (hidePlayerThumbnail, onHidePlayerThumbnailChange) =
        rememberPreference(
            HidePlayerThumbnailKey,
            defaultValue = false,
        )
    val (cropThumbnailToSquare, onCropThumbnailToSquareChange) =
        rememberPreference(
            CropThumbnailToSquareKey,
            defaultValue = false,
        )
    val (playerBackground, onPlayerBackgroundChange) =
        rememberEnumPreference(
            PlayerBackgroundStyleKey,
            defaultValue = PlayerBackgroundStyle.DEFAULT,
        )
    val (configuredLyricsBackground, onLyricsBackgroundChange) =
        rememberEnumPreference(
            LyricsBackgroundStyleKey,
            defaultValue = LyricsBackgroundStyle.DEFAULT,
        )
    val (miniPlayerBackground, onMiniPlayerBackgroundChange) =
        rememberEnumPreference(
            MiniPlayerBackgroundStyleKey,
            defaultValue = MiniPlayerBackgroundStyle.THEME,
        )
    val (backdropEnabled, onBackdropEnabledChange) = rememberPreference(BackdropEnabledKey, defaultValue = true)
    val (backdropBlurAmount, onBackdropBlurAmountChange) = rememberPreference(BackdropBlurAmountKey, defaultValue = 60)
    val (playerButtonsStyle, onPlayerButtonsStyleChange) =
        rememberEnumPreference(
            PlayerButtonsStyleKey,
            defaultValue = PlayerButtonsStyle.DEFAULT,
        )
    val (sliderStyle, onSliderStyleChange) =
        rememberEnumPreference(
            SliderStyleKey,
            defaultValue = SliderStyle.Standard,
        )
    val (swipeThumbnail, onSwipeThumbnailChange) =
        rememberPreference(
            SwipeThumbnailKey,
            defaultValue = true,
        )
    val (swipeSensitivity, onSwipeSensitivityChange) =
        rememberPreference(
            SwipeSensitivityKey,
            defaultValue = 0.73f,
        )
    val (keepScreenOn, onKeepScreenOnChange) =
        rememberPreference(
            KeepScreenOnInPlayerKey,
            defaultValue = false,
        )
    val (hideStatusBar, onHideStatusBarChange) =
        rememberPreference(
            HideStatusBarInPlayerKey,
            defaultValue = false,
        )
    val (playerLyricLine, onPlayerLyricLineChange) =
        rememberPreference(
            PlayerLyricLineKey,
            defaultValue = false,
        )
    val (showMusicVideos, onShowMusicVideosChange) =
        rememberPreference(
            ShowMusicVideosKey,
            defaultValue = false,
        )
    val (musicVideosWifiOnly, onMusicVideosWifiOnlyChange) =
        rememberPreference(
            MusicVideosWifiOnlyKey,
            defaultValue = true,
        )
    val (musicVideoQuality, onMusicVideoQualityChange) =
        rememberEnumPreference(
            MusicVideoQualityKey,
            defaultValue = MusicVideoQuality.P720,
        )
    val hideMusicVideos by rememberPreference(HideVideoKey, defaultValue = false)
    val (seekExtraSeconds, onSeekExtraSeconds) =
        rememberPreference(
            SeekExtraSeconds,
            defaultValue = false,
        )

    val (previousRestartThreshold, onPreviousRestartThresholdChange) =
        rememberPreference(
            PreviousRestartThresholdPercentKey,
            defaultValue = PREVIOUS_RESTART_THRESHOLD_DEFAULT,
        )
    val (likedMoreSongs, onLikedMoreSongsChange) =
        rememberPreference(
            LikedMoreSongsKey,
            defaultValue = false,
        )
    val (autoLikeOnRepeat, onAutoLikeOnRepeatChange) =
        rememberPreference(
            AutoLikeOnRepeatKey,
            defaultValue = false,
        )
    val (autoLikeOnRepeatPercentage, onAutoLikeOnRepeatPercentageChange) =
        rememberPreference(
            AutoLikeOnRepeatPercentageKey,
            defaultValue = AUTO_LIKE_ON_REPEAT_PERCENTAGE_DEFAULT,
        )
    val (autoLikeOnRepeatPlayCount, onAutoLikeOnRepeatPlayCountChange) =
        rememberPreference(
            AutoLikeOnRepeatPlayCountKey,
            defaultValue = AUTO_LIKE_ON_REPEAT_PLAY_COUNT_DEFAULT,
        )
    var showAutoLikeOnRepeatDialog by rememberSaveable { mutableStateOf(false) }

    if (showAutoLikeOnRepeatDialog) {
        AutoLikeOnRepeatDialog(
            enabled = autoLikeOnRepeat,
            percentage = autoLikeOnRepeatPercentage,
            playCount = autoLikeOnRepeatPlayCount,
            onConfirm = { enabled, percentage, playCount ->
                onAutoLikeOnRepeatPercentageChange(percentage)
                onAutoLikeOnRepeatPlayCountChange(playCount)
                onAutoLikeOnRepeatChange(enabled)
                showAutoLikeOnRepeatDialog = false
            },
            onDismiss = { showAutoLikeOnRepeatDialog = false },
        )
    }

    val availableBackgroundStyles =
        PlayerBackgroundStyle.entries.filter {
            it != PlayerBackgroundStyle.BLUR || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        }
    val availableLyricsBackgroundStyles =
        remember {
            listOf(
                LyricsBackgroundStyle.DEFAULT,
                LyricsBackgroundStyle.FOLLOW_THEME,
                LyricsBackgroundStyle.COLORING,
            )
        }
    val lyricsBackground = configuredLyricsBackground.resolveFor(playerBackground)
    val isPlayerStyleCustomizationEnabled =
        when (playerDesignStyle) {
            PlayerDesignStyle.V7,
            PlayerDesignStyle.V8,
            PlayerDesignStyle.V9,
            PlayerDesignStyle.V10,
            PlayerDesignStyle.V11,
            -> false

            else -> true
        }
    val isVolumeBarSupported =
        playerDesignStyle == PlayerDesignStyle.V7 ||
            playerDesignStyle == PlayerDesignStyle.V8

    var showSliderOptionDialog by rememberSaveable {
        mutableStateOf(false)
    }

    LaunchedEffect(isPlayerStyleCustomizationEnabled, playerBackground) {
        if (!isPlayerStyleCustomizationEnabled && playerBackground != PlayerBackgroundStyle.DEFAULT) {
            onPlayerBackgroundChange(PlayerBackgroundStyle.DEFAULT)
        }
    }

    LaunchedEffect(isPlayerStyleCustomizationEnabled) {
        if (!isPlayerStyleCustomizationEnabled) {
            showSliderOptionDialog = false
        }
    }

    if (showSliderOptionDialog && isPlayerStyleCustomizationEnabled) {
        val sliderStyles =
            remember {
                listOf(
                    SliderStyle.Standard,
                    SliderStyle.Wavy,
                    SliderStyle.Thick,
                    SliderStyle.Circular,
                    SliderStyle.Simple,
                )
            }
        DefaultDialog(
            buttons = {
                TextButton(
                    onClick = { showSliderOptionDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }
            },
            onDismiss = {
                showSliderOptionDialog = false
            },
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sliderStyles.chunked(3).forEach { styleRow ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        styleRow.forEach { style ->
                            SliderStyleOptionCard(
                                sliderStyle = style,
                                selected = sliderStyle == style,
                                onClick = {
                                    onSliderStyleChange(style)
                                    showSliderOptionDialog = false
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - styleRow.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_player_screen_title)) },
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
            PreferenceGroup(title = stringResource(R.string.settings_group_layout)) {
                item {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.player_design_style)) },
                        icon = { Icon(painterResource(R.drawable.palette), null) },
                        selectedValue = playerDesignStyle,
                        onValueSelected = onPlayerDesignStyleChange,
                        valueText = {
                            when (it) {
                                PlayerDesignStyle.V1 -> stringResource(R.string.player_design_v1)
                                PlayerDesignStyle.V2 -> stringResource(R.string.player_design_v2)
                                PlayerDesignStyle.V3 -> stringResource(R.string.player_design_v3)
                                PlayerDesignStyle.V4 -> stringResource(R.string.player_design_v4)
                                PlayerDesignStyle.V5 -> stringResource(R.string.player_design_v5)
                                PlayerDesignStyle.V6 -> stringResource(R.string.player_design_v6)
                                PlayerDesignStyle.V7 -> stringResource(R.string.player_design_v7)
                                PlayerDesignStyle.V8 -> stringResource(R.string.player_design_v8)
                                PlayerDesignStyle.V9 -> stringResource(R.string.player_design_v9)
                                PlayerDesignStyle.V10 -> stringResource(R.string.player_design_v10)
                                PlayerDesignStyle.V11 -> stringResource(R.string.player_design_v11)
                            }
                        },
                    )
                }

                item {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.player_buttons_style)) },
                        description =
                            if (isPlayerStyleCustomizationEnabled) {
                                null
                            } else {
                                stringResource(R.string.player_background_style_v8_v9_desc)
                            },
                        icon = { Icon(painterResource(R.drawable.palette), null) },
                        selectedValue = playerButtonsStyle,
                        onValueSelected = onPlayerButtonsStyleChange,
                        isEnabled = isPlayerStyleCustomizationEnabled,
                        valueText = {
                            when (it) {
                                PlayerButtonsStyle.DEFAULT -> stringResource(R.string.default_style)
                                PlayerButtonsStyle.SECONDARY -> stringResource(R.string.secondary_color_style)
                            }
                        },
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.player_slider_style)) },
                        description = sliderStyleLabel(sliderStyle),
                        icon = { Icon(painterResource(R.drawable.sliders), null) },
                        onClick = {
                            showSliderOptionDialog = true
                        },
                        isEnabled = isPlayerStyleCustomizationEnabled,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.show_player_volume_bar)) },
                        description =
                            if (isVolumeBarSupported) {
                                null
                            } else {
                                stringResource(R.string.player_volume_bar_v7_v8_only)
                            },
                        icon = { Icon(painterResource(R.drawable.volume_up), null) },
                        checked = showPlayerVolumeBar,
                        onCheckedChange = onShowPlayerVolumeBarChange,
                        isEnabled = isVolumeBarSupported,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.keep_screen_on_in_player)) },
                        description = stringResource(R.string.keep_screen_on_in_player_desc),
                        icon = { Icon(painterResource(R.drawable.bolt), null) },
                        checked = keepScreenOn,
                        onCheckedChange = onKeepScreenOnChange,
                    )
                }

                item {
                    val alwaysHidden = playerDesignStyle == PlayerDesignStyle.V7
                    SwitchPreference(
                        title = { Text(stringResource(R.string.hide_status_bar_in_player)) },
                        description =
                            stringResource(
                                if (alwaysHidden) {
                                    R.string.hide_status_bar_in_player_always
                                } else {
                                    R.string.hide_status_bar_in_player_desc
                                },
                            ),
                        icon = { Icon(painterResource(R.drawable.visibility_off), null) },
                        checked = hideStatusBar || alwaysHidden,
                        onCheckedChange = onHideStatusBarChange,
                        isEnabled = !alwaysHidden,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.player_lyric_line)) },
                        description = stringResource(R.string.player_lyric_line_desc),
                        icon = { Icon(painterResource(R.drawable.lyrics), null) },
                        checked = playerLyricLine,
                        onCheckedChange = onPlayerLyricLineChange,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_group_background)) {
                item {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.player_background_style)) },
                        description =
                            if (isPlayerStyleCustomizationEnabled) {
                                null
                            } else {
                                stringResource(R.string.player_background_style_v8_v9_desc)
                            },
                        icon = { Icon(painterResource(R.drawable.gradient), null) },
                        selectedValue = playerBackground,
                        onValueSelected = { selectedBackground ->
                            onPlayerBackgroundChange(selectedBackground)
                            when {
                                selectedBackground == PlayerBackgroundStyle.CUSTOM -> {
                                    onLyricsBackgroundChange(LyricsBackgroundStyle.CUSTOM)
                                }

                                configuredLyricsBackground == LyricsBackgroundStyle.CUSTOM -> {
                                    onLyricsBackgroundChange(LyricsBackgroundStyle.DEFAULT)
                                }
                            }
                        },
                        isEnabled = isPlayerStyleCustomizationEnabled,
                        valueText = {
                            when (it) {
                                PlayerBackgroundStyle.DEFAULT -> stringResource(R.string.follow_theme)
                                PlayerBackgroundStyle.GRADIENT -> stringResource(R.string.gradient)
                                PlayerBackgroundStyle.CUSTOM -> stringResource(R.string.custom)
                                PlayerBackgroundStyle.BLUR -> stringResource(R.string.player_background_blur)
                                PlayerBackgroundStyle.COLORING -> stringResource(R.string.coloring)
                                PlayerBackgroundStyle.BLUR_GRADIENT -> stringResource(R.string.blur_gradient)
                                PlayerBackgroundStyle.GLOW -> stringResource(R.string.glow)
                                PlayerBackgroundStyle.GLOW_ANIMATED -> "Glow Animated"
                            }
                        },
                    )
                }

                item(visible = playerBackground == PlayerBackgroundStyle.CUSTOM) {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.customized_background)) },
                        icon = { Icon(painterResource(R.drawable.image), null) },
                        onClick = { navController.navigate("customize_background") },
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.album_backdrop)) },
                        description = stringResource(R.string.album_backdrop_desc),
                        icon = { Icon(painterResource(R.drawable.blur_on), null) },
                        checked = backdropEnabled,
                        onCheckedChange = onBackdropEnabledChange,
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.backdrop_blur_amount)) },
                        description = stringResource(R.string.backdrop_blur_amount_value, backdropBlurAmount),
                        icon = { Icon(painterResource(R.drawable.blur_on), null) },
                        isEnabled = backdropEnabled,
                        content = {
                            Spacer(modifier = Modifier.height(10.dp))
                            Slider(
                                value = backdropBlurAmount.toFloat(),
                                onValueChange = { onBackdropBlurAmountChange(it.roundToInt()) },
                                valueRange = 0f..100f,
                                steps = 19,
                                enabled = backdropEnabled,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    )
                }

                item {
                    ListPreference(
                        title = { Text(stringResource(R.string.lyrics_background_style)) },
                        icon = { Icon(painterResource(R.drawable.lyrics), null) },
                        selectedValue = lyricsBackground,
                        values = availableLyricsBackgroundStyles,
                        onValueSelected = onLyricsBackgroundChange,
                        isEnabled = playerBackground != PlayerBackgroundStyle.CUSTOM,
                        valueText = {
                            when (it) {
                                LyricsBackgroundStyle.DEFAULT -> stringResource(R.string.lyrics_background_default)
                                LyricsBackgroundStyle.FOLLOW_THEME -> stringResource(R.string.follow_theme)
                                LyricsBackgroundStyle.COLORING -> stringResource(R.string.coloring)
                                LyricsBackgroundStyle.CUSTOM -> stringResource(R.string.custom)
                            }
                        },
                    )
                }

                item {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.mini_player_background_style)) },
                        icon = { Icon(painterResource(R.drawable.gradient), null) },
                        selectedValue = miniPlayerBackground,
                        onValueSelected = onMiniPlayerBackgroundChange,
                        valueText = {
                            when (it) {
                                MiniPlayerBackgroundStyle.THEME -> stringResource(R.string.follow_theme)
                                MiniPlayerBackgroundStyle.GRADIENT -> stringResource(R.string.gradient)
                                MiniPlayerBackgroundStyle.GLOW -> stringResource(R.string.glow)
                            }
                        },
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_group_artwork)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.hide_player_artwork)) },
                        description = stringResource(R.string.hide_player_thumbnail_desc),
                        icon = { Icon(painterResource(R.drawable.hide_image), null) },
                        checked = hidePlayerThumbnail,
                        onCheckedChange = onHidePlayerThumbnailChange,
                    )
                }

                item {
                    ThumbnailCornerRadiusSelectorButton(
                        onRadiusSelected = {},
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.crop_artwork_to_square)) },
                        description = stringResource(R.string.crop_thumbnail_to_square_desc),
                        icon = { Icon(painterResource(R.drawable.image), null) },
                        checked = cropThumbnailToSquare,
                        onCheckedChange = onCropThumbnailToSquareChange,
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.canvas_title)) },
                        description = stringResource(R.string.canvas_entry_desc),
                        icon = { Icon(painterResource(R.drawable.motion_photos_on), null) },
                        onClick = { navController.navigate("settings/canvas") },
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.show_music_videos)) },
                        description =
                            stringResource(
                                if (hideMusicVideos) {
                                    R.string.show_music_videos_hidden
                                } else {
                                    R.string.show_music_videos_desc
                                },
                            ),
                        icon = { Icon(painterResource(R.drawable.music_video), null) },
                        checked = showMusicVideos && !hideMusicVideos,
                        onCheckedChange = onShowMusicVideosChange,
                        isEnabled = !hideMusicVideos,
                    )
                }

                item(visible = showMusicVideos && !hideMusicVideos) {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.canvas_wifi_only)) },
                        description = stringResource(R.string.music_videos_wifi_only_desc),
                        icon = { Icon(painterResource(R.drawable.wifi), null) },
                        checked = musicVideosWifiOnly,
                        onCheckedChange = onMusicVideosWifiOnlyChange,
                    )
                }

                item(visible = showMusicVideos && !hideMusicVideos) {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.music_video_quality)) },
                        icon = { Icon(painterResource(R.drawable.tune), null) },
                        selectedValue = musicVideoQuality,
                        onValueSelected = onMusicVideoQualityChange,
                        valueText = { it.label },
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_group_buttons)) {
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
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.auto_like_on_repeat)) },
                        description =
                            if (autoLikeOnRepeat) {
                                pluralStringResource(
                                    R.plurals.auto_download_on_repeat_summary,
                                    autoLikeOnRepeatPlayCount,
                                    autoLikeOnRepeatPercentage,
                                    autoLikeOnRepeatPlayCount,
                                )
                            } else {
                                stringResource(R.string.auto_download_on_repeat_off)
                            },
                        icon = { Icon(painterResource(R.drawable.favorite), null) },
                        onClick = { showAutoLikeOnRepeatDialog = true },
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
                        title = { Text(stringResource(R.string.previous_restart_threshold_button)) },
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
                        title = { Text(stringResource(R.string.seek_seconds_addup)) },
                        description = stringResource(R.string.seek_seconds_addup_description),
                        icon = { Icon(painterResource(R.drawable.arrow_forward), null) },
                        checked = seekExtraSeconds,
                        onCheckedChange = onSeekExtraSeconds,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_group_gestures)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.swipe_artwork_to_change_song)) },
                        icon = { Icon(painterResource(R.drawable.swipe), null) },
                        checked = swipeThumbnail,
                        onCheckedChange = onSwipeThumbnailChange,
                    )
                }

                item(visible = swipeThumbnail) {
                    var showSensitivityDialog by rememberSaveable { mutableStateOf(false) }

                    if (showSensitivityDialog) {
                        var tempSensitivity by remember { mutableFloatStateOf(swipeSensitivity) }

                        DefaultDialog(
                            onDismiss = {
                                tempSensitivity = swipeSensitivity
                                showSensitivityDialog = false
                            },
                            buttons = {
                                TextButton(
                                    onClick = {
                                        tempSensitivity = 0.73f
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(stringResource(R.string.reset))
                                }

                                Spacer(modifier = Modifier.weight(1f))

                                TextButton(
                                    onClick = {
                                        tempSensitivity = swipeSensitivity
                                        showSensitivityDialog = false
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(stringResource(android.R.string.cancel))
                                }
                                TextButton(
                                    onClick = {
                                        onSwipeSensitivityChange(tempSensitivity)
                                        showSensitivityDialog = false
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                ) {
                                    Text(stringResource(android.R.string.ok))
                                }
                            },
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.swipe_sensitivity),
                                    style = MaterialTheme.typography.headlineSmall,
                                    modifier = Modifier.padding(bottom = 16.dp),
                                )

                                Text(
                                    text = stringResource(R.string.sensitivity_percentage, (tempSensitivity * 100).roundToInt()),
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(bottom = 16.dp),
                                )

                                Slider(
                                    value = tempSensitivity,
                                    onValueChange = { tempSensitivity = it },
                                    valueRange = 0f..1f,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    PreferenceEntry(
                        title = { Text(stringResource(R.string.swipe_sensitivity)) },
                        description = stringResource(R.string.sensitivity_percentage, (swipeSensitivity * 100).roundToInt()),
                        icon = { Icon(painterResource(R.drawable.tune), null) },
                        onClick = { showSensitivityDialog = true },
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_group_outside_app)) {
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.notification_buttons)) },
                        description = stringResource(R.string.media_playback_buttons_desc),
                        icon = { Icon(painterResource(R.drawable.play), null) },
                        onClick = { navController.navigate("settings/appearance/media_playback_buttons") },
                    )
                }

                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.always_on_display)) },
                        description = stringResource(R.string.aod_customize_entry_desc),
                        icon = { Icon(painterResource(R.drawable.bedtime), null) },
                        onClick = { navController.navigate("settings/appearance/aod_customized") },
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderStyleOptionCard(
    sliderStyle: SliderStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderValue by remember {
        mutableFloatStateOf(0.5f)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .border(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(16.dp),
                ).clickable(onClick = onClick)
                .padding(16.dp),
    ) {
        StyledPlaybackSlider(
            sliderStyle = sliderStyle,
            value = sliderValue,
            valueRange = 0f..1f,
            onValueChange = { sliderValue = it },
            onValueChangeFinished = {},
            activeColor = MaterialTheme.colorScheme.primary,
            isPlaying = true,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        )

        Text(
            text = sliderStyleLabel(sliderStyle),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun sliderStyleLabel(sliderStyle: SliderStyle): String =
    when (sliderStyle) {
        SliderStyle.Standard -> stringResource(R.string.slider_style_standard)
        SliderStyle.Wavy -> stringResource(R.string.slider_style_wavy)
        SliderStyle.Thick -> stringResource(R.string.slider_style_thick)
        SliderStyle.Circular -> stringResource(R.string.slider_style_circular)
        SliderStyle.Simple -> stringResource(R.string.slider_style_simple)
    }

@Composable
private fun AutoLikeOnRepeatDialog(
    enabled: Boolean,
    percentage: Int,
    playCount: Int,
    onConfirm: (enabled: Boolean, percentage: Int, playCount: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftEnabled by remember { mutableStateOf(enabled) }
    var draftPercentage by remember {
        mutableFloatStateOf(
            percentage.coerceIn(AUTO_LIKE_ON_REPEAT_PERCENTAGE_MIN, AUTO_LIKE_ON_REPEAT_PERCENTAGE_MAX).toFloat(),
        )
    }
    var draftPlayCount by remember {
        mutableFloatStateOf(
            playCount.coerceIn(AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MIN, AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MAX).toFloat(),
        )
    }
    val roundedPercentage =
        draftPercentage.roundToInt().coerceIn(AUTO_LIKE_ON_REPEAT_PERCENTAGE_MIN, AUTO_LIKE_ON_REPEAT_PERCENTAGE_MAX)
    val roundedPlayCount =
        draftPlayCount.roundToInt().coerceIn(AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MIN, AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MAX)

    DefaultDialog(
        onDismiss = onDismiss,
        title = { Text(stringResource(R.string.auto_like_on_repeat)) },
        horizontalAlignment = Alignment.Start,
        contentScrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
            TextButton(onClick = { onConfirm(draftEnabled, roundedPercentage, roundedPlayCount) }) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        Text(
            text = stringResource(R.string.auto_like_on_repeat_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(16.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { draftEnabled = !draftEnabled }
                    .padding(vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.auto_download_on_repeat_enabled),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            Switch(
                checked = draftEnabled,
                onCheckedChange = { draftEnabled = it },
            )
        }

        if (draftEnabled) {
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.auto_download_on_repeat_percentage),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = stringResource(R.string.percentage_format, roundedPercentage),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Slider(
                value = draftPercentage,
                onValueChange = { draftPercentage = it },
                valueRange =
                    AUTO_LIKE_ON_REPEAT_PERCENTAGE_MIN.toFloat()..AUTO_LIKE_ON_REPEAT_PERCENTAGE_MAX.toFloat(),
                steps = AUTO_LIKE_ON_REPEAT_PERCENTAGE_MAX - AUTO_LIKE_ON_REPEAT_PERCENTAGE_MIN - 1,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.auto_like_on_repeat_play_count),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = pluralStringResource(R.plurals.auto_download_on_repeat_plays, roundedPlayCount, roundedPlayCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Slider(
                value = draftPlayCount,
                onValueChange = { draftPlayCount = it },
                valueRange =
                    AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MIN.toFloat()..AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MAX.toFloat(),
                steps = AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MAX - AUTO_LIKE_ON_REPEAT_PLAY_COUNT_MIN - 1,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
