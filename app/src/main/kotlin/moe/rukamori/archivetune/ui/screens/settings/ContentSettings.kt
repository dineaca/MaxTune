/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.*
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.ui.component.ArtistSeparatorsDialog
import moe.rukamori.archivetune.ui.component.DefaultDialog
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.ListPreference
import moe.rukamori.archivetune.ui.component.PlayerAwareSnackbarHost
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.AppLanguage
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.AiContentFilterSettingsEffect
import moe.rukamori.archivetune.viewmodels.AiContentFilterSettingsState
import moe.rukamori.archivetune.viewmodels.ContentSettingsViewModel
import java.util.Locale

@Composable
fun ContentSettings(
    navController: NavController,
    viewModel: ContentSettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val aiContentFilterState by viewModel.aiContentFilterState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel, context) {
        viewModel.aiContentFilterEffects.collect { effect ->
            when (effect) {
                is AiContentFilterSettingsEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(context.getString(effect.messageResId))
                }

                is AiContentFilterSettingsEffect.OpenUrl -> {
                    context.startActivity(Intent(Intent.ACTION_VIEW, effect.url.toUri()))
                }
            }
        }
    }

    val (useSystemLanguage, onUseSystemLanguageChange) = rememberPreference(key = UseSystemLanguageKey, defaultValue = true)
    val (savedAppLanguage, onAppLanguageChange) = rememberPreference(key = AppLanguageKey, defaultValue = AppLanguage.DEFAULT_TAG)
    val appLanguage = AppLanguage.tagFor(useSystemLanguage = false, savedTag = savedAppLanguage) ?: AppLanguage.DEFAULT_TAG
    var showAppLanguageDialog by remember { mutableStateOf(false) }

    if (showAppLanguageDialog) {
        AppLanguageDialog(
            selectedTag = appLanguage,
            onSelect = { tag ->
                showAppLanguageDialog = false
                onAppLanguageChange(tag)
            },
            onDismiss = { showAppLanguageDialog = false },
        )
    }

    val (contentLanguage, onContentLanguageChange) = rememberPreference(key = ContentLanguageKey, defaultValue = "system")
    val (contentCountry, onContentCountryChange) = rememberPreference(key = ContentCountryKey, defaultValue = "system")
    val (playlistSuggestionSource, onPlaylistSuggestionSourceChange) =
        rememberEnumPreference(
            key = PlaylistSuggestionSourceKey,
            defaultValue = PlaylistSuggestionSource.BOTH,
        )
    val (hideExplicit, onHideExplicitChange) = rememberPreference(key = HideExplicitKey, defaultValue = false)
    val (hideVideo, onHideVideoChange) = rememberPreference(key = HideVideoKey, defaultValue = false)
    val (artistSeparators, onArtistSeparatorsChange) = rememberPreference(key = ArtistSeparatorsKey, defaultValue = ",;/&")
    var showArtistSeparatorsDialog by remember { mutableStateOf(false) }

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

    Column(
        Modifier
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
            .verticalScroll(rememberScrollState())
            .padding(bottom = SettingsDimensions.ScreenBottomPadding),
    ) {
        PreferenceGroup(title = stringResource(R.string.app_language)) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.use_device_language)) },
                    icon = { Icon(painterResource(R.drawable.language), null) },
                    checked = useSystemLanguage,
                    // App observes the two language preferences, applies the language app-wide
                    // and the activity recreates itself; nothing else to do here.
                    onCheckedChange = onUseSystemLanguageChange,
                )
            }

            item(visible = !useSystemLanguage) {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.app_language)) },
                    description = AppLanguage.nativeName(appLanguage),
                    icon = { Icon(painterResource(R.drawable.language), null) },
                    trailingContent = {
                        Icon(
                            painter = painterResource(R.drawable.arrow_forward),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    onClick = { showAppLanguageDialog = true },
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.settings_group_content_region)) {
            item {
                ListPreference(
                    title = { Text(stringResource(R.string.content_language)) },
                    description = stringResource(R.string.content_language_desc),
                    icon = { Icon(painterResource(R.drawable.language), null) },
                    selectedValue = contentLanguage,
                    values = listOf(SYSTEM_DEFAULT) + LanguageCodeToName.keys.toList(),
                    valueText = {
                        LanguageCodeToName.getOrElse(it) { stringResource(R.string.system_default) }
                    },
                    onValueSelected = { newValue ->
                        val locale = Locale.getDefault()
                        val languageTag = locale.toLanguageTag().replace("-Hant", "")

                        YouTube.locale =
                            YouTube.locale.copy(
                                hl =
                                    newValue.takeIf { it != SYSTEM_DEFAULT }
                                        ?: locale.language.takeIf { it in LanguageCodeToName }
                                        ?: languageTag.takeIf { it in LanguageCodeToName }
                                        ?: "en",
                            )

                        onContentLanguageChange(newValue)
                    },
                )
            }

            item {
                ListPreference(
                    title = { Text(stringResource(R.string.content_country)) },
                    description = stringResource(R.string.content_country_desc),
                    icon = { Icon(painterResource(R.drawable.location_on), null) },
                    selectedValue = contentCountry,
                    values = listOf(SYSTEM_DEFAULT) + CountryCodeToName.keys.toList(),
                    valueText = {
                        CountryCodeToName.getOrElse(it) { stringResource(R.string.system_default) }
                    },
                    onValueSelected = { newValue ->
                        val locale = Locale.getDefault()

                        YouTube.locale =
                            YouTube.locale.copy(
                                gl =
                                    newValue.takeIf { it != SYSTEM_DEFAULT }
                                        ?: locale.country.takeIf { it in CountryCodeToName }
                                        ?: "US",
                            )

                        onContentCountryChange(newValue)
                    },
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.settings_group_filters)) {
            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.hide_explicit)) },
                    icon = { Icon(painterResource(R.drawable.explicit), null) },
                    checked = hideExplicit,
                    onCheckedChange = onHideExplicitChange,
                )
            }

            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.hide_video)) },
                    icon = { Icon(painterResource(R.drawable.slow_motion_video), null) },
                    checked = hideVideo,
                    onCheckedChange = onHideVideoChange,
                )
            }
        }

        AiContentFilterPreferences(
            state = aiContentFilterState,
            onEnabledChange = viewModel::setAiContentFilterEnabled,
            onIncludeModerateChange = viewModel::setAiContentFilterIncludeModerate,
            onRefresh = viewModel::refreshAiContentFilter,
            onOpenSource = viewModel::openAiContentFilterSource,
        )

        PreferenceGroup(title = stringResource(R.string.settings_group_recommendations)) {
            item {
                ListPreference(
                    title = { Text(stringResource(R.string.you_might_like_source)) },
                    icon = { Icon(painterResource(R.drawable.playlist_play), null) },
                    selectedValue = playlistSuggestionSource,
                    values =
                        listOf(
                            PlaylistSuggestionSource.PLAYLIST_TITLE,
                            PlaylistSuggestionSource.PLAYLIST_CONTENT,
                            PlaylistSuggestionSource.BOTH,
                        ),
                    valueText = {
                        when (it) {
                            PlaylistSuggestionSource.PLAYLIST_TITLE -> stringResource(R.string.playlist_suggestion_source_title)
                            PlaylistSuggestionSource.PLAYLIST_CONTENT -> stringResource(R.string.playlist_suggestion_source_content)
                            PlaylistSuggestionSource.BOTH -> stringResource(R.string.playlist_suggestion_source_both)
                        }
                    },
                    onValueSelected = onPlaylistSuggestionSourceChange,
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.settings_group_artist_names)) {
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.artist_separators_short)) },
                    description = artistSeparators.map { "\"$it\"" }.joinToString("  "),
                    icon = { Icon(painterResource(R.drawable.artist), null) },
                    onClick = { showArtistSeparatorsDialog = true },
                )
            }
        }
    }

    TopAppBar(
        title = { Text(stringResource(R.string.settings_content_language_title)) },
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

    Box(Modifier.fillMaxSize()) {
        PlayerAwareSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

private data class AppLanguageOption(
    val tag: String,
    val nativeName: String,
    val localizedName: String,
    val englishName: String,
) {
    fun matches(query: String): Boolean =
        nativeName.contains(query, ignoreCase = true) ||
            localizedName.contains(query, ignoreCase = true) ||
            englishName.contains(query, ignoreCase = true) ||
            tag.contains(query, ignoreCase = true)
}

/** Lists every language the app is translated into, filtered by the search box. */
@Composable
private fun AppLanguageDialog(
    selectedTag: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val displayLocale = LocalConfiguration.current.locales[0]
    var query by rememberSaveable { mutableStateOf("") }
    val options =
        remember(displayLocale) {
            AppLanguage.supported.map { language ->
                val locale = Locale.forLanguageTag(language.tag)
                AppLanguageOption(
                    tag = language.tag,
                    nativeName = language.nativeName,
                    localizedName = locale.getDisplayName(displayLocale),
                    englishName = locale.getDisplayName(Locale.ENGLISH),
                )
            }
        }
    val filteredOptions =
        remember(options, query) {
            val needle = query.trim()
            if (needle.isEmpty()) options else options.filter { it.matches(needle) }
        }

    DefaultDialog(
        onDismiss = onDismiss,
        title = { Text(stringResource(R.string.app_language)) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        horizontalAlignment = Alignment.Start,
        constrainContentHeight = true,
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search)) },
            leadingIcon = { Icon(painterResource(R.drawable.search), null) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        if (filteredOptions.isEmpty()) {
            Text(
                text = stringResource(R.string.no_results_found),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                items(filteredOptions, key = { it.tag }) { option ->
                    val selected = option.tag == selectedTag
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(option.tag) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.nativeName,
                                style = MaterialTheme.typography.bodyLarge,
                                color =
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                            )
                            if (!option.localizedName.equals(option.nativeName, ignoreCase = true)) {
                                Text(
                                    text = option.localizedName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (selected) {
                            Icon(
                                painter = painterResource(R.drawable.check),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiContentFilterPreferences(
    state: AiContentFilterSettingsState,
    onEnabledChange: (Boolean) -> Unit,
    onIncludeModerateChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpenSource: () -> Unit,
) {
    PreferenceGroup(title = stringResource(R.string.ai_content_filter)) {
        when (state) {
            AiContentFilterSettingsState.Loading -> {
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.ai_content_filter)) },
                        description = stringResource(R.string.loading),
                        icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
                        isEnabled = false,
                    )
                }
            }

            AiContentFilterSettingsState.Empty -> {
                Unit
            }

            is AiContentFilterSettingsState.Error -> {
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.ai_content_filter)) },
                        description = stringResource(state.messageResId),
                        icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
                        onClick = onRefresh,
                    )
                }
            }

            is AiContentFilterSettingsState.Success -> {
                val model = state.model
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.ai_content_filter_hide)) },
                        description = stringResource(R.string.ai_content_filter_hide_summary),
                        icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
                        checked = model.enabled,
                        onCheckedChange = onEnabledChange,
                    )
                }
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.ai_content_filter_moderate)) },
                        description = stringResource(R.string.ai_content_filter_moderate_summary),
                        icon = { Icon(painterResource(R.drawable.filter_alt), null) },
                        checked = model.includeModerateConfidence,
                        onCheckedChange = onIncludeModerateChange,
                        isEnabled = model.enabled,
                    )
                }
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.ai_content_filter_update)) },
                        description =
                            if (model.refreshing) {
                                stringResource(R.string.loading)
                            } else {
                                stringResource(
                                    R.string.ai_content_filter_list_counts,
                                    model.blocklistCount,
                                    model.warnlistCount,
                                )
                            },
                        icon = { Icon(painterResource(R.drawable.sync), null) },
                        onClick = onRefresh,
                        isEnabled = !model.refreshing,
                    )
                }
                item {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.ai_content_filter_source)) },
                        description = stringResource(R.string.ai_content_filter_source_summary),
                        icon = { Icon(painterResource(R.drawable.info), null) },
                        onClick = onOpenSource,
                    )
                }
            }
        }
    }
}
